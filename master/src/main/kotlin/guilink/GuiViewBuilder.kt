package archx.master.guilink

import archx.guilink.proto.AttributeView
import archx.guilink.proto.FixtureView
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowView
import archx.guilink.proto.showView
import dev.archx.schema.Attribute
import dev.archx.schema.ChannelDef
import dev.archx.schema.FixtureType
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile
import dev.archx.schema.fixtureType


/** Hilfe (fertig): Ein Patch erzeugt nur Ausgabe, wenn Universum >= 1 und Adresse 1..512 gesetzt sind. */
fun isOutputPatch(patch: PatchEntry): Boolean = patch.universe >= 1 && patch.address in 1..512

/** Hilfe (fertig): Höchster Rohwert eines Kanals: 65535 mit Feinkanal (16 Bit), sonst 255. */
fun maxRawValue(channel: ChannelDef): Int = if (channel.fineOffset > 0) 65535 else 255

/**
 * Welche Attribute die GUI für einen Patch als Regler anbietet. Nur gemeinsame Kanäle (Zelle 0);
 * Zellen von Pixel-Fixtures (SubFixtureDef) kommen später (dafür bräuchte das Protokoll ein cell-Feld).
 *
 * Regeln (GuiViewBuilderTest):
 *  - Reihenfolge der Kanäle (wie in `type.channelsList`), jedes Attribut nur einmal (erstes Vorkommen);
 *    ein 16-Bit-Kanal (fineOffset > 0) ist EIN Attribut.
 *  - ATTRIBUTE_UNSPECIFIED wird übersprungen.
 *  - [virtualDimmer]: INTENSITY steht immer in der Liste, auch ohne physischen Dimmerkanal. Gibt es
 *    keinen, kommt es an den ANFANG; gibt es einen, bleibt er an seiner Stelle (nicht doppelt).
 */
fun controllableAttributes(type: FixtureType, virtualDimmer: Boolean): List<Attribute> {
    // TODO
    val attributes = type.channelsList
        .map { it.attribute }
        .filter { it != Attribute.ATTRIBUTE_UNSPECIFIED && it != Attribute.UNRECOGNIZED }
        .distinct()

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
 *    `valueOf(patchId, attribute)` wenn nicht null, sonst Standardwert des Kanals
 *    (`defaultValue / maxRawValue(kanal)`, Kanal = erster mit diesem Attribut), sonst 0.
 *    Immer auf 0.0..1.0 begrenzt. Virtual-Dimmer ohne Kanal: 0.
 *  - Leere Show -> `show_view` ohne Fixtures (trotzdem gesetztes oneof!).
 */
fun buildShowView(show: Showfile, valueOf: (patchId: Int, attribute: Attribute) -> Float?): MasterToGui {
    // TODO: MasterToGui.newBuilder().setShowView(ShowView.newBuilder()....) mit den Java-Buildern
    //       (FixtureView, AttributeView aus archx.guilink.proto). Die Kotlin-DSL geht auch, aber
    //       bei oneof-Feldern mit gleichnamiger Funktion (showView = showView { }) bleibt es lesbarer mit Buildern.

    val fixtureTypesById = show.fixtureTypesList.associateBy { it.id }
    val showViewBuilder = ShowView.newBuilder()

    for (patch in show.patchList) {
        if(!isOutputPatch(patch)) {
            continue
        }

        val fixtureType = fixtureTypesById[patch.fixtureTypeId]
            ?: continue

        val fixtureBuilder = FixtureView.newBuilder()
            .setPatchId(patch.id)
            .setName(patch.name)
            .setUniverse(patch.universe)
            .setAddress(patch.address)

        for (attribute in controllableAttributes(fixtureType, patch.virtualDimmer)) {
            val attrName = AttributeNames.nameOf(attribute) ?: continue

            val rawValue = valueOf(patch.id, attribute)?: run {
                val firstChannel = fixtureType.channelsList.firstOrNull {it.attribute == attribute }
                if (firstChannel != null) {
                    firstChannel.defaultValue.toFloat() / maxRawValue(firstChannel)
                }
                else{
                    0f
                }
            }

            fixtureBuilder.addAttributes(
                AttributeView.newBuilder()
                .setName(attrName)
                .setValue(rawValue.coerceIn(0f, 1f))
                    .build()
            )
        }

        showViewBuilder.addFixtures(fixtureBuilder.build())
    }
    return MasterToGui.newBuilder()
        .setShowView(showViewBuilder.build())
        .build()
}
