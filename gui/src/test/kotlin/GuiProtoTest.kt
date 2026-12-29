package archx.gui

import archx.gui.guilink.CueData
import archx.gui.guilink.CueListData
import archx.gui.guilink.EffectData
import archx.gui.guilink.FixtureTypeView
import archx.gui.guilink.GuiCommand
import archx.gui.guilink.GuiProto
import archx.gui.guilink.MasterEvent
import archx.gui.guilink.NetworkCard
import archx.gui.guilink.OutputProtocol
import archx.gui.guilink.OutputSettings
import archx.gui.guilink.PatchData
import archx.gui.guilink.PatchView
import archx.gui.guilink.PlayAction
import archx.gui.guilink.ShowViewAssembler
import archx.gui.guilink.Target
import archx.gui.guilink.ValueData
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.Session
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Referenzwerte stammen aus tools/gen_gui_link_vectors.py (von Hand erzeugt, unabhängig von protobuf). */
class GuiProtoTest {
    @Test
    fun serializeMatchesGoldenCommands() {
        assertTrue(TestVectors.commands.isNotEmpty(), "keine Referenzwerte gefunden")
        for (v in TestVectors.commands) {
            val wire = GuiProto.serialize(GuiCommand.SetValue(v.patch, v.attr, v.value))
            assertContentEquals(v.wire, wire, "Vektor ${v.name}")
        }
    }

    @Test
    fun parseMatchesGoldenValueChanges() {
        assertTrue(TestVectors.changes.isNotEmpty())
        for (v in TestVectors.changes) {
            assertEquals(MasterEvent.ValueChanged(v.patch, v.attr, v.value), GuiProto.parse(v.wire), "Vektor ${v.name}")
        }
    }

    @Test
    fun parseMatchesGoldenShowViews() {
        assertTrue(TestVectors.views.isNotEmpty())
        for (v in TestVectors.views) {
            assertEquals(MasterEvent.ShowView(v.fixtures), GuiProto.parse(v.wire), "Vektor ${v.name}")
        }
    }

    @Test
    fun emptyShowViewIsAnEventNotNull() {
        // 0a 00: oneof gesetzt, aber ohne Fixtures. Etwas anderes als "gar nichts gesetzt".
        assertEquals(MasterEvent.ShowView(emptyList()), GuiProto.parse(byteArrayOf(0x0A, 0x00)))
    }

    @Test
    fun emptyPayloadHasNoEvent() {
        assertNull(GuiProto.parse(ByteArray(0)))
    }

    @Test
    fun truncatedPayloadReturnsNull() {
        val wire = TestVectors.views.first { it.name == "view_one_rgb" }.wire
        assertNull(GuiProto.parse(wire.copyOfRange(0, wire.size - 3)))
    }

    @Test
    fun garbageReturnsNullInsteadOfThrowing() {
        assertNull(GuiProto.parse(byteArrayOf(-1, -1, -1)))
        assertNull(GuiProto.parse(byteArrayOf(0x0A)))   // Tag ohne Länge
    }

    @Test
    fun unknownTopLevelFieldsAreIgnored() {
        val base = TestVectors.changes.first { it.name == "changed_basic" }
        val withExtra = base.wire + byteArrayOf(0x78, 0x01)   // Feld 15, Varint 1
        assertNotNull(GuiProto.parse(withExtra))
        assertEquals(MasterEvent.ValueChanged(base.patch, base.attr, base.value), GuiProto.parse(withExtra))
    }

    // ------------------------------------------------------------------ alles Weitere, gegen den generierten Code

    private val value = ValueData(Target(3, 2), "Red", 0.25f, EffectData(5, 0.5f, 4f, -0.25f), "COLOR.8")
    private val list = CueListData(7, "Akt", 2, 3, true, listOf(CueData(9, 1500, "Auf", 2000, 100, 0, listOf(value)), CueData(10, 2000, "Zu", 0, 0, null, emptyList())))
    private val patch = PatchView(
        listOf(PatchData(1, 11, "Spot", 5, 2, 100, true, false, true)), listOf(FixtureTypeView(5, "Generic", "Spot", "8ch", 8, listOf("Pan", "Tilt"))), 4,
    )

    @Test
    fun cueListsSurviveTheWayThereAndBack() {
        val sent = GuiToMaster.parseFrom(GuiProto.serialize(GuiCommand.PutCueList(list))).putCueList
        val back = MasterToGui.newBuilder().setSession(Session.newBuilder().addCueLists(sent)).build()
        assertEquals(listOf(list), (GuiProto.parse(back.toByteArray()) as MasterEvent.Session).cueLists)
    }

