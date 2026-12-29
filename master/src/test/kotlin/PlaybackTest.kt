// Tests cue playback with an artificial clock.
package archx.master.playback

import archx.master.guilink.GuiTestShows
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.Attribute.ATTRIBUTE_BLUE
import dev.archx.schema.Attribute.ATTRIBUTE_INTENSITY
import dev.archx.schema.Attribute.ATTRIBUTE_PAN
import dev.archx.schema.Attribute.ATTRIBUTE_RED
import dev.archx.schema.Cue
import dev.archx.schema.CueTrigger
import dev.archx.schema.cue
import dev.archx.schema.cueList
import dev.archx.schema.cueValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SOURCE = 7
private const val GUI = 1

class PlaybackTest {
    private val engine = ValueEngine(GuiTestShows.show(
        GuiTestShows.PatchSpec("Par", GuiTestShows.rgbDimmer, 1, 1),
        GuiTestShows.PatchSpec("Head", GuiTestShows.panTilt, 1, 10),
    ))

    private fun at(attribute: Attribute, level: Float, patch: Int = 1) = cueValue {
        patchId = patch
        this.attribute = attribute
        value = level
    }

    private fun cue(number: Int, vararg given: dev.archx.schema.CueValue, fade: Int = 0, delay: Int = 0, follow: Int? = null): Cue = cue {
        this.number = number
        fadeMs = fade
        delayMs = delay
        if (follow != null) {
            trigger = CueTrigger.CUE_TRIGGER_FOLLOW
            followMs = follow
        }
        values += given.toList()
    }

    private fun play(vararg given: Cue) = Playback(cueList { id = 1; cues += given.toList() }, engine, SOURCE)

    private fun ms(value: Int) = value * 1_000_000L
    private fun red() = engine.value(1, ATTRIBUTE_RED)
    private fun dimmer() = engine.value(1, ATTRIBUTE_INTENSITY)

