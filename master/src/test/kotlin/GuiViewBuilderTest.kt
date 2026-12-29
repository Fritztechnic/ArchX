package archx.master.guilink

import archx.guilink.proto.FixtureView
import dev.archx.schema.Attribute
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import archx.master.guilink.GuiTestShows as S

private fun near(expected: Float, actual: Float) = assertTrue(abs(expected - actual) < 1e-6f, "erwartet $expected, war $actual")

private fun FixtureView.value(name: String): Float = attributesList.first { it.name == name }.value

class GuiViewBuilderTest {
    private val noValues: (Int, Int, Attribute) -> Float? = { _, _, _ -> null }

    private fun fixtures(show: dev.archx.schema.Showfile, values: (Int, Int, Attribute) -> Float? = noValues) =
        buildShowView(show, values).showView.fixturesList

    // ------------------------------------------------------------ controllableAttributes

    @Test
    fun attributesFollowTheChannelOrderWithoutDuplicates() {
        val t = S.type(
            "Dup",
            S.channel(1, Attribute.ATTRIBUTE_RED), S.channel(2, Attribute.ATTRIBUTE_GREEN),
            S.channel(3, Attribute.ATTRIBUTE_RED),       // Duplikat
        )
        assertEquals(listOf(Attribute.ATTRIBUTE_RED, Attribute.ATTRIBUTE_GREEN), controllableAttributes(t, false))
    }

    @Test
    fun sixteenBitChannelIsOneAttribute() {
        assertEquals(
            listOf(Attribute.ATTRIBUTE_PAN, Attribute.ATTRIBUTE_TILT, Attribute.ATTRIBUTE_INTENSITY),
            controllableAttributes(S.panTilt, false),
        )
    }

    @Test
    fun unspecifiedChannelsAreSkipped() {
        val t = S.type("U", S.channel(1, Attribute.ATTRIBUTE_UNSPECIFIED), S.channel(2, Attribute.ATTRIBUTE_RED))
        assertEquals(listOf(Attribute.ATTRIBUTE_RED), controllableAttributes(t, false))
    }

    @Test
    fun virtualDimmerAddsIntensityAtTheStartIfThereIsNoDimmerChannel() {
        assertEquals(
            listOf(Attribute.ATTRIBUTE_INTENSITY, Attribute.ATTRIBUTE_RED, Attribute.ATTRIBUTE_GREEN, Attribute.ATTRIBUTE_BLUE),
            controllableAttributes(S.rgb, true),
        )
    }

    @Test
    fun virtualDimmerDoesNotDuplicateAnExistingDimmerChannel() {
        assertEquals(
            listOf(Attribute.ATTRIBUTE_INTENSITY, Attribute.ATTRIBUTE_RED, Attribute.ATTRIBUTE_GREEN, Attribute.ATTRIBUTE_BLUE),
            controllableAttributes(S.rgbDimmer, true),
        )
        val dimmerLast = S.type("DL", S.channel(1, Attribute.ATTRIBUTE_RED), S.channel(2, Attribute.ATTRIBUTE_INTENSITY))
        assertEquals(
            listOf(Attribute.ATTRIBUTE_RED, Attribute.ATTRIBUTE_INTENSITY),   // bleibt an seiner Stelle
            controllableAttributes(dimmerLast, true),
        )
    }

    @Test
    fun cellChannelsAreNotOffered() {
        val t = S.type("Cells", S.channel(1, Attribute.ATTRIBUTE_INTENSITY), cells = listOf(S.cell(1, S.channel(2, Attribute.ATTRIBUTE_RED))))
        assertEquals(listOf(Attribute.ATTRIBUTE_INTENSITY), controllableAttributes(t, false))
    }

    // ------------------------------------------------------------ buildShowView

    @Test
    fun emptyShowStillSetsTheOneofWithNoFixtures() {
        val view = buildShowView(S.show(), noValues)
        assertTrue(view.hasShowView())
        assertEquals(0, view.showView.fixturesCount)
        assertEquals(2, view.toByteArray().size)    // 0a 00: sonst kennt die GUI das Ereignis nicht
    }

