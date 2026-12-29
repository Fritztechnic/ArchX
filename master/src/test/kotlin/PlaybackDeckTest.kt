// Tests recording and deleting cues.
package archx.master.playback

import archx.master.guilink.GuiTestShows
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.Cue
import dev.archx.schema.cue
import dev.archx.schema.cueValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackDeckTest {
    private val engine = ValueEngine(GuiTestShows.show(GuiTestShows.PatchSpec("Par", GuiTestShows.rgb, 1, 1)))
    private val deck = PlaybackDeck(emptyList(), engine)

    private fun red(number: Int, level: Float): Cue = cue {
        this.number = number
        values += cueValue { patchId = 1; attribute = Attribute.ATTRIBUTE_RED; value = level }
    }

    private fun numbers(listId: Int) = deck[listId]?.list?.cuesList?.map { it.number }

    @Test
    fun cuesAreSortedAndZeroAppends() {
        deck.record(1, red(2500, 1f))
        deck.record(1, red(1000, 1f))
        assertEquals(3000, deck.record(1, red(0, 1f)).number)
        assertEquals(listOf(1000, 2500, 3000), numbers(1))
        assertEquals(1000, deck.record(4, red(0, 1f)).number)
        assertEquals(listOf(1, 4), deck.lists.map { it.id })
    }

    @Test
    fun recordingAnExistingNumberReplacesIt() {
        deck.record(1, red(1000, 1f))
        deck.record(1, red(1000, 0.5f))
        assertEquals(0.5f, deck[1]!!.list.cuesList.single().valuesList.single().value)
    }

    // The operator edits while the list is running.
    @Test
    fun deletingTheActiveCueContinuesWithTheOneAfterIt() {
        for (n in 1..3) deck.record(1, red(n * WHOLE_CUE, n / 4f))
        val playback = deck[1]!!
        playback.goTo(2000, 0)
        deck.tick(0)
        assertTrue(deck.delete(1, 2000))
        assertEquals(0.5f, engine.value(1, Attribute.ATTRIBUTE_RED))
        playback.go(0)
        deck.tick(0)
        assertEquals(3000, playback.current?.number)
        assertFalse(deck.delete(1, 2000))
        assertFalse(deck.delete(9, 1000))
    }

    @Test
    fun listZeroIsRejected() {
        assertFailsWith<IllegalArgumentException> { deck.record(0, red(1000, 1f)) }
    }
}
