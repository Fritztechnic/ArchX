// Holds all cue lists of the running show together with their playbacks.
package archx.master.playback

import dev.archx.master.ValueEngine
import dev.archx.schema.Cue
import dev.archx.schema.CueList
import dev.archx.schema.copy
import dev.archx.schema.cueList

/** First source number for playbacks in the [ValueEngine]; lower ones belong to the GUI and consoles. */
const val FIRST_PLAYBACK_SOURCE = 1000

/** Cue numbers count in thousandths, see showfile.proto. */
const val WHOLE_CUE = 1000

/** Time a deleted list takes to go out. */
private const val FADE_OUT_MS = 1000

/** Not thread-safe, like [Playback]. */
class PlaybackDeck(lists: List<CueList>, private val engine: ValueEngine) {
    private var nextSource = FIRST_PLAYBACK_SOURCE
    private val playbacks = sortedMapOf<Int, Playback>()
    private val leaving = mutableListOf<Playback>()     // Deleted while playing; they still fade out.

    init {
        lists.forEach(::add)
    }

    /** The lists as they are now, including recorded cues, ascending by ID. */
    val lists: List<CueList> get() = playbacks.values.map { it.list }

    val all: Collection<Playback> get() = playbacks.values

    operator fun get(listId: Int): Playback? = playbacks[listId]

    /** Moves everything on and returns the targets whose value changed. */
    fun tick(now: Long, beat: Double = 0.0): Set<CueTarget> {
        val changed = (playbacks.values + leaving).flatMapTo(HashSet()) { it.tick(now, beat) }
        leaving.removeIf { !it.isRunning }
        return changed
    }

    /** Adds a list or replaces the one with the same ID, which keeps playing. Returns the targets this changed. */
    fun put(list: CueList): Set<CueTarget> {
        val playback = playbacks[list.id] ?: return emptySet<CueTarget>().also { add(list) }
        return playback.update(list)
    }

    /** Deletes a list. When it plays, it fades out first. Returns null when there is no such list. */
    fun remove(listId: Int, now: Long): Set<CueTarget>? {
        val playback = playbacks.remove(listId) ?: return null
        val released = playback.release(FADE_OUT_MS, now)
        if (playback.isRunning) leaving += playback
        return released
    }

    /** To be called after the patch changed. */
    fun retainTargets() = (playbacks.values + leaving).forEach { it.retainTargets() }

    /**
     * Stores [cue] in a list, replacing the one with the same number, and creates the list when it is missing.
     * Number zero appends after the last cue, at the next whole number. Returns the stored cue.
     */
    fun record(listId: Int, cue: Cue): Cue {
        require(listId >= 1) { "Cue list IDs must be at least 1" }
        val playback = playbacks[listId] ?: add(cueList { id = listId; name = "Liste $listId" })
        val cues = playback.list.cuesList
        val stored = if (cue.number != 0) cue else cue.copy { number = nextWhole(cues.lastOrNull()?.number ?: 0) }
        playback.update(withCues(playback.list, (cues.filter { it.number != stored.number } + stored).sortedBy { it.number }))
        return stored
    }

    /** Deletes a cue. The look on stage stays until the next cue starts. False when there is no such cue. */
    fun delete(listId: Int, number: Int): Boolean {
        val playback = playbacks[listId] ?: return false
        val rest = playback.list.cuesList.filter { it.number != number }
        if (rest.size == playback.list.cuesCount) return false
        playback.update(withCues(playback.list, rest))
        return true
    }

    private fun add(list: CueList): Playback = Playback(list, engine, nextSource++).also { playbacks[list.id] = it }

    private fun withCues(list: CueList, given: List<Cue>): CueList = list.copy {
        cues.clear()
        cues += given
    }

    private fun nextWhole(last: Int): Int = Math.addExact(last - last % WHOLE_CUE, WHOLE_CUE)
}
