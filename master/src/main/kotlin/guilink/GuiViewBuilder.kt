package archx.master.guilink

import archx.guilink.proto.AttributeView
import archx.guilink.proto.CellView
import archx.guilink.proto.FixtureView
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowView
import dev.archx.schema.Attribute
import dev.archx.schema.ChannelDef
import dev.archx.schema.FixtureType
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile


/** Hilfe (fertig): Ein Patch erzeugt nur Ausgabe, wenn Universum >= 1 und Adresse 1..512 gesetzt sind. */
fun isOutputPatch(patch: PatchEntry): Boolean = patch.universe >= 1 && patch.address in 1..512

/** Hilfe (fertig): Höchster Rohwert eines Kanals: 65535 mit Feinkanal (16 Bit), sonst 255. */
fun maxRawValue(channel: ChannelDef): Int = if (channel.fineOffset > 0) 65535 else 255

/**
 * Welche Attribute die GUI für einen Patch als Regler anbietet, nur gemeinsame Kanäle (Zelle 0).
 * Die Zellen von Pixel-Fixtures stehen getrennt davon in `FixtureView.cells`.
 *
 * Regeln (GuiViewBuilderTest):
 *  - Reihenfolge der Kanäle (wie in `type.channelsList`), jedes Attribut nur einmal (erstes Vorkommen);
 *    ein 16-Bit-Kanal (fineOffset > 0) ist EIN Attribut.
 *  - ATTRIBUTE_UNSPECIFIED wird übersprungen.
 *  - [virtualDimmer]: INTENSITY steht immer in der Liste, auch ohne physischen Dimmerkanal. Gibt es
 *    keinen, kommt es an den ANFANG; gibt es einen, bleibt er an seiner Stelle (nicht doppelt).
 */
fun controllableAttributes(type: FixtureType, virtualDimmer: Boolean): List<Attribute> {
    val attributes = attributesOf(type.channelsList)

    // 2. Virtual Dimmer: Wenn aktiv und noch kein physischer INTENSITY-Kanal existiert, an den Anfang setzen
    return if (virtualDimmer && Attribute.ATTRIBUTE_INTENSITY !in attributes) {
        listOf(Attribute.ATTRIBUTE_INTENSITY) + attributes
    } else {
        attributes
    }
}

/**
 * Baut die Sicht auf die Show für die GUI (`MasterToGui.show_view`).
 *
 * Regeln (GuiViewBuilderTest):
 *  - Nur Patches mit [isOutputPatch] UND vorhandenem Fixture-Typ, in der Reihenfolge von `show.patchList`.
 *  - Pro Patch: patchId, name, universe und address UNVERÄNDERT aus der Show (Show-Nummern, einsbasiert).
 *  - Pro Attribut aus [controllableAttributes]: Name über [AttributeNames.nameOf], Wert =
 *    `valueOf(patchId, zelle, attribute)` wenn nicht null, sonst Standardwert des Kanals
 *    (`defaultValue / maxRawValue(kanal)`, Kanal = erster mit diesem Attribut), sonst 0.
 *    Immer auf 0.0..1.0 begrenzt. Virtual-Dimmer ohne Kanal: 0.
 *  - Pixel-Fixtures: je SubFixtureDef eine CellView, in der Reihenfolge des Typs.
 *  - Leere Show -> `show_view` ohne Fixtures (trotzdem gesetztes oneof!).
 */
fun buildShowView(show: Showfile, valueOf: (patchId: Int, cell: Int, attribute: Attribute) -> Float?): MasterToGui {
    val fixtureTypesById = show.fixtureTypesList.associateBy { it.id }
    val showViewBuilder = ShowView.newBuilder()

    for (patch in show.patchList) {
        if (!isOutputPatch(patch)) continue
        val fixtureType = fixtureTypesById[patch.fixtureTypeId] ?: continue

        fun views(cell: Int, channels: List<ChannelDef>, attributes: List<Attribute>): List<AttributeView> =
            attributes.mapNotNull { attribute ->
                val name = AttributeNames.nameOf(attribute) ?: return@mapNotNull null
                val value = valueOf(patch.id, cell, attribute) ?: defaultValue(channels, attribute)
                AttributeView.newBuilder().setName(name).setValue(value.coerceIn(0f, 1f)).build()
            }

        val fixtureBuilder = FixtureView.newBuilder()
            .setPatchId(patch.id)
            .setName(patch.name)
            .setUniverse(patch.universe)
            .setAddress(patch.address)
            .setChannelCount(fixtureType.channelCount)
            .addAllAttributes(views(0, fixtureType.channelsList, controllableAttributes(fixtureType, patch.virtualDimmer)))
        for (cell in fixtureType.subFixturesList) {
            fixtureBuilder.addCells(
                CellView.newBuilder().setIndex(cell.index).setName(cell.name)
                    .addAllAttributes(views(cell.index, cell.channelsList, attributesOf(cell.channelsList))),
            )
        }
        showViewBuilder.addFixtures(fixtureBuilder)
    }
    return MasterToGui.newBuilder()
        .setShowView(showViewBuilder.build())
        .build()
}

private fun attributesOf(channels: List<ChannelDef>): List<Attribute> = channels
    .map { it.attribute }
    .filter { it != Attribute.ATTRIBUTE_UNSPECIFIED && it != Attribute.UNRECOGNIZED }
    .distinct()

private fun defaultValue(channels: List<ChannelDef>, attribute: Attribute): Float {
    val channel = channels.firstOrNull { it.attribute == attribute } ?: return 0f
    return channel.defaultValue.toFloat() / maxRawValue(channel)
}
