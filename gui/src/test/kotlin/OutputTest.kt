@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package archx.gui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import archx.gui.guilink.GuiCommand
import archx.gui.guilink.MasterEvent
import archx.gui.guilink.NetworkCard
import archx.gui.guilink.OutputProtocol
import archx.gui.guilink.OutputSettings
import archx.gui.panel.MasterDesk
import archx.gui.ui.DemoShow
import archx.gui.ui.OutputDraft
import archx.gui.ui.Receiver
import archx.gui.ui.Workspace
import archx.gui.ui.WorkspaceStore
import archx.gui.ui.isIpv4
import archx.gui.ui.modules.Modules
import archx.gui.ui.outputTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Wohin das DMX geht: Auswahl, Abgleich mit dem Master und die Seite im Menü. */
class OutputTest : UiTest() {
    private val lan = NetworkCard("enp3s0", "192.168.1.20", "192.168.1.255")
    private val wifi = NetworkCard("wlan0", "10.0.0.7", "10.0.0.255")
    private val here = OutputSettings(OutputProtocol.ART_NET, "127.0.0.1")
    private fun state(settings: OutputSettings? = here, error: String = "", failing: Boolean = false, connected: Boolean = true) =
        MasterEvent.OutputState(connected, settings, error, failing, listOf(lan, wifi))

    // ------------------------------------------------------------ Auswahl

    @Test fun whatAppliesIsRecognizedAndSentBackUnchanged() {
        val cards = listOf(lan, wifi)
        for ((settings, receiver) in listOf(
            here to Receiver.ThisComputer,
            OutputSettings(OutputProtocol.ART_NET, "10.0.0.255") to Receiver.Net("10.0.0.255"),
            OutputSettings(OutputProtocol.ART_NET, "2.0.0.9") to Receiver.Device,
            OutputSettings(OutputProtocol.SACN, "", "", 5) to Receiver.Multicast(""),
            OutputSettings(OutputProtocol.SACN, "", "172.16.0.1") to Receiver.Multicast("172.16.0.1"),
            OutputSettings(OutputProtocol.SACN, "10.0.0.255") to Receiver.Device,
        )) {
            val draft = OutputDraft(settings, cards)
            assertEquals(receiver, draft.receiver)
            assertEquals(settings, draft.settings())
        }
    }

    @Test fun theProtocolChangesButNotWhoReceives() {
        val cards = listOf(lan, wifi)
        val net = OutputDraft(OutputSettings(OutputProtocol.ART_NET, "10.0.0.255"), cards)
        assertEquals(OutputSettings(OutputProtocol.SACN, "", "10.0.0.7"), net.with(OutputProtocol.SACN, cards).settings())
        assertEquals(net, net.with(OutputProtocol.SACN, cards).with(OutputProtocol.ART_NET, cards))
        assertEquals(OutputProtocol.SACN to "127.0.0.1", OutputDraft(here, cards).with(OutputProtocol.SACN, cards).settings()!!.let { it.protocol to it.target })
        val all = OutputDraft(OutputSettings(OutputProtocol.SACN, ""), emptyList())
        assertEquals(here, all.with(OutputProtocol.ART_NET, emptyList()).settings(), "ohne Netzwerkkarte bleibt nur dieser Rechner")
    }

    @Test fun onlyUsableInputIsSent() {
        for (ip in listOf("0.0.0.0", "192.168.1.50", "255.255.255.255")) assertTrue(isIpv4(ip), ip)
        for (ip in listOf("", "1.2.3", "1.2.3.", "1.2.3.4.", "1.2.3.4.5", "256.1.1.1", "01.2.3.4", "a.b.c.d", "1.2.3.4 ", "1..2.3")) assertFalse(isIpv4(ip), ip)
        val draft = OutputDraft(OutputSettings(OutputProtocol.SACN, "2.0.0.9"), emptyList())
        assertNull(draft.copy(device = "2.0.0").settings())
        assertEquals("2.0.0.8", draft.copy(device = " 2.0.0.8 ").settings()?.target)
        for (p in listOf("", "201", "-1", "x")) assertNull(draft.copy(priority = p).settings(), p)
        assertEquals(100, draft.copy(protocol = OutputProtocol.ART_NET, priority = "").settings()?.priority, "bei Art-Net ist das Feld nicht zu sehen")
    }

    // ------------------------------------------------------------ Abgleich mit dem Master

    private class Rig { val sent = ArrayList<GuiCommand>(); var up = true; val r = DeskRig { sent += it; up } }
    private fun Rig.event(e: MasterEvent) { r.desk.onEvent(e); r.desk.tick(0) }

    @Test fun aChangeWaitsForItsAnswer() {
        val g = Rig(); g.event(state())
        val to = OutputSettings(OutputProtocol.ART_NET, "10.0.0.255")
        assertNull(g.r.desk.changeOutput(to))
        assertEquals(listOf<GuiCommand>(GuiCommand.SetOutput(to)), g.sent)
        g.event(state())
        assertEquals(to, g.r.desk.wantedOutput, "das war noch nicht die Antwort")
        g.event(state(to))
        assertNull(g.r.desk.wantedOutput); assertEquals(listOf("DMX-Ausgabe umgestellt"), g.r.said)

        g.r.desk.changeOutput(here); g.event(state(to, error = "geht nicht"))
        assertNull(g.r.desk.wantedOutput); assertEquals(1, g.r.said.size, "der Grund steht auf der Seite")
        g.r.desk.changeOutput(here); g.r.desk.onDisconnected(); g.r.desk.tick(0)
        assertNull(g.r.desk.wantedOutput); assertNull(g.r.desk.output)
        g.up = false
        assertTrue(g.r.desk.changeOutput(here) != null)
        assertNull(g.r.desk.wantedOutput)
    }