    @Test
    fun aFadeRunsLinearlyAndEndsExactly() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 0.8f), fade = 1000))
        assertTrue(p.go(0))
        for ((time, expected) in listOf(0 to 0f, 500 to 0.4f, 1000 to 0.8f, 5000 to 0.8f)) {
            p.tick(ms(time))
            assertEquals(expected, dimmer())
        }
        assertFalse(p.isRunning)
        assertTrue(p.tick(ms(6000)).isEmpty())
    }

    @Test
    fun theDelayHoldsTheFadeBack() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 1000, delay = 500))
        p.go(0)
        p.tick(ms(499))
        assertEquals(0f, dimmer())
        p.tick(ms(1000))
        assertEquals(0.5f, dimmer())
    }

    @Test
    fun valuesTrackIntoLaterCues() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), at(ATTRIBUTE_RED, 1f)), cue(2000, at(ATTRIBUTE_RED, 0.25f)))
        p.go(0); p.tick(0)
        p.go(1); p.tick(1)
        assertEquals(1f, dimmer())
        assertEquals(0.25f, red())
        assertFalse(p.go(2), "there is no third cue")
        assertEquals(2000, p.current?.number)
    }

    @Test
    fun goingBackRestoresTheEarlierLookAndDropsWhatCameLater() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 1f)), cue(2000, at(ATTRIBUTE_RED, 0f), at(ATTRIBUTE_BLUE, 1f), at(ATTRIBUTE_INTENSITY, 1f)))
        p.go(0); p.tick(0)
        p.go(0); p.tick(0)
        assertTrue(p.back(0)); p.tick(0)
        assertEquals(1f, red())
        assertNull(engine.value(1, ATTRIBUTE_BLUE))
        assertNull(dimmer())
        assertFalse(p.back(0), "already on the first cue")
    }

    @Test
    fun jumpingGivesTheSameLookAsPlayingThrough() {
        val cues = arrayOf(cue(1000, at(ATTRIBUTE_INTENSITY, 1f)), cue(1500, at(ATTRIBUTE_RED, 0.5f)), cue(2000, at(ATTRIBUTE_BLUE, 1f)))
        val p = play(*cues)
        assertTrue(p.goTo(2000, 0)); p.tick(0)
        assertEquals(listOf<Float?>(1f, 0.5f, 1f), listOf(dimmer(), red(), engine.value(1, ATTRIBUTE_BLUE)))
        assertFalse(p.goTo(1700, 0))
    }

    @Test
    fun aNewCueContinuesFromTheMiddleOfARunningFade() {
        val p = play(cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 1000), cue(2000, at(ATTRIBUTE_INTENSITY, 0f), fade = 1000))
        p.go(0)
        p.tick(ms(500))
        p.go(ms(500))
        p.tick(ms(500))
        assertEquals(0.5f, dimmer())
        p.tick(ms(1000))
        assertEquals(0.25f, dimmer())
    }

    @Test
    fun followCuesStartOnTimeEvenAfterALateTick() {
        val p = play(
            cue(1000, at(ATTRIBUTE_INTENSITY, 1f), fade = 100),
            cue(2000, at(ATTRIBUTE_INTENSITY, 0f), fade = 1000, follow = 200),
            cue(3000, at(ATTRIBUTE_RED, 1f)),
        )
        p.go(0)
        p.tick(ms(299))
        assertEquals(1000, p.current?.number)
        p.tick(ms(800))                                     // due at 300, so already half way
        assertEquals(2000, p.current?.number)
        assertEquals(0.5f, dimmer())
        p.tick(ms(9000))
        assertEquals(2000, p.current?.number, "cue 3 waits for the operator")
    }

    @Test
    fun touchingAValueDuringTheFadeKeepsIt() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 1f), fade = 1000), cue(2000, at(ATTRIBUTE_RED, 0f)))
        p.go(0)
        p.tick(ms(500))
        engine.setValue(GUI, 1, ATTRIBUTE_RED, 0.1f)
        p.tick(ms(700))
        assertEquals(0.1f, red())
        p.go(ms(800)); p.tick(ms(800))
        assertEquals(0f, red(), "the next cue storing it takes over again")
    }

    @Test
    fun movementStartsFromWhereTheHeadIs() {
        val p = play(cue(1000, at(ATTRIBUTE_PAN, 1f, patch = 2), fade = 1000))
        engine.setValue(GUI, 2, ATTRIBUTE_PAN, 0.5f)
        p.go(0)
        p.tick(ms(500))
        assertEquals(0.75f, engine.value(2, ATTRIBUTE_PAN))
    }

    @Test
    fun takingOverFromAnotherSourceDoesNotJump() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 1f)), cue(2000, at(ATTRIBUTE_RED, 0f), fade = 1000))
        p.go(0); p.tick(0)
        engine.setValue(GUI, 1, ATTRIBUTE_RED, 0.2f)
        p.go(0); p.tick(0)
        assertEquals(0.2f, red())
        p.tick(ms(500))
        assertEquals(0.1f, red())
    }

    @Test
    fun releaseGivesEverythingBackToTheOtherSources() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 1f)))
        engine.setValue(GUI, 1, ATTRIBUTE_RED, 0.3f)
        p.go(0); p.tick(0)
        assertEquals(setOf(CueTarget(1, 0, ATTRIBUTE_RED)), p.release())
        assertEquals(0.3f, red())
        assertNull(p.current)
        assertEquals(1000, p.next?.number)
    }

    @Test
    fun valuesOfMissingFixturesAreSkipped() {
        val p = play(cue(1000, at(ATTRIBUTE_RED, 1f, patch = 99), at(ATTRIBUTE_PAN, 1f), at(ATTRIBUTE_RED, 1f)))
        p.go(0)
        assertEquals(setOf(CueTarget(1, 0, ATTRIBUTE_RED)), p.tick(0))
    }
}
