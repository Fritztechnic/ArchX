package archx.master.guilink

import dev.archx.schema.Attribute
import dev.archx.schema.ChannelDef
import dev.archx.schema.FixtureType
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile
import dev.archx.schema.SubFixtureDef
import dev.archx.schema.channelDef
import dev.archx.schema.fixtureType
import dev.archx.schema.subFixtureDef
import patchbuilding.ShowBuilder

/** Hilfe: kleine Test-Shows für die GUI-Tests (über ShowBuilder, wie im Produktcode). */
internal object GuiTestShows {
    fun channel(offset: Int, attribute: Attribute, fine: Int = 0, default: Int = 0): ChannelDef = channelDef {
        this.offset = offset
        this.attribute = attribute
        this.fineOffset = fine
        this.defaultValue = default
    }

    fun type(
        typeName: String,
        vararg channels: ChannelDef,
        cells: List<SubFixtureDef> = emptyList(),
    ): FixtureType = fixtureType {
        name = typeName
        channelCount = maxOf(channels.maxOfOrNull { maxOf(it.offset, it.fineOffset) } ?: 0, 1)
        this.channels += channels.toList()
        this.subFixtures += cells
    }

    fun cell(index: Int, vararg channels: ChannelDef): SubFixtureDef = subFixtureDef {
        this.index = index
        this.channels += channels.toList()
    }

    /** RGB: Rot 1, Grün 2, Blau 3. */
    val rgb: FixtureType = type(
        "RGB",
        channel(1, Attribute.ATTRIBUTE_RED), channel(2, Attribute.ATTRIBUTE_GREEN), channel(3, Attribute.ATTRIBUTE_BLUE),
    )

    /** Dimmer 1, Rot 2, Grün 3, Blau 4. */
    val rgbDimmer: FixtureType = type(
        "RGBD",
        channel(1, Attribute.ATTRIBUTE_INTENSITY),
        channel(2, Attribute.ATTRIBUTE_RED), channel(3, Attribute.ATTRIBUTE_GREEN), channel(4, Attribute.ATTRIBUTE_BLUE),
    )

    /** Pan 1+2 (16 Bit, Standard Mitte), Tilt 3+4 (16 Bit, Standard Mitte), Dimmer 5. */
    val panTilt: FixtureType = type(
        "PanTilt",
        channel(1, Attribute.ATTRIBUTE_PAN, fine = 2, default = 32768),
        channel(3, Attribute.ATTRIBUTE_TILT, fine = 4, default = 32768),
        channel(5, Attribute.ATTRIBUTE_INTENSITY),
    )

    class PatchSpec(
        val name: String,
        val type: FixtureType,
        val universe: Int,
        val address: Int,
        val vDimmer: Boolean = false,
    )

    /** Patches bekommen die IDs 1, 2, 3, ... in der angegebenen Reihenfolge. */
    fun show(vararg patches: PatchSpec): Showfile {
        val builder = ShowBuilder("Test")
        patches.forEachIndexed { i, p ->
            builder.patchFixture(p.name, i + 1, p.type, p.universe, p.address, vDimmer = p.vDimmer)
        }
        return builder.getShow()
    }

    /** Hängt einen zusätzlichen Patch an, ohne die Prüfungen des ShowBuilder (z. B. unpatched: Universum 0). */
    fun withRawPatch(show: Showfile, id: Int, typeId: Int, universe: Int, address: Int): Showfile =
        show.toBuilder().addPatch(
            PatchEntry.newBuilder().setId(id).setName("Raw$id").setFixtureTypeId(typeId)
                .setUniverse(universe).setAddress(address),
        ).build()
}
