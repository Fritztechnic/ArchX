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

/** Not thread-safe, like [Playback]. */
class PlaybackDeck(lists: List<CueList>, private val engine: ValueEngine) {
    private var nextSource = FIRST_PLAYBACK_SOURCE
    private val playbacks = sortedMapOf<Int, Playback>()

    init {
        lists.forEach(::add)
    }

    /** The lists as they are now, including recorded cues, ascending by ID. */
    val lists: List<CueList> get() = playbacks.values.map { it.list }

    val all: Collection<Playback> get() = playbacks.values

    operator fun get(listId: Int): Playback? = playbacks[listId]

    fun tick(now: Long): Map<Int, Set<CueTarget>> =
        playbacks.mapValues { (_, playback) -> playback.tick(now) }.filterValues { it.isNotEmpty() }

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
