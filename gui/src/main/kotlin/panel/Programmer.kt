package archx.gui.panel

import androidx.compose.runtime.mutableStateMapOf
import archx.gui.guilink.FixtureView

/** Parametergruppen wie an einem Pult. Der Buchstabe steht auf den Presets. */
enum class ParamGroup(val label: String, val letter: String) {
    INTENSITY("Intensität", "I"),
    POSITION("Position", "P"),
    COLOR("Farbe", "F"),
    BEAM("Beam", "B"),
}

private val colorNames = setOf("red", "green", "blue", "white", "amber", "uv", "lime", "cyan", "magenta", "yellow", "ctc", "cto", "ctb", "color", "hue", "saturation")

fun paramGroup(attribute: String): ParamGroup {
    val n = attribute.lowercase()
    return when {
        n == "dimmer" || n == "intensity" -> ParamGroup.INTENSITY
        n.startsWith("pan") || n.startsWith("tilt") -> ParamGroup.POSITION
        n in colorNames || n.startsWith("color") -> ParamGroup.COLOR
        else -> ParamGroup.BEAM
    }
}

/**
 * Was von Hand gesetzt wurde. Jeder Wert merkt sich, was vorher galt; [clear] und [release] stellen das wieder her.
 * Dimmer laufen über den [GrandMaster], hier steht immer der Wert davor.
 */
class Programmer(private val model: FaderPanelModel, private val gm: GrandMaster) {
    private val before = mutableStateMapOf<Pair<Int, String>, Float>()

    val size: Int get() = before.size
    val fixtures: Set<Int> get() = before.keys.mapTo(sortedSetOf()) { it.first }

    fun has(id: Int, attribute: String) = (id to attribute) in before

    fun level(id: Int, attribute: String): Float =
        if (attribute == GrandMaster.DIMMER) gm.shown(id) else model.valueOf(id, attribute) ?: 0f

    fun set(id: Int, attribute: String, value: Float) {
        if (!value.isFinite() || model.valueOf(id, attribute) == null) return
        before.getOrPut(id to attribute) { level(id, attribute) }
        write(id, attribute, value.coerceIn(0f, 1f))
    }

    /** Alle um denselben Betrag verschieben, Unterschiede bleiben. */
    fun move(ids: Collection<Int>, attribute: String, by: Float) = ids.forEach { set(it, attribute, level(it, attribute) + by) }

    /** Gleichmäßig von [from] bis [to] verteilen, in der Reihenfolge von [ids]. */
    fun spread(ids: List<Int>, attribute: String, from: Float, to: Float) =
        ids.forEachIndexed { i, id -> set(id, attribute, if (ids.size == 1) from else from + (to - from) * i / (ids.size - 1)) }

    fun release(ids: Collection<Int>, attributes: Collection<String>) {
        for (id in ids) for (a in attributes) before.remove(id to a)?.let { write(id, a, it) }
    }

    /** Leert den Programmer. Der Rückgabewert setzt alles wieder so, wie es war. */
    fun clear(): () -> Unit {
        val now = before.keys.toList().map { it to level(it.first, it.second) }
        val old = before.toMap()
        before.clear()
        for ((k, v) in old) write(k.first, k.second, v)
        return { for ((k, v) in now) set(k.first, k.second, v) }
    }

    /** Neue Show: nur noch, was es darin gibt. */
    fun retain(fixtures: List<FixtureView>) {
        val valid = fixtures.flatMapTo(HashSet()) { f -> f.attributes.map { f.patchId to it.name } }
        before.keys.toList().forEach { if (it !in valid) before.remove(it) }
    }

    private fun write(id: Int, attribute: String, v: Float) {
        if (attribute == GrandMaster.DIMMER) gm.setBase(listOf(id), v) else model.setValueFromUser(id, attribute, v)
    }
}