    @Test
    fun patchSurvivesTheWayThereAndBack() {
        val sent = GuiToMaster.parseFrom(GuiProto.serialize(GuiCommand.SetPatch(patch.patch))).setPatch
        val answer = MasterToGui.newBuilder().apply {
            patchResultBuilder.setError("voll").patchBuilder.addAllPatch(sent.patchList).setNextId(4).addTypesBuilder()
                .setId(5).setManufacturer("Generic").setName("Spot").setMode("8ch").setChannelCount(8).addAllAttributes(listOf("Pan", "Tilt"))
        }.build()
        assertEquals(MasterEvent.PatchResult("voll", patch), GuiProto.parse(answer.toByteArray()))
    }

    @Test
    fun theOutputTravelsBothWays() {
        val settings = OutputSettings(OutputProtocol.SACN, "", "10.0.0.5", 120)
        val sent = GuiToMaster.parseFrom(GuiProto.serialize(GuiCommand.SetOutput(settings))).setOutput
        val answer = MasterToGui.newBuilder().apply {
            outputStateBuilder.setConnected(true).setSettings(sent).setError("voll").setFailing(true).addCardsBuilder().setName("eth0").setAddress("10.0.0.5").broadcast = "10.0.0.255"
        }.build()
        assertEquals(MasterEvent.OutputState(true, settings, "voll", true, listOf(NetworkCard("eth0", "10.0.0.5", "10.0.0.255"))), GuiProto.parse(answer.toByteArray()))
        val unknown = MasterToGui.newBuilder().apply { outputStateBuilder.settingsBuilder.protocolValue = 7 }.build()
        assertEquals(MasterEvent.OutputState(false, null, "", false, emptyList()), GuiProto.parse(unknown.toByteArray()))
    }

    @Test
    fun everyCommandSetsItsMessage() {
        val v = value
        val expected = mapOf(
            GuiCommand.SetValue(3, "Red", 0.25f, 2, true, v.effect, v.source) to GuiToMaster.MsgCase.SET_VALUE,
            GuiCommand.ReleaseValue(3, "Red") to GuiToMaster.MsgCase.RELEASE_VALUE,
            GuiCommand.SetMaster(0f, false) to GuiToMaster.MsgCase.SET_MASTER,
            GuiCommand.SetGroupMasters(emptyList()) to GuiToMaster.MsgCase.SET_GROUP_MASTERS,
            GuiCommand.Highlight(emptyList()) to GuiToMaster.MsgCase.HIGHLIGHT,
            GuiCommand.SetTempo(120) to GuiToMaster.MsgCase.SET_TEMPO,
            GuiCommand.SetListLevel(1, 0f) to GuiToMaster.MsgCase.SET_LIST_LEVEL,
            GuiCommand.DeleteCueList(1) to GuiToMaster.MsgCase.DELETE_CUE_LIST,
            GuiCommand.SetConsoleData("") to GuiToMaster.MsgCase.SET_CONSOLE_DATA,
            GuiCommand.SetPatch(emptyList()) to GuiToMaster.MsgCase.SET_PATCH,
            GuiCommand.SetOutput(OutputSettings(OutputProtocol.SACN, "")) to GuiToMaster.MsgCase.SET_OUTPUT,
            GuiCommand.SaveShow to GuiToMaster.MsgCase.SAVE_SHOW,
        )
        for ((command, case) in expected) assertEquals(case, GuiToMaster.parseFrom(GuiProto.serialize(command)).msgCase, "$command")
        for (a in PlayAction.entries) assertEquals(a.name, GuiToMaster.parseFrom(GuiProto.serialize(GuiCommand.Play(1, a, 1500, 9))).playback.action.name)
        val master = GuiToMaster.parseFrom(GuiProto.serialize(GuiCommand.SetMaster(0f, false))).setMaster
        assertTrue(master.hasGrandMaster() && master.hasBlackout(), "Null und Aus müssen ankommen")
    }

    @Test
    fun longMessagesTravelInPiecesBothWays() {
        val long = GuiProto.serialize(GuiCommand.SetConsoleData("Grün".repeat(50_000)))
        val parts = GuiProto.split(long)
        assertTrue(parts.size > 1 && parts.all { it.size <= 65536 })
        val pieces = parts.map { GuiToMaster.parseFrom(it).fragment }
        assertEquals(listOf(true), pieces.map { it.last }.filter { it })
        assertContentEquals(long, pieces.flatMap { it.data.toByteArray().toList() }.toByteArray())

        val reader = ShowViewAssembler()
        val message = MasterToGui.newBuilder().apply { showSavedBuilder.error = "x".repeat(500) }.build().toByteString()
        fun piece(from: Int, to: Int) = MasterToGui.newBuilder().apply { fragmentBuilder.setData(message.substring(from, to)).last = to == message.size() }.build().toByteArray()
        assertNull(reader.parse(piece(0, 200)))
        assertEquals(MasterEvent.ShowSaved("x".repeat(500)), reader.parse(piece(200, message.size())))
    }
}
