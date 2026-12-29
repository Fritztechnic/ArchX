package archx.master.guilink

import archx.guilink.proto.FixtureLibrary
import archx.guilink.proto.FixtureTypeView
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.PatchData
import archx.guilink.proto.PatchView
import dev.archx.schema.FixtureType
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile
import patchbuilding.GenericFixtures
import patchbuilding.validateShow

// Zeigt der GUI den Patch und übernimmt ihre Änderungen daran.

fun patchView(show: Showfile): PatchView = PatchView.newBuilder()
    .addAllPatch(show.patchList.map(::linkPatch))
    .addAllTypes(offeredTypes(show).map(::linkType))
    .setNextId(nextPatchId(show))
    .build()

fun libraryMessage(types: List<FixtureType>): MasterToGui =
    MasterToGui.newBuilder().setFixtureLibrary(FixtureLibrary.newBuilder().addAllTypes(types.map(::linkType))).build()

/** Die Typen der Show und dahinter die eingebauten, die sie noch nicht enthält. */
private fun offeredTypes(show: Showfile): List<FixtureType> {
    val known = show.fixtureTypesList.mapTo(HashSet()) { it.id }
    return show.fixtureTypesList + GenericFixtures.types.filter { it.id !in known }
}

private fun nextPatchId(show: Showfile): Int = maxOf(show.nextPatchId, (show.patchList.maxOfOrNull { it.id } ?: 0) + 1, 1)

private fun linkPatch(p: PatchEntry): PatchData = PatchData.newBuilder()
    .setId(p.id).setNumber(p.fixtureNumber).setName(p.name).setTypeId(p.fixtureTypeId)
    .setUniverse(p.universe).setAddress(p.address)
    .setVirtualDimmer(p.virtualDimmer).setInvertPan(p.invertPan).setInvertTilt(p.invertTilt)
    .build()

private fun linkType(t: FixtureType): FixtureTypeView = FixtureTypeView.newBuilder()
    .setId(t.id).setManufacturer(t.manufacturer).setName(t.name).setMode(t.modeName).setChannelCount(t.channelCount)
    .addAllAttributes(controllableAttributes(t, virtualDimmer = false).mapNotNull(AttributeNames::nameOf))
    .build()

/**
 * [show] mit dem Patch [entries]. Eingebaute Typen und die aus der [library] wandern in die Show, sobald ein Fixture sie benutzt; unbenutzte bleiben
 * darin, damit Rückgängig weiter funktioniert. Einstellungen einzelner Zellen, die die GUI nicht kennt, bleiben erhalten.
 * @throws IllegalArgumentException wenn der Patch so nicht geht.
 */
fun withPatch(show: Showfile, entries: List<PatchData>, library: List<FixtureType> = emptyList()): Showfile {
    val types = (library + offeredTypes(show)).associateBy { it.id }   // was die Show schon hat, geht vor
    val known = show.fixtureTypesList.mapTo(HashSet()) { it.id }
    val old = show.patchList.associateBy { it.id }
    require(entries.all { it.id >= 1 }) { "Patch-Ids beginnen bei 1" }

    val changed = show.toBuilder().clearPatch()
    for (e in entries) {
        val type = requireNotNull(types[e.typeId]) { "Den Gerätetyp von ${e.name} gibt es nicht" }
        if (known.add(type.id)) changed.addFixtureTypes(type)
        changed.addPatch(
            (old[e.id]?.toBuilder() ?: PatchEntry.newBuilder())
                .setId(e.id).setFixtureNumber(e.number).setName(e.name).setFixtureTypeId(e.typeId)
                .setUniverse(e.universe).setAddress(e.address)
                .setVirtualDimmer(e.virtualDimmer).setInvertPan(e.invertPan).setInvertTilt(e.invertTilt),
        )
    }
    // Einmal vergeben, nie wieder: Cues verweisen auf diese Ids.
    changed.nextPatchId = maxOf(nextPatchId(show), (entries.maxOfOrNull { it.id } ?: 0) + 1)
    return changed.build().also(::validateShow)
}
