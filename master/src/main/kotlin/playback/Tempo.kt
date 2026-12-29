// The common clock of all effects, and the shapes they follow.
package archx.master.playback

import dev.archx.schema.Effect
import dev.archx.schema.Waveform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

const val DEFAULT_BPM = 120
val BPM_RANGE = 20..300

/** Counts beats. Changing the tempo keeps the position, so running effects do not jump. Not thread-safe. */
class Tempo(bpm: Int = DEFAULT_BPM) {
    var bpm: Int = bpm.coerceIn(BPM_RANGE)
        set(value) { field = value.coerceIn(BPM_RANGE) }

    var beat = 0.0
        private set
    private var last: Long? = null

    /** Moves on to [now] in nanoseconds and returns the new position. */
    fun advance(now: Long): Double {
        beat += (now - (last ?: now)).coerceAtLeast(0) / NANOS_PER_MINUTE * bpm
        last = now
        return beat
    }

    private companion object {
        const val NANOS_PER_MINUTE = 60_000_000_000.0
    }
}

/** Distance from the center at [beat]: at most half the size to either side. */
fun Effect.offset(beat: Double): Float = size / 2 * waveform.at(beat / beats + phase)

/** Height of the shape, -1..1. Whole numbers of [position] count the cycles. The GUI draws the same shapes (Effects.kt). */
fun Waveform.at(position: Double): Float {
    val p = position - floor(position)
    return when (this) {
        Waveform.WAVEFORM_TRIANGLE -> (1 - 4 * abs(p - 0.5)).toFloat()
        Waveform.WAVEFORM_UP -> (2 * p - 1).toFloat()
        Waveform.WAVEFORM_DOWN -> (1 - 2 * p).toFloat()
        Waveform.WAVEFORM_SQUARE -> if (p < 0.5) 1f else -1f
        Waveform.WAVEFORM_PULSE -> if (p < 0.2) 1f else -1f
        Waveform.WAVEFORM_RANDOM -> noise(floor(position).toLong())
        else -> sin(2 * PI * p).toFloat()
    }
}

/** Looks random, but the same cycle always gets the same level. */
private fun noise(cycle: Long): Float {
    var h = cycle * 0x9E3779B97F4A7C15uL.toLong()
    h = h xor (h ushr 29)
    h *= 0xBF58476D1CE4E5B9uL.toLong()
    return ((h ushr 40).toDouble() / (1 shl 24) * 2 - 1).toFloat()
}
