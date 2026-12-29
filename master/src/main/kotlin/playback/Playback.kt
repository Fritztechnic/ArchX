// Plays one cue list: tracking, fades, delays, and automatic follow-ups.
package archx.master.playback

import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.Cue
import dev.archx.schema.CueList
import dev.archx.schema.CueTrigger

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
 * - A new cue takes over from wherever a running fade is, without a jump.
 * - A cue takes over its values when it starts. Whoever touches one of them during the fade keeps it.
 */
class Playback(list: CueList, private val engine: ValueEngine, private val source: Int) {
    var list: CueList = list
        private set

    /** The active cue, or null while the list is not playing. */
    var current: Cue? = null
        private set

    /** The cue the next [go] starts, or null at the end of the list. */
    val next: Cue? get() = list.cuesList.firstOrNull { cue -> current.let { it == null || cue.number > it.number } }

    val isRunning: Boolean get() = moves.isNotEmpty()

    private class Move(val from: Float, val to: Float, val start: Long, val end: Long, val snaps: Boolean, val release: Boolean)

    private val values = HashMap<CueTarget, Float>()     // What this playback currently puts out.
    private val goals = HashMap<CueTarget, Float>()      // Where the active cue leads, including tracked values.
    private val moves = LinkedHashMap<CueTarget, Move>()
    private var finishedAt = 0L

    /** Starts the next cue. False at the end of the list. */
    fun go(now: Long): Boolean = next?.let { start(it, now); true } ?: false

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

    /** Lets go of all values at once and returns the patches concerned. */
    fun release(): Set<Int> {
        val patches = values.keys.mapTo(HashSet()) { it.patchId }
        for (t in values.keys) engine.clearValue(source, t.patchId, t.attribute, t.cell)
        values.clear()
        goals.clear()
        moves.clear()
        current = null
        return patches
    }

    /** Replaces the list after an edit. The active cue keeps its look until the next one starts. */
    fun update(changed: CueList) {
        require(changed.id == list.id) { "Playback of list ${list.id} cannot continue with list ${changed.id}" }
        list = changed
    }

    /** Moves all fades to [now] and starts due follow-ups. Returns the targets whose value changed. */
    fun tick(now: Long): Set<CueTarget> {
        val changed = HashSet<CueTarget>()
        advance(now, changed)
        // A late tick may have to catch up on several cues; the length of the list bounds the loop.
        for (step in list.cuesList) {
            val following = next?.takeIf { it.trigger == CueTrigger.CUE_TRIGGER_FOLLOW } ?: break
            val due = finishedAt + following.followMs * NANOS_PER_MS
            if (current == null || isRunning || now < due) break
            start(following, due)
            advance(now, changed)
        }
        return changed
    }

    private fun start(cue: Cue, now: Long) {
        val begin = now + cue.delayMs * NANOS_PER_MS
        val end = begin + cue.fadeMs * NANOS_PER_MS
        val look = lookAt(cue)
        val stored = cue.valuesList.mapTo(HashSet()) { it.target }

        for ((target, goal) in look) {
            // Tracked values keep going undisturbed; stored ones take over again even when they stay the same.
            if (goals[target] == goal && target !in stored) continue
            val from = startValue(target)
            moves[target] = Move(from, goal, begin, end, target.attribute in SNAPPING, release = false)
            put(target, from, keepOrder = false)
        }
        for (target in values.keys - look.keys) {
            val from = values.getValue(target)
            val to = if (target.attribute == Attribute.ATTRIBUTE_INTENSITY) 0f else from
            moves[target] = Move(from, to, begin, end, snaps = false, release = true)
        }
        goals.clear()
        goals += look
        current = cue
        finishedAt = end
    }

    /** All values from the top of the list up to [cue], without targets the show no longer has. */
    private fun lookAt(cue: Cue): Map<CueTarget, Float> {
        val look = LinkedHashMap<CueTarget, Float>()
        for (step in list.cuesList) {
            if (step.number > cue.number) break
            for (v in step.valuesList) if (engine.hasTarget(v.patchId, v.attribute, v.cell)) look[v.target] = v.value
        }
        return look
    }

    /** Light starts at this playback's own level, everything else where the stage is, even if another source moved it. */
    private fun startValue(t: CueTarget): Float =
        if (t.attribute == Attribute.ATTRIBUTE_INTENSITY) values[t] ?: 0f
        else engine.value(t.patchId, t.attribute, t.cell) ?: engine.defaultValue(t.patchId, t.attribute, t.cell)

    private fun advance(now: Long, changed: MutableSet<CueTarget>) {
        val running = moves.iterator()
        while (running.hasNext()) {
            val (target, move) = running.next()
            if (now < move.start) continue
            val done = now >= move.end
            val value = when {
                done || move.snaps -> move.to
                else -> move.from + (move.to - move.from) * ((now - move.start).toDouble() / (move.end - move.start)).toFloat()
            }
            put(target, value, keepOrder = true)
            changed += target
            if (!done) continue
            running.remove()
            if (move.release) {
                engine.clearValue(source, target.patchId, target.attribute, target.cell)
                values -= target
            }
        }
    }

    private fun put(t: CueTarget, value: Float, keepOrder: Boolean) {
        engine.setValue(source, t.patchId, t.attribute, value, t.cell, keepOrder)
        values[t] = value
    }

    private val dev.archx.schema.CueValue.target get() = CueTarget(patchId, cell, attribute)

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
