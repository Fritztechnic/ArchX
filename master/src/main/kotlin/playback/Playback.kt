// Plays one cue list: tracking, fades, delays, effects, and automatic follow-ups.
package archx.master.playback

import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.Cue
import dev.archx.schema.CueList
import dev.archx.schema.CueTrigger
import dev.archx.schema.Effect

/** Attributes with fixed positions. Fading them would run through every gobo or color in between. */
private val SNAPPING = setOf(
    Attribute.ATTRIBUTE_COLOR_WHEEL,
    Attribute.ATTRIBUTE_GOBO,
    Attribute.ATTRIBUTE_PRISM,
    Attribute.ATTRIBUTE_STROBE,
    Attribute.ATTRIBUTE_CONTROL,
    Attribute.ATTRIBUTE_EFFECT,
)

/** One controllable value; cell zero stands for the shared channels. */
data class CueTarget(val patchId: Int, val cell: Int, val attribute: Attribute)

/**
 * Runs a cue list as one source of the [ValueEngine]. Time comes in from outside in nanoseconds, so tests need no
 * waiting. Not thread-safe; the owner of the engine calls it under its lock.
 *
 * - A cue changes only the values it stores; the others keep tracking from the cues before it.
 * - Going back or jumping leads to exactly the look a run from the top would have reached.
 * - A new cue takes over from wherever a running fade is, without a jump. Effects swell and fade away with it.
 * - A cue takes over its values when it starts. Whoever touches one of them during the fade keeps it.
 */
class Playback(list: CueList, private val engine: ValueEngine, private val source: Int) {
    var list: CueList = list
        private set

    /** The active cue, or null while the list is not playing. */
    var current: Cue? = null
        private set

    /** The cue the next [go] starts, or null at the end of the list. */
    val next: Cue?
        get() {
            val active = current ?: return list.cuesList.firstOrNull()
            return list.cuesList.firstOrNull { it.number > active.number } ?: list.cuesList.firstOrNull().takeIf { list.loop }
        }

    val isRunning: Boolean get() = moves.isNotEmpty()

    /** True while the list fades out after [release]. */
    val isReleasing: Boolean get() = current == null && isRunning

    var isPaused = false
        private set

    /** Scales the light of this list, 0.0..1.0. */
    var level = 1f
        private set

    /** Counts everything a display wants to know: new cues, finished fades, pauses, edits. Not the [level]. */
    var revision = 0L
        private set

    /** Times of the transition that started last. */
    var delayMs = 0
        private set
    var fadeMs = 0
        private set

    private class Goal(val value: Float, val effect: Effect?, val source: String)

    /** The [swing] says how much of the effect shows, 0.0..1.0. */
    private class Output(val center: Float, val effect: Effect?, val swing: Float)

    private class Move(
        val from: Output, val to: Float, val effect: Effect?, val swing: Float,
        val start: Long, val end: Long, val snaps: Boolean, val release: Boolean,
    ) {
        fun at(now: Long): Output {
            if (now >= end) return Output(to, effect, swing)
            val part = ((now - start).toDouble() / (end - start)).toFloat()
            return Output(if (snaps) to else from.center + (to - from.center) * part, effect, from.swing + (swing - from.swing) * part)
        }

        fun shifted(by: Long) = Move(from, to, effect, swing, start + by, end + by, snaps, release)
        fun towards(value: Float) = Move(from, value, effect, swing, start, end, snaps, release)
    }

    private val values = HashMap<CueTarget, Output>()    // What this playback currently puts out.
    private val goals = HashMap<CueTarget, Goal>()       // Where the active cue leads, including tracked values.
    private val moves = LinkedHashMap<CueTarget, Move>()
    private var startedAt = 0L
    private var finishedAt = 0L
    private var pausedAt = 0L
    private var beat = 0.0

    /** How long the transition has been going on, without pauses. */
    fun elapsedMs(now: Long): Long = ((if (isPaused) pausedAt else now) - startedAt).coerceAtLeast(0) / NANOS_PER_MS

    /** Starts the next cue, or continues a paused fade. False at the end of the list. */
    fun go(now: Long): Boolean = if (isPaused) resume(now) else next?.let { start(it, now); true } ?: false

    /** Returns to the cue before the active one. False on the first cue. */
    fun back(now: Long): Boolean {
        val active = current ?: return false
        val before = list.cuesList.lastOrNull { it.number < active.number } ?: return false
        start(before, now)
        return true
    }