    @Test fun troubleDuringTheShowIsAnnouncedOnce() {
        val g = Rig()
        g.event(state(failing = true)); assertEquals(0, g.r.said.size, "beim Verbinden steht es im Menü")
        g.event(state()); g.event(state(failing = true)); g.event(state(failing = true))
        assertEquals(listOf("Das Netzwerk nimmt kein DMX mehr an"), g.r.said)
        g.event(state(null, connected = false)); g.event(state(null, connected = false))
        assertEquals("Die DMX-Ausgabe läuft nicht mehr", g.r.said.last()); assertEquals(2, g.r.said.size)
    }

    // ------------------------------------------------------------ Seite im Menü

    private val sent = ArrayList<GuiCommand>()
    private val desk = MasterDesk { sent += it; true }

    private fun page(first: MasterEvent.OutputState, width: Int = 1440, height: Int = 900, test: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width, height, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            val d = remember { DemoShow.create { version++ }.also { demo = it } }
            Workspace(d.model, version, remember { WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures") }, d.patch, masterFile = null, desk = desk, drive = frames)
        }
        try { scene.frame(35); scene.now(first); scene.click("Menü"); scene.click("DMX-Ausgabe"); scene.frame(10); scene.test() } finally { scene.close() }
    }
    private fun ImageComposeScene.now(s: MasterEvent.OutputState) { desk.onEvent(s); wait(200); frame(10) }
    private fun ImageComposeScene.chosen(text: String) = nodes().any { it.config.getOrNull(SemanticsProperties.Selected) == true && (label(it) == text || it.children.any { c -> label(c) == text }) }
    private fun asked() = sent.filterIsInstance<GuiCommand.SetOutput>().map { it.settings }

    @Test fun aWholeNetworkIsChosenAndOnlyThenApplied() = page(state()) {
        shot("output-here")
        assertTrue(has("Art-Net nur an diesen Rechner") && chosen("Nur dieser Rechner"))
        click("Übernehmen"); assertEquals(0, asked().size, "es hat sich nichts geändert")
        click("Alle Geräte an wlan0"); frame(5)
        assertEquals(0, asked().size, "ein Klick stellt noch nichts um")
        click("Verwerfen"); frame(5); assertTrue(chosen("Nur dieser Rechner"))
        click("Alle Geräte an enp3s0"); click("Übernehmen"); frame(5)
        val to = OutputSettings(OutputProtocol.ART_NET, "192.168.1.255")
        assertEquals(listOf(to), asked()); assertTrue(has("Wird umgestellt …"))
        now(state(to)); shot("output-net")
        assertTrue(has("Art-Net an 192.168.1.255") && has("Übernehmen") && chosen("Alle Geräte an enp3s0"))
    }

    @Test fun oneDeviceNeedsAnAddress() = page(state()) {
        click("Ein Gerät"); frame(5)
        type("192.168.1"); key(Key.Enter); assertEquals(0, asked().size)
        shot("output-device")
        now(state().copy(cards = listOf(lan)))
        type(".50"); key(Key.Enter); frame(5)
        assertEquals(listOf("192.168.1.50"), asked().map { it.target }, "eine Netzwerkkarte, die geht, wirft nichts Getipptes weg")
    }

    @Test fun sacnHasPriorityAndErrorsStayOnThePage() = page(state(OutputSettings(OutputProtocol.SACN, "", "172.16.0.1", 120))) {
        assertTrue(chosen("Alle Empfänger an 172.16.0.1") && has("Karte nicht gefunden"))
        click("Alle Empfänger an wlan0"); click("Priorität", 1); key(Key.A, ctrl = true); type("150"); key(Key.Enter); frame(5)
        assertEquals(listOf(OutputSettings(OutputProtocol.SACN, "", "10.0.0.7", 150)), asked())
        now(state(OutputSettings(OutputProtocol.SACN, "", "172.16.0.1", 120), error = "Keine Netzwerkkarte hat die Adresse 10.0.0.7"))
        shot("output-sacn")
        assertTrue(has("Keine Netzwerkkarte hat die Adresse 10.0.0.7") && chosen("Alle Empfänger an wlan0"), "die Auswahl bleibt zum Verbessern stehen")
    }

    @Test fun theStateIsPlainEvenWhenNothingWorks() = page(state(failing = true), width = 700, height = 520) {
        shot("output-small-failing")
        now(state(null, connected = false)); shot("output-gone"); assertTrue(has("Die DMX-Ausgabe läuft nicht"))
        now(state(null)); assertTrue(has("Nur beim Start einstellbar"))
        click("Status"); frame(5); assertTrue(has("Verbunden"))
    }

    @Test fun theTitleNamesTheReceiver() {
        assertEquals("sACN an alle Empfänger", outputTitle(OutputSettings(OutputProtocol.SACN, "")))
        assertEquals("Art-Net an 2.0.0.9", outputTitle(OutputSettings(OutputProtocol.ART_NET, "2.0.0.9")))
    }
}
