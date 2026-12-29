package archx.gui.guilink

import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowView
import archx.guilink.proto.ShowViewPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private typealias WireFixture = archx.guilink.proto.FixtureView

class ShowViewAssemblerTest {
    private fun wire(id: Int): WireFixture = WireFixture.newBuilder().setPatchId(id).build()

    private fun view(vararg ids: Int): ByteArray =
        MasterToGui.newBuilder().setShowView(ShowView.newBuilder().addAllFixtures(ids.map(::wire))).build().toByteArray()

    private fun part(vararg ids: Int): ByteArray =
        MasterToGui.newBuilder().setShowViewPart(ShowViewPart.newBuilder().addAllFixtures(ids.map(::wire))).build().toByteArray()

    private fun idsOf(event: MasterEvent?) = (event as MasterEvent.ShowView).fixtures.map { it.patchId }

    @Test
    fun partsAreAppendedToTheViewBeforeThem() {
        val a = ShowViewAssembler()
        assertEquals(listOf(1, 2), idsOf(a.parse(view(1, 2))))
        assertEquals(listOf(1, 2, 3), idsOf(a.parse(part(3))))
        assertEquals(listOf(1, 2, 3, 4), idsOf(a.parse(part(4))))
    }

    @Test
    fun aNewViewStartsOver() {
        val a = ShowViewAssembler()
        a.parse(view(1))
        a.parse(part(2))
        assertEquals(listOf(7), idsOf(a.parse(view(7))))
        assertEquals(listOf(7, 8), idsOf(a.parse(part(8))))
    }

    @Test
    fun garbageIsStillSkipped() = assertNull(ShowViewAssembler().parse(byteArrayOf(-1, -1, -1)))
}