    fun goTo(number: Int, now: Long): Boolean {
        val cue = list.cuesList.find { it.number == number } ?: return false
        start(cue, now)
        return true
    }

    /** Holds the fade and the follow-ups; effects keep moving. False when nothing plays or it is already paused. */
    fun pause(now: Long): Boolean {
        if (current == null || isPaused) return false
        isPaused = true
        pausedAt = now
        revision++
        return true
    }

    fun resume(now: Long): Boolean {
        if (!isPaused) return false
        val gap = now - pausedAt
        startedAt += gap
        finishedAt += gap
        moves.replaceAll { _, move -> move.shifted(gap) }
        isPaused = false
        revision++
        return true
    }

    /** Lets go of all values at once and returns them. */
    fun release(): Set<CueTarget> {
        val released = values.keys.toSet()
        for (t in released) engine.clearValue(source, t.patchId, t.attribute, t.cell)
        values.clear()
        goals.clear()
        moves.clear()
        current = null
        isPaused = false
        revision++
        return released
    }

    /** Lets go over [fadeMs]: light goes out, everything else moves to what comes up below. */
    fun release(fadeMs: Int, now: Long): Set<CueTarget> {
        if (fadeMs <= 0 || values.isEmpty()) return release()
        if (isReleasing) return emptySet()
        begin(null, now, 0, fadeMs)
        moves.clear()
        for ((t, output) in values) {
            val to = when (t.attribute) {
                Attribute.ATTRIBUTE_INTENSITY -> 0f
                // A gobo or color wheel stays put; stepping through it while going dark would only show.
                in SNAPPING -> output.center
                else -> engine.value(t.patchId, t.attribute, t.cell, without = source) ?: engine.defaultValue(t.patchId, t.attribute, t.cell)
            }
            moves[t] = Move(output, to, output.effect, 0f, now, finishedAt, snaps = false, release = true)
        }
        goals.clear()
        return emptySet()
    }

    /** Changes the master of this list and returns the lights it scales. */
    fun setLevel(value: Float): Set<CueTarget> {
        require(value.isFinite()) { "The level of a list must be a finite number but was $value" }
        level = value.coerceIn(0f, 1f)
        val lights = values.filterKeys { it.attribute == Attribute.ATTRIBUTE_INTENSITY }
        lights.forEach { (t, output) -> put(t, output, keepOrder = true) }
        return lights.keys
    }

    /**
     * Replaces the list after an edit. The active cue keeps its look until the next one starts, with one exception:
     * values from a preset follow the preset at once. Returns the targets this changed.
     */
    fun update(changed: CueList): Set<CueTarget> {
        require(changed.id == list.id) { "Playback of list ${list.id} cannot continue with list ${changed.id}" }
        list = changed
        revision++
        val active = current ?: return emptySet()
        val cue = changed.cuesList.find { if (active.id != 0) it.id == active.id else it.number == active.number } ?: return emptySet()
        current = cue
        val moved = HashSet<CueTarget>()
        for ((t, goal) in lookAt(cue)) {
            val old = goals[t] ?: continue
            if (goal.source.isEmpty() || goal.source != old.source || goal.value == old.value) continue
            goals[t] = Goal(goal.value, old.effect, old.source)
            val move = moves[t]
            if (move != null) moves[t] = move.towards(goal.value)
            else values[t]?.let { put(t, Output(goal.value, it.effect, it.swing), keepOrder = true) }
            moved += t
        }
        return moved
    }

    /** Forgets targets the show no longer has, after the patch changed. */
    fun retainTargets() {
        for (map in listOf(values, goals, moves)) map.keys.removeIf { !engine.hasTarget(it.patchId, it.attribute, it.cell) }
    }

    /** Moves all fades to [now], effects to [beat], and starts due follow-ups. Returns the targets whose value changed. */
    fun tick(now: Long, beat: Double = 0.0): Set<CueTarget> {
        this.beat = beat
        val changed = HashSet<CueTarget>()
        if (!isPaused) {
            advance(now, changed)
            // A late tick may have to catch up on several cues; the length of the list bounds the loop.
            for (step in list.cuesList) {
                val following = next?.takeIf { it.trigger == CueTrigger.CUE_TRIGGER_FOLLOW } ?: break
                val due = finishedAt + following.followMs * NANOS_PER_MS
                if (current == null || isRunning || now < due) break
                // A loop would chase a long gap, such as a sleeping computer, for minutes.
                start(following, if (list.loop && now - due > MAX_CATCH_UP) now else due)
                advance(now, changed)
            }
        }
        for ((t, output) in values) {
            if (output.effect == null || t in changed) continue
            put(t, output, keepOrder = true)
            changed += t
        }
        return changed
    }

