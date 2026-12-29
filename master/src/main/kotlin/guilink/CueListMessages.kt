package archx.master.guilink

import archx.guilink.proto.CueData
import archx.guilink.proto.CueListData
import archx.guilink.proto.SetValue
import dev.archx.schema.Attribute
import dev.archx.schema.Cue
import dev.archx.schema.CueList
import dev.archx.schema.CueTrigger
import dev.archx.schema.CueValue
import dev.archx.schema.Effect
import dev.archx.schema.Waveform
import patchbuilding.isUsable
import archx.guilink.proto.Effect as LinkEffect

// Übersetzt Cuelisten zwischen Showfile und GUI-Protokoll. Die GUI kennt das Showfile nicht.

fun linkEffect(effect: Effect): LinkEffect = LinkEffect.newBuilder()
    .setWave(effect.waveformValue).setSize(effect.size).setBeats(effect.beats).setPhase(effect.phase).build()

/** Null, wenn sich damit nicht rechnen lässt. */
fun showEffect(effect: LinkEffect): Effect? = Effect.newBuilder()
    .setWaveform(Waveform.forNumber(effect.wave) ?: return null)
    .setSize(effect.size).setBeats(effect.beats).setPhase(effect.phase).build().takeIf(::isUsable)

fun linkValue(patchId: Int, cell: Int, attribute: Attribute, value: Float, effect: Effect?, source: String): SetValue? {
    val message = SetValue.newBuilder()
        .setPatchId(patchId).setCell(cell).setValue(value).setSource(source)
        .setAttribute(AttributeNames.nameOf(attribute) ?: return null)
    if (effect != null) message.effect = linkEffect(effect)
    return message.build()
}

fun linkCueList(list: CueList): CueListData = CueListData.newBuilder()
    .setId(list.id).setName(list.name).setLoop(list.loop).setColor(list.color)
    .setSlot(if (list.slot > 0) list.slot else list.id)
    .addAllCues(list.cuesList.map(::linkCue))
    .build()

private fun linkCue(cue: Cue): CueData {
    val message = CueData.newBuilder()
        .setId(cue.id).setNumber(cue.number).setName(cue.name).setFadeMs(cue.fadeMs).setDelayMs(cue.delayMs)
        .addAllValues(cue.valuesList.mapNotNull {
            linkValue(it.patchId, it.cell, it.attribute, it.value, if (it.hasEffect()) it.effect else null, it.source)
        })
    if (cue.trigger == CueTrigger.CUE_TRIGGER_FOLLOW) message.followMs = cue.followMs
    return message.build()
}

/**
 * Null, wenn die Liste ungültig ist. Werte mit unbekanntem Namen entfallen; Werte von Fixtures, die es gerade nicht gibt,
 * bleiben: nach dem Rückgängigmachen einer Patch-Änderung gelten sie wieder.
 */
fun showCueList(data: CueListData): CueList? {
    if (data.id < 1 || data.slot < 0) return null
    val cues = data.cuesList.map { showCue(it) ?: return null }
    if (cues.zipWithNext().any { (a, b) -> a.number >= b.number }) return null
    return CueList.newBuilder()
        .setId(data.id).setName(data.name).setLoop(data.loop).setSlot(data.slot).setColor(data.color).addAllCues(cues)
        .build()
}

private fun showCue(data: CueData): Cue? {
    if (data.number < 1 || data.fadeMs < 0 || data.delayMs < 0 || data.followMs < 0) return null
    val cue = Cue.newBuilder().setId(data.id).setNumber(data.number).setName(data.name).setFadeMs(data.fadeMs).setDelayMs(data.delayMs)
    if (data.hasFollowMs()) cue.setTrigger(CueTrigger.CUE_TRIGGER_FOLLOW).setFollowMs(data.followMs)
    for (v in data.valuesList) {
        val attribute = AttributeNames.attributeFromName(v.attribute) ?: continue
        if (v.value !in 0f..1f) return null
        val value = CueValue.newBuilder().setPatchId(v.patchId).setCell(v.cell).setAttribute(attribute).setValue(v.value).setSource(v.source)
        if (v.hasEffect()) value.effect = showEffect(v.effect) ?: return null
        cue.addValues(value)
    }
    return cue.build()
}
