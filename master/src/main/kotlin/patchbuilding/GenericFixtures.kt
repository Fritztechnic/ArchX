// Plain fixture types every show can use without importing a profile first.
package patchbuilding

import dev.archx.schema.Attribute
import dev.archx.schema.Attribute.*
import dev.archx.schema.FixtureType
import dev.archx.schema.copy

object GenericFixtures : PatchBuilderHelper() {
    const val SOURCE = "archx"

    /** IDs far above those a show allocates, so that a type keeps its ID when it moves into the show. */
    private const val FIRST_ID = 1_000_001

    val types: List<FixtureType> = listOf(
        type("Dimmer", "1ch", ATTRIBUTE_INTENSITY),
        type("RGB Par", "3ch", ATTRIBUTE_RED, ATTRIBUTE_GREEN, ATTRIBUTE_BLUE),
        type("RGB Par", "4ch", ATTRIBUTE_INTENSITY, ATTRIBUTE_RED, ATTRIBUTE_GREEN, ATTRIBUTE_BLUE),
        type("RGB Par", "5ch", ATTRIBUTE_INTENSITY, ATTRIBUTE_RED, ATTRIBUTE_GREEN, ATTRIBUTE_BLUE, ATTRIBUTE_STROBE),
        type("RGBW Wash", "4ch", ATTRIBUTE_RED, ATTRIBUTE_GREEN, ATTRIBUTE_BLUE, ATTRIBUTE_WHITE),
        type("RGBW Wash", "5ch", ATTRIBUTE_INTENSITY, ATTRIBUTE_RED, ATTRIBUTE_GREEN, ATTRIBUTE_BLUE, ATTRIBUTE_WHITE),
        type("Spot", "6ch", ATTRIBUTE_PAN, ATTRIBUTE_TILT, ATTRIBUTE_INTENSITY, ATTRIBUTE_COLOR_WHEEL, ATTRIBUTE_GOBO, ATTRIBUTE_ZOOM),
        type(
            "Spot", "10ch, 16 Bit", ATTRIBUTE_PAN, ATTRIBUTE_TILT, ATTRIBUTE_INTENSITY, ATTRIBUTE_COLOR_WHEEL,
            ATTRIBUTE_GOBO, ATTRIBUTE_PRISM, ATTRIBUTE_FOCUS, ATTRIBUTE_ZOOM, fine = true,
        ),
    ).mapIndexed { i, type -> type.copy { id = FIRST_ID + i } }

    /** Channels in the given order. With [fine], pan and tilt take two channels each. */
    private fun type(name: String, mode: String, vararg attributes: Attribute, fine: Boolean = false): FixtureType {
        var next = 1
        val channels = attributes.map { attribute ->
            val moves = attribute == ATTRIBUTE_PAN || attribute == ATTRIBUTE_TILT
            val offset = next++
            val fineOffset = if (fine && moves) next++ else 0
            // Heads rest in the middle, everything else dark.
            val rest = if (!moves) 0 else if (fineOffset > 0) 32768 else 128
            buildChannelDef(offset, attribute, fineOffset = fineOffset, defaultValue = rest)
        }
        return buildFixtureType(
            name, "Generic", mode, "generic/$name/$mode", next - 1, channels, librarySource = SOURCE, libraryRevision = "1",
        )
    }
}
