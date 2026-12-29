package archx.master.playback

import dev.archx.schema.Waveform
import dev.archx.schema.effect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TempoTest {
    private val second = 1_000_000_000L

    @Test
    fun aMinuteHasAsManyBeatsAsTheTempoSays() {
        val tempo = Tempo(90)
        tempo.advance(5 * second)
        assertEquals(0.0, tempo.beat)
        assertEquals(90.0, tempo.advance(65 * second), 1e-9)
    }

    @Test
    fun aNewTempoContinuesFromTheSamePosition() {
        val tempo = Tempo(60)
        tempo.advance(0)
        tempo.advance(second)
        tempo.bpm = 120
        assertEquals(1.0, tempo.beat, 1e-9)
        assertEquals(3.0, tempo.advance(2 * second), 1e-9)
    }

    @Test
    fun theTempoStaysPlayable() {
        assertEquals(20, Tempo(0).bpm)
        assertEquals(300, Tempo(5000).bpm)
    }

    @Test
    fun effectsSwingByHalfTheirSizeToEachSide() {
        val e = effect { waveform = Waveform.WAVEFORM_SINE; size = 0.6f; beats = 4f }
        assertEquals(0f, e.offset(0.0), 1e-6f)
        assertEquals(0.3f, e.offset(1.0), 1e-6f)
        assertEquals(-0.3f, e.offset(3.0), 1e-6f)
    }

    @Test
    fun allShapesStayInRangeAndRepeatExceptTheRandomOne() {
        for (wave in Waveform.entries - Waveform.UNRECOGNIZED) {
            val levels = (0 until 200).map { wave.at(it / 20.0) }
            assertTrue(levels.all { it in -1f..1f }, "$wave")
            if (wave != Waveform.WAVEFORM_RANDOM) assertEquals(wave.at(0.37), wave.at(5.37), 1e-5f)
        }
        val cycles = (0 until 50).map { Waveform.WAVEFORM_RANDOM.at(it + 0.5) }
        assertEquals(50, cycles.distinct().size)
        assertEquals(Waveform.WAVEFORM_RANDOM.at(3.1), Waveform.WAVEFORM_RANDOM.at(3.9))
    }
}
