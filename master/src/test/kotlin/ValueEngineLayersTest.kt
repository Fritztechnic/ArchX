// Tests what lies on top of the plain values: programmer, group masters, flash, highlight, and patch edits.
package dev.archx.master

import archx.master.guilink.GuiTestShows
import archx.master.guilink.GuiTestShows.channel
import dev.archx.schema.Attribute.ATTRIBUTE_BLUE
import dev.archx.schema.Attribute.ATTRIBUTE_CYAN
import dev.archx.schema.Attribute.ATTRIBUTE_INTENSITY
import dev.archx.schema.Attribute.ATTRIBUTE_PAN
import dev.archx.schema.Attribute.ATTRIBUTE_RED
import dev.archx.schema.FixtureType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ValueEngineLayersTest {
    private fun engine(type: FixtureType, vDimmer: Boolean = false) =
        ValueEngine(GuiTestShows.show(GuiTestShows.PatchSpec("A", type, 1, 1, vDimmer)))

    private fun ValueEngine.bytes(count: Int) = frame(1).take(count).map { it.toInt() and 0xFF }

    /** Shared dimmer 1, then two cells with red and blue. */
    private val bar = GuiTestShows.type(
        "Bar", channel(1, ATTRIBUTE_INTENSITY),
        cells = listOf(
            GuiTestShows.cell(1, channel(2, ATTRIBUTE_RED), channel(3, ATTRIBUTE_BLUE)),
            GuiTestShows.cell(2, channel(4, ATTRIBUTE_RED), channel(5, ATTRIBUTE_BLUE)),
        ),
    ).toBuilder().setChannelCount(5).build()

    @Test
    fun anOverrideWinsEvenWhenItIsLower() {
        val e = engine(GuiTestShows.rgbDimmer)
        e.setValue(5, 1, ATTRIBUTE_INTENSITY, 0.9f)
        e.setValue(1, 1, ATTRIBUTE_INTENSITY, 0.2f, override = true)
        e.setValue(6, 1, ATTRIBUTE_INTENSITY, 1f)
        assertEquals(0.2f, e.value(1, ATTRIBUTE_INTENSITY))
        assertEquals(1f, e.value(1, ATTRIBUTE_INTENSITY, without = 1))
        e.clearValue(1, 1, ATTRIBUTE_INTENSITY)
        assertEquals(1f, e.value(1, ATTRIBUTE_INTENSITY))
    }

    @Test
    fun theOnlySourceLeavesNothingBehind() {
        val e = engine(GuiTestShows.rgbDimmer)
        e.setValue(1, 1, ATTRIBUTE_RED, 1f)
        assertNull(e.value(1, ATTRIBUTE_RED, without = 1))
    }

    @Test
    fun aGroupMasterScalesTheDimmerAndNotTheColor() {
        val e = engine(GuiTestShows.rgbDimmer)
        e.setValue(1, 1, ATTRIBUTE_INTENSITY, 1f)
        e.setValue(1, 1, ATTRIBUTE_RED, 1f)
        e.levels = mapOf(FixtureRef(1) to 0.4f)
        assertEquals(listOf(102, 255), e.bytes(2))
        e.grandMaster = 0.5f
        assertEquals(listOf(51, 255), e.bytes(2))
    }

    @Test
    fun aGroupMasterDimsFixturesWithoutDimmerThroughTheirColors() {
        val e = engine(GuiTestShows.rgb)
        e.setValue(1, 1, ATTRIBUTE_RED, 1f)
        e.levels = mapOf(FixtureRef(1) to 0.4f)
        assertEquals(listOf(102, 0, 0), e.bytes(3))
    }

    @Test
    fun aFlashPassesDimmerAndGroupButNotTheGrandMaster() {
        val e = engine(GuiTestShows.rgbDimmer)
        e.levels = mapOf(FixtureRef(1) to 0f)
        e.flashed = setOf(FixtureRef(1))
        assertEquals(255, e.bytes(1)[0])
        e.grandMaster = 0.2f
        assertEquals(51, e.bytes(1)[0])
        e.blackout = true
        assertEquals(0, e.bytes(1)[0])
    }

    @Test
    fun aFlashOpensAVirtualDimmer() {
        val e = engine(GuiTestShows.rgb, vDimmer = true)
        e.setValue(1, 1, ATTRIBUTE_RED, 1f)
        assertEquals(0, e.bytes(1)[0])
        e.flashed = setOf(FixtureRef(1))
        assertEquals(255, e.bytes(1)[0])
    }

    @Test
    fun highlightShowsWhiteAndChangesNoValue() {
        val e = engine(GuiTestShows.rgbDimmer)
        e.setValue(1, 1, ATTRIBUTE_RED, 0.2f)
        val before = e.bytes(4)
        e.highlighted = setOf(FixtureRef(1))
        assertEquals(listOf(255, 255, 255, 255), e.bytes(4))
        assertEquals(0.2f, e.value(1, ATTRIBUTE_RED))
        e.highlighted = emptySet()
        assertEquals(before, e.bytes(4))
    }

    @Test
    fun highlightFollowsTheProfileAndTakesSubtractiveColorsOut() {
        val pan = channel(3, ATTRIBUTE_PAN, default = 100)
        val dimmer = channel(1, ATTRIBUTE_INTENSITY).toBuilder().setHighlightValue(200).build()
        val e = engine(GuiTestShows.type("CMY", dimmer, channel(2, ATTRIBUTE_CYAN, default = 255), pan))
        e.highlighted = setOf(FixtureRef(1))
        assertEquals(listOf(200, 0, 100), e.bytes(3))
    }

    @Test
    fun aHighlightedCellAlsoGetsTheSharedDimmer() {
        val e = engine(bar)
        e.highlighted = setOf(FixtureRef(1, 2))
        assertEquals(listOf(255, 0, 0, 255, 255), e.bytes(5))
    }

    @Test
    fun aMasterOnOneCellLeavesTheOthersAlone() {
        val e = engine(bar)
        e.setValue(1, 1, ATTRIBUTE_INTENSITY, 1f)
        for (cell in 1..2) e.setValue(1, 1, ATTRIBUTE_RED, 1f, cell)
        e.levels = mapOf(FixtureRef(1, 2) to 0.2f)
        assertEquals(listOf(255, 255, 0, 51, 0), e.bytes(5))
    }

    @Test
    fun mastersWorkOnlyOnceOnCellsWithTheirOwnDimmer() {
        val type = GuiTestShows.type(
            "Cells", channel(1, ATTRIBUTE_INTENSITY),
            cells = listOf(GuiTestShows.cell(1, channel(2, ATTRIBUTE_INTENSITY), channel(3, ATTRIBUTE_RED))),
        ).toBuilder().setChannelCount(3).build()
        val e = engine(type)
        e.setValue(1, 1, ATTRIBUTE_INTENSITY, 1f)
        e.setValue(1, 1, ATTRIBUTE_INTENSITY, 1f, 1)
        e.grandMaster = 0.2f
        assertEquals(listOf(51, 255), e.bytes(2))
    }

    @Test
    fun aMovedFixtureKeepsItsValuesAndARemovedOneLosesThem() {
        val show = GuiTestShows.show(
            GuiTestShows.PatchSpec("A", GuiTestShows.rgb, 1, 1), GuiTestShows.PatchSpec("B", GuiTestShows.rgb, 1, 4),
        )
        val e = ValueEngine(show)
        e.setValue(1, 1, ATTRIBUTE_RED, 1f)
        e.setValue(1, 2, ATTRIBUTE_RED, 1f)
        e.replaceShow(show.toBuilder().removePatch(1).setPatch(0, show.getPatch(0).toBuilder().setAddress(10)).build())
        assertEquals(1f, e.value(1, ATTRIBUTE_RED))
        assertNull(e.value(2, ATTRIBUTE_RED))
        assertEquals(listOf(9), e.frame(1).indices.filter { e.frame(1)[it] != 0.toByte() })
    }

    @Test
    fun anInvalidShowChangesNothing() {
        val e = engine(GuiTestShows.rgb)
        val before = e.show
        val broken = before.toBuilder().setPatch(0, before.getPatch(0).toBuilder().setAddress(511)).build()
        assertFailsWith<IllegalArgumentException> { e.replaceShow(broken) }
        assertEquals(before, e.show)
    }
}
