package archx.gui.panel

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/** Ein Parameter einer Fixture. */
typealias Channel = Pair<Int, String>

/** Form einer Schwingung, [at] liefert -1..1 für eine Phase von 0..1. */
enum class Wave(val label: String) {
    SINE("Welle"), TRIANGLE("Dreieck"), UP("Anstieg"), DOWN("Abfall"), SQUARE("An/Aus"), PULSE("Puls"), RANDOM("Zufall");

    fun at(position: Double): Float {
        val p = position - floor(position)
        return when (this) {
            SINE -> sin(2 * PI * p).toFloat()
            TRIANGLE -> (1 - 4 * abs(p - 0.5)).toFloat()
            UP -> (2 * p - 1).toFloat()
            DOWN -> (1 - 2 * p).toFloat()
            SQUARE -> if (p < 0.5) 1f else -1f
            PULSE -> if (p < 0.2) 1f else -1f
            // je Durchlauf ein neuer, aber immer gleicher Wert
            RANDOM -> { var h = floor(position).toLong() * 0x9E3779B97F4A7C15uL.toLong(); h = h xor (h ushr 29); h *= 0xBF58476D1CE4E5B9uL.toLong(); ((h ushr 40).toDouble() / (1 shl 24) * 2 - 1).toFloat() }
        }
    }
}

/** Bewegung um einen Wert. [size] ist der ganze Hub, [beats] die Dauer eines Durchlaufs, [phase] der Versatz (0..1). */
data class Fx(val wave: Wave, val size: Float, val beats: Float, val phase: Float = 0f) {
    fun offset(beat: Double): Float = size / 2 * wave.at(beat / beats + phase)
}

/** Was ein Cue oder der Programmer für einen Parameter vorsieht. */
data class Look(val value: Float, val fx: Fx? = null)

/** Teil einer Vorlage: Form, Phase und Tempo relativ zu den Einstellungen. Mit [center] schwingt es um diesen Wert statt um den aktuellen. */
class FxPart(val attribute: String, val wave: Wave, val phase: Float = 0f, val speed: Float = 1f, val center: Float? = null)

class FxTemplate(val name: String, val group: ParamGroup, val parts: List<FxPart>) {
    /** Verteilt den Effekt auf [ids], [spread] ist der Versatz von der ersten bis zur letzten Fixture. */
    fun apply(programmer: Programmer, ids: List<Int>, size: Float, beats: Float, spread: Float, backwards: Boolean) {
        for (part in parts) {
            val usable = ids.filter { programmer.exists(it, part.attribute) }
            usable.forEachIndexed { i, id ->
                val shift = spread * i / usable.size * if (backwards) 1 else -1
                // läuft schon ein Effekt, bleibt seine Mitte
                if (programmer.fx(id, part.attribute) == null) part.center?.let { programmer.set(id, part.attribute, it) }
                programmer.setFx(id, part.attribute, Fx(part.wave, size, beats / part.speed, part.phase + shift))
            }
        }
    }

    companion object {
        private fun rgb(wave: Wave) = listOf("Red", "Green", "Blue").mapIndexed { i, a -> FxPart(a, wave, i / 3f, center = 0.5f) }
        private fun dimmer(wave: Wave) = listOf(FxPart("Dimmer", wave, center = 0.5f))

        val all = listOf(
            FxTemplate("Dimmer-Welle", ParamGroup.INTENSITY, dimmer(Wave.SINE)),
            FxTemplate("Lauflicht", ParamGroup.INTENSITY, dimmer(Wave.PULSE)),
            FxTemplate("An/Aus", ParamGroup.INTENSITY, dimmer(Wave.SQUARE)),
            FxTemplate("Anstieg", ParamGroup.INTENSITY, dimmer(Wave.UP)),
            FxTemplate("Abfall", ParamGroup.INTENSITY, dimmer(Wave.DOWN)),
            FxTemplate("Zufall", ParamGroup.INTENSITY, dimmer(Wave.RANDOM)),
            FxTemplate("Kreis", ParamGroup.POSITION, listOf(FxPart("Pan", Wave.SINE), FxPart("Tilt", Wave.SINE, 0.25f))),
            FxTemplate("Acht", ParamGroup.POSITION, listOf(FxPart("Pan", Wave.SINE), FxPart("Tilt", Wave.SINE, speed = 2f))),
            FxTemplate("Pan-Schwenk", ParamGroup.POSITION, listOf(FxPart("Pan", Wave.SINE))),
            FxTemplate("Tilt-Schwenk", ParamGroup.POSITION, listOf(FxPart("Tilt", Wave.SINE))),
            FxTemplate("Regenbogen", ParamGroup.COLOR, rgb(Wave.SINE)),
            FxTemplate("Farbwechsel", ParamGroup.COLOR, rgb(Wave.SQUARE)),
        )
    }
}
