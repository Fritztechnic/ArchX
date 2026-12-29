package archx.gui.panel

import archx.gui.guilink.CueData
import archx.gui.guilink.CueListData
import archx.gui.guilink.EffectData
import archx.gui.guilink.ValueData
import kotlin.math.roundToInt

// Übersetzt Werte und Cuelisten in das, was der Master versteht, und zurück.

fun valueData(k: Channel, l: Look): ValueData = ValueData(
    targetOf(k.first), k.second, l.value.coerceIn(0f, 1f), l.fx?.let { EffectData(it.wave.ordinal, it.size, it.beats, it.phase) }, l.ref?.let { "${it.group.name}.${it.slot}" }.orEmpty(),
)

fun channelOf(v: ValueData): Channel = cellId(v.target.patchId, v.target.cell) to v.attribute

fun lookOf(v: ValueData): Look {
    val fx = v.effect?.let { e -> Wave.entries.getOrNull(e.wave)?.let { Fx(it, e.size, e.beats, e.phase) } }
    val ref = v.source.split('.').takeIf { it.size == 2 }?.let { (g, s) -> ParamGroup.entries.firstOrNull { it.name == g }?.let { group -> s.toIntOrNull()?.let { PresetRef(group, it) } } }
    return Look(v.value, fx, ref)
}

/** Die Nummern der Cues in Tausendsteln, immer aufsteigend, auch wenn zwei erst dahinter verschieden sind. */
fun Cuelist.numbers(): List<Int> {
    var last = 0
    return cues.map { c -> maxOf(last + 1, (c.number.toDouble() * 1000).roundToInt()).also { last = it } }
}

/** [resolve] liefert den Wert, der gerade gilt, bei einem Verweis also den des Presets. */
fun cueListData(l: Cuelist, resolve: (Channel, Look) -> Float): CueListData {
    val numbers = l.numbers()
    return CueListData(l.id, l.name, l.slot, l.color, l.loop, l.cues.mapIndexed { i, c ->
        CueData(c.id, numbers[i], c.name, ms(c.fade), ms(c.delay), c.auto?.let(::ms), c.looks.map { (k, look) -> valueData(k, look.copy(value = resolve(k, look))) })
    })
}

/** [newId] vergibt Ids für Cues, die noch keine haben. */
fun cuelistOf(d: CueListData, newId: () -> Int): Cuelist = Cuelist(d.id, d.slot, d.name, d.cues.map { c ->
    Cue(if (c.id > 0) c.id else newId(), c.number / 1000f, c.name, c.values.associateTo(LinkedHashMap()) { channelOf(it) to lookOf(it) }, c.fadeMs / 1000f, c.delayMs / 1000f, c.followMs?.let { it / 1000f })
}, d.loop, d.color)

private fun ms(seconds: Float) = (seconds * 1000.0).roundToInt().coerceAtLeast(0)