    private fun begin(cue: Cue?, now: Long, delayMs: Int, fadeMs: Int) {
        current = cue
        isPaused = false
        this.delayMs = delayMs
        this.fadeMs = fadeMs
        startedAt = now
        finishedAt = now + (delayMs.toLong() + fadeMs) * NANOS_PER_MS
        revision++
    }

    private fun start(cue: Cue, now: Long) {
        val fadeStart = now + cue.delayMs * NANOS_PER_MS
        val end = fadeStart + cue.fadeMs * NANOS_PER_MS
        val look = lookAt(cue)
        val stored = cue.valuesList.mapTo(HashSet()) { it.target }

        for ((target, goal) in look) {
            // Tracked values keep going undisturbed; stored ones take over again even when they stay the same.
            val old = goals[target]
            if (old != null && old.value == goal.value && old.effect == goal.effect && target !in stored) continue
            val held = values[target]
            val from = Output(startValue(target), held?.effect, held?.swing ?: 0f)
            moves[target] = Move(
                from, goal.value, goal.effect ?: from.effect, if (goal.effect == null) 0f else 1f,
                fadeStart, end, target.attribute in SNAPPING, release = false,
            )
            put(target, from, keepOrder = false)
        }
        for (target in values.keys - look.keys) {
            val from = values.getValue(target)
            val to = if (target.attribute == Attribute.ATTRIBUTE_INTENSITY) 0f else from.center
            moves[target] = Move(from, to, from.effect, 0f, fadeStart, end, snaps = false, release = true)
        }
        goals.clear()
        goals += look
        begin(cue, now, cue.delayMs, cue.fadeMs)
    }

    /** All values from the top of the list up to [cue], without targets the show no longer has. */
    private fun lookAt(cue: Cue): Map<CueTarget, Goal> {
        val look = LinkedHashMap<CueTarget, Goal>()
        for (step in list.cuesList) {
            if (step.number > cue.number) break
            for (v in step.valuesList) {
                if (engine.hasTarget(v.patchId, v.attribute, v.cell)) look[v.target] = Goal(v.value, if (v.hasEffect()) v.effect else null, v.source)
            }
        }
        return look
    }

    /** Light starts at this playback's own level, everything else where the stage is, even if another source moved it. */
    private fun startValue(t: CueTarget): Float {
        val own = values[t]
        return when {
            t.attribute == Attribute.ATTRIBUTE_INTENSITY -> own?.center ?: 0f
            own?.effect != null -> own.center   // The stage is somewhere in the middle of the movement.
            else -> engine.value(t.patchId, t.attribute, t.cell) ?: engine.defaultValue(t.patchId, t.attribute, t.cell)
        }
    }

    private fun advance(now: Long, changed: MutableSet<CueTarget>) {
        if (moves.isEmpty()) return
        val running = moves.iterator()
        while (running.hasNext()) {
            val (target, move) = running.next()
            if (now < move.start) continue
            val output = move.at(now)
            val done = now >= move.end
            put(target, if (output.swing == 0f && done) Output(output.center, null, 0f) else output, keepOrder = true)
            changed += target
            if (!done) continue
            running.remove()
            if (move.release) {
                engine.clearValue(source, target.patchId, target.attribute, target.cell)
                values -= target
            }
        }
        if (moves.isEmpty()) revision++
    }

    private fun put(t: CueTarget, output: Output, keepOrder: Boolean) {
        val moved = output.center + (output.effect?.offset(beat) ?: 0f) * output.swing
        val scale = if (t.attribute == Attribute.ATTRIBUTE_INTENSITY) level else 1f
        engine.setValue(source, t.patchId, t.attribute, moved.coerceIn(0f, 1f) * scale, t.cell, keepOrder)
        values[t] = output
    }

    private val dev.archx.schema.CueValue.target get() = CueTarget(patchId, cell, attribute)

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val MAX_CATCH_UP = 1_000 * NANOS_PER_MS
    }
}