    @Test
    fun fixturesKeepShowOrderAndShowNumbers() {
        val show = S.show(S.PatchSpec("A", S.rgb, 1, 1), S.PatchSpec("B", S.rgbDimmer, 2, 10))
        val f = fixtures(show)
        assertEquals(listOf("A", "B"), f.map { it.name })
        assertEquals(show.patchList.map { it.id }, f.map { it.patchId })
        assertEquals(listOf(1, 2), f.map { it.universe })      // Show-Nummern, einsbasiert
        assertEquals(listOf(1, 10), f.map { it.address })
        assertEquals(listOf("Red", "Green", "Blue"), f[0].attributesList.map { it.name })
        assertEquals(listOf("Dimmer", "Red", "Green", "Blue"), f[1].attributesList.map { it.name })
    }

    @Test
    fun patchesWithoutOutputOrWithoutTypeAreLeftOut() {
        var show = S.show(S.PatchSpec("Ok", S.rgb, 1, 1))
        show = S.withRawPatch(show, id = 50, typeId = 1, universe = 0, address = 0)       // nicht gepatcht
        show = S.withRawPatch(show, id = 51, typeId = 1, universe = 1, address = 513)     // Adresse ungültig
        show = S.withRawPatch(show, id = 52, typeId = 99, universe = 1, address = 20)     // Typ fehlt
        assertEquals(listOf("Ok"), fixtures(show).map { it.name })
    }

    @Test
    fun valuesComeFromTheCallbackFirst() {
        val show = S.show(S.PatchSpec("A", S.rgb, 1, 1))
        val id = show.patchList[0].id
        val f = fixtures(show) { patch, _, attr -> if (patch == id && attr == Attribute.ATTRIBUTE_GREEN) 0.75f else null }[0]
        near(0.75f, f.value("Green"))
        near(0f, f.value("Red"))
    }

    @Test
    fun defaultsComeFromTheChannelWithItsResolution() {
        val show = S.show(S.PatchSpec("Kopf", S.panTilt, 1, 1))
        val f = fixtures(show)[0]
        near(32768f / 65535f, f.value("Pan"))      // 16 Bit
        near(0f, f.value("Dimmer"))                // kein Standardwert = 0
        val eight = S.type("E", S.channel(1, Attribute.ATTRIBUTE_ZOOM, default = 128))
        near(128f / 255f, fixtures(S.show(S.PatchSpec("Z", eight, 1, 1)))[0].value("Zoom"))   // 8 Bit
    }

    @Test
    fun valuesAreAlwaysClampedToZeroOne() {
        val over = S.type("O", S.channel(1, Attribute.ATTRIBUTE_ZOOM, default = 300))   // über 255
        val show = S.show(S.PatchSpec("Z", over, 1, 1), S.PatchSpec("R", S.rgb, 1, 20))
        val f = fixtures(show) { patch, _, attr -> if (patch == 2 && attr == Attribute.ATTRIBUTE_RED) 2.5f else if (patch == 2 && attr == Attribute.ATTRIBUTE_BLUE) -1f else null }
        near(1f, f[0].value("Zoom"))
        near(1f, f[1].value("Red"))
        near(0f, f[1].value("Blue"))
    }

    @Test
    fun virtualDimmerWithoutChannelStartsAtZero() {
        val show = S.show(S.PatchSpec("V", S.rgb, 1, 1, vDimmer = true))
        near(0f, fixtures(show)[0].value("Dimmer"))
    }

    @Test
    fun cellsAreListedWithTheirOwnValues() {
        val bar = S.type(
            "Bar", S.channel(1, Attribute.ATTRIBUTE_INTENSITY),
            cells = listOf(S.cell(1, S.channel(2, Attribute.ATTRIBUTE_RED)), S.cell(2, S.channel(3, Attribute.ATTRIBUTE_RED, default = 51))),
        ).toBuilder().setChannelCount(3).build()
        val view = buildShowView(S.show(S.PatchSpec("Bar", bar, 1, 1))) { _, cell, _ -> if (cell == 1) 1f else null }
        val fixture = view.showView.fixturesList.single()
        assertEquals(listOf("Dimmer"), fixture.attributesList.map { it.name })
        assertEquals(listOf(1, 2), fixture.cellsList.map { it.index })
        assertEquals(listOf(1f, 0.2f), fixture.cellsList.map { it.attributesList.single().value })
    }
}
