package archx.master.guilink

import archx.guilink.proto.GuiToMaster
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Vertragstest gegen die unabhängig erzeugten Referenzwerte (tools/gen_gui_link_vectors.py):
 * Der vom Master erzeugte generierte Code muss byteweise dasselbe schreiben und lesen wie die GUI.
 */
class GuiLinkWireTest {
    @Test
    fun masterToGuiMessagesSerializeToTheGoldenBytes() {
        assertTrue(GuiLinkVectors.events.isNotEmpty(), "keine Referenzwerte gefunden")
        for (v in GuiLinkVectors.events) {
            assertContentEquals(v.wire, v.message.toByteArray(), "Vektor ${v.name}")
        }
    }

    @Test
    fun goldenCommandsParseToTheExpectedValues() {
        assertTrue(GuiLinkVectors.commands.isNotEmpty(), "keine Referenzwerte gefunden")
        for (v in GuiLinkVectors.commands) {
            val msg = GuiToMaster.parseFrom(v.wire)
            assertEquals(GuiToMaster.MsgCase.SET_VALUE, msg.msgCase, "Vektor ${v.name}")
            assertEquals(v.patch, msg.setValue.patchId, "Vektor ${v.name}")
            assertEquals(v.attr, msg.setValue.attribute, "Vektor ${v.name}")
            assertEquals(v.value, msg.setValue.value, "Vektor ${v.name}")
        }
    }

    @Test
    fun masterToGuiMessagesParseBackToThemselves() {
        for (v in GuiLinkVectors.events) {
            assertEquals(v.message, archx.guilink.proto.MasterToGui.parseFrom(v.wire), "Vektor ${v.name}")
        }
    }
}
