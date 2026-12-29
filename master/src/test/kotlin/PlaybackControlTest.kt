// Tests effects, pauses, loops, the list master, fading out, and edits while a list plays.
package archx.master.playback

import archx.master.guilink.GuiTestShows
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.Attribute.ATTRIBUTE_INTENSITY
import dev.archx.schema.Attribute.ATTRIBUTE_PAN
import dev.archx.schema.Attribute.ATTRIBUTE_RED
import dev.archx.schema.Cue
import dev.archx.schema.CueTrigger
import dev.archx.schema.CueValue
import dev.archx.schema.Waveform
import dev.archx.schema.cue
import dev.archx.schema.cueList
import dev.archx.schema.cueValue
import dev.archx.schema.effect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackControlTest {
    private val engine = ValueEngine(GuiTestShows.show(
        GuiTestShows.PatchSpec("Par", GuiTestShows.rgbDimmer, 1, 1),
        GuiTestShows.PatchSpec("Head", GuiTestShows.panTilt, 1, 10),
    ))
    private val sine = effect { waveform = Waveform.WAVEFORM_SINE; size = 0.4f; beats = 4f }

    private fun at(attribute: Attribute, level: Float, patch: Int = 1, preset: String = "", moving: Boolean = false): CueValue = cueValue {
        patchId = patch
        this.attribute = attribute
        value = level
        source = preset
        if (moving) effect = sine
    }

    private fun cue(number: Int, vararg given: CueValue, fade: Int = 0, follow: Int? = null, cueId: Int = 0): Cue = cue {
        id = cueId
        this.number = number
        fadeMs = fade
        if (follow != null) {
            trigger = CueTrigger.CUE_TRIGGER_FOLLOW
            followMs = follow
        }
        values += given.toList()
    }

    private fun list(vararg given: Cue, looped: Boolean = false) = cueList { id = 1; loop = looped; cues += given.toList() }
    private fun play(vararg given: Cue, looped: Boolean = false) = Playback(list(*given, looped = looped), engine, 7)
    private fun ms(value: Int) = value * 1_000_000L
    private fun dimmer() = engine.value(1, ATTRIBUTE_INTENSITY)

    @Test
    fun anEffectSwellsWithTheFadeAndThenKeepsMoving() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 0.5f, moving = true), fade = 1000))
        p.go(0)
        // A quarter of the cycle is the highest point: 0.2 above the center.
        p.tick(ms(500), beat = 1.0)
        assertEquals(0.25f + 0.1f, engine.value(1, ATTRIBUTE_RED)!!, 1e-5f)
        p.tick(ms(1000), beat = 1.0)
        assertEquals(0.7f, engine.value(1, ATTRIBUTE_RED)!!, 1e-5f)
        assertFalse(p.isRunning)
        assertEquals(setOf(CueTarget(1, 0, ATTRIBUTE_RED)), p.tick(ms(1100), beat = 3.0))
        assertEquals(0.3f, engine.value(1, ATTRIBUTE_RED)!!, 1e-5f)
    }

    @Test
    fun theNextCueStopsAnEffectWithoutAJump() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 0.5f, moving = true)), cue(2000, at(ATTRIBUTE_RED, 0.5f), fade = 1000))
        p.go(0)
        p.tick(0, beat = 1.0)
        p.go(ms(10))
        assertEquals(0.7f, engine.value(1, ATTRIBUTE_RED)!!, 1e-5f)
        p.tick(ms(510), beat = 1.0)
        assertEquals(0.6f, engine.value(1, ATTRIBUTE_RED)!!, 1e-5f)
        p.tick(ms(1010), beat = 1.0)
        assertEquals(0.5f, engine.value(1, ATTRIBUTE_RED))
        assertTrue(p.tick(ms(1100), beat = 2.0).isEmpty())
    }

    @Test
    fun aPauseHoldsTheFadeAndGoContinuesIt() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 1000), cue(2000, at(ATTRIBUTE_INTENSITY, 0f)))
        p.go(0)
        p.tick(ms(400))
        assertTrue(p.pause(ms(400)))
        assertFalse(p.pause(ms(500)))
        p.tick(ms(9000))
        assertEquals(0.4f, dimmer())
        assertEquals(400, p.elapsedMs(ms(9000)))
        assertTrue(p.go(ms(10_000)))
        assertEquals(1000, p.current?.number)
        p.tick(ms(10_100))
        assertEquals(0.5f, dimmer()!!, 1e-5f)
    }

    @Test
    fun aPauseAlsoHoldsTheFollowUp() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f)), cue(2000, at(ATTRIBUTE_INTENSITY, 0.5f), follow = 1000))
        p.go(0)
        p.tick(ms(500))
        p.pause(ms(500))
        p.tick(ms(5000))
        assertEquals(1f, dimmer())
        p.resume(ms(5000))
        p.tick(ms(5499))
        assertEquals(1f, dimmer())
        p.tick(ms(5500))
        assertEquals(0.5f, dimmer())
    }

    @Test
    fun aLoopStartsOverAndStaysInTime() {
        val p = play(
            cue(1000, at(ATTRIBUTE_INTENSITY, 1f), follow = 100), cue(2000, at(ATTRIBUTE_INTENSITY, 0f), follow = 100), looped = true,
        )
        p.go(0)
        for (time in 0..1000 step 23) p.tick(ms(time))
        p.tick(ms(1050))
        assertEquals(1000, p.current?.number)
        p.tick(ms(1150))
        assertEquals(2000, p.current?.number)
        assertEquals(1000, p.next?.number)
    }

    @Test
    fun aLoopDoesNotChaseALongGap() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), follow = 100), cue(2000, at(ATTRIBUTE_INTENSITY, 0f), follow = 100), looped = true)
        p.go(0)
        p.tick(ms(3_600_000))
        p.tick(ms(3_600_050))
        val cue = p.current
        p.tick(ms(3_600_099))
        assertEquals(cue, p.current)
    }

    @Test
    fun theListMasterScalesOnlyTheLight() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 0.8f), at(ATTRIBUTE_RED, 1f)))
        p.go(0)
        p.tick(0)
        assertEquals(setOf(CueTarget(1, 0, ATTRIBUTE_INTENSITY)), p.setLevel(0.5f))
        assertEquals(0.4f, dimmer())
        assertEquals(1f, engine.value(1, ATTRIBUTE_RED))
        p.setLevel(1f)
        assertEquals(0.8f, dimmer())
    }

    @Test
    fun aListFadesOutToWhatLiesBelow() {
        engine.setValue(3, 2, ATTRIBUTE_PAN, 0.1f)
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), at(ATTRIBUTE_PAN, 0.9f, patch = 2)))
        p.go(0)
        p.tick(0)
        assertTrue(p.release(1000, ms(1000)).isEmpty())
        assertTrue(p.isReleasing)
        p.tick(ms(1500))
        assertEquals(0.5f, dimmer())
        assertEquals(0.5f, engine.value(2, ATTRIBUTE_PAN)!!, 1e-5f)
        p.tick(ms(2000))
        assertNull(dimmer())
        assertEquals(0.1f, engine.value(2, ATTRIBUTE_PAN))
        assertFalse(p.isRunning)
        assertEquals(1000, p.next?.number)
    }

    @Test
    fun goDuringTheFadeOutStartsOverFromTheCurrentLight() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 1000))
        p.go(0)
        p.tick(ms(1000))
        p.release(1000, ms(1000))
        p.tick(ms(1500))
        p.go(ms(1500))
        p.tick(ms(1500))
        assertEquals(0.5f, dimmer())
        p.tick(ms(2500))
        assertEquals(1f, dimmer())
    }

    @Test
    fun anEditedPresetReachesTheRunningCueButAnEditedValueWaits() {
        fun look(level: Float) = cue(1000, at(ATTRIBUTE_RED, level, preset = "COLOR.3"), at(ATTRIBUTE_INTENSITY, level))
        val p = play(look(0.2f))
        p.go(0)
        p.tick(0)
        assertEquals(setOf(CueTarget(1, 0, ATTRIBUTE_RED)), p.update(list(look(0.6f))))
        assertEquals(0.6f, engine.value(1, ATTRIBUTE_RED))
        assertEquals(0.2f, dimmer())
    }

    @Test
    fun aRunningCueKeepsRunningWhenItsNumberChanges() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), cueId = 5), cue(2000, at(ATTRIBUTE_INTENSITY, 0f), cueId = 6))
        p.go(0)
        p.update(list(cue(2000, at(ATTRIBUTE_INTENSITY, 0f), cueId = 6), cue(3000, at(ATTRIBUTE_INTENSITY, 1f), cueId = 5)))
        assertEquals(3000, p.current?.number)
        assertNull(p.next)
    }

    @Test
    fun aRemovedFixtureIsForgotten() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), at(ATTRIBUTE_PAN, 1f, patch = 2, moving = true), fade = 1000))
        p.go(0)
        engine.replaceShow(engine.show.toBuilder().removePatch(1).build())
        p.retainTargets()
        p.tick(ms(500))
        assertEquals(0.5f, dimmer())
        assertTrue(p.release().none { it.patchId == 2 })
    }

    @Test
    fun aDeletedListFadesOutInTheDeck() {
        val deck = PlaybackDeck(listOf(list(cue(1000, at(ATTRIBUTE_INTENSITY, 1f)))), engine)
        deck[1]!!.go(0)
        deck.tick(0)
        deck.remove(1, 0)
        assertNull(deck[1])
        deck.tick(ms(500))
        assertEquals(0.5f, dimmer())
        deck.tick(ms(1000))
        assertNull(dimmer())
        assertNull(deck.remove(1, 0))
    }

    @Test
    fun theRevisionCountsStepsAndNotEveryTick() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 1000))
        p.go(0)
        val started = p.revision
        for (time in 0 until 1000 step 100) p.tick(ms(time))
        assertEquals(started, p.revision)
        p.tick(ms(1000))
        assertTrue(p.revision > started)
    }
}
