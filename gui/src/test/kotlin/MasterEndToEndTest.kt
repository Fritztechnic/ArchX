@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package archx.gui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Density
import archx.gui.guilink.GuiCommand
import archx.gui.guilink.GuiLinkClient
import archx.gui.guilink.OutputProtocol
import archx.gui.guilink.OutputSettings
import archx.gui.guilink.ShowAction
import archx.gui.panel.AddRequest
import archx.gui.panel.Channel
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.FixtureGroup
import archx.gui.panel.Fx
import archx.gui.panel.Look
import archx.gui.panel.MasterDesk
import archx.gui.panel.ParamGroup
import archx.gui.panel.PatchResult
import archx.gui.panel.Preset
import archx.gui.panel.Wave
import archx.gui.ui.Workspace
import archx.gui.ui.WorkspaceStore
import archx.gui.ui.modules.Modules
import archx.gui.ui.modules.findTypes
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Die GUI gegen den echten Master, bis zu den Art-Net-Paketen des DMX-Submasters. Läuft nur, wenn ARCHX_MASTER,
 * ARCHX_SUBMASTER, ARCHX_INTERPRETER und ARCHX_FIXTURES (ofl_library) auf die gebauten Programme zeigen.
 */
@EnabledIfEnvironmentVariable(named = "ARCHX_MASTER", matches = ".+")
class MasterEndToEndTest : UiTest() {
    @TempDir lateinit var dir: File
    private val children = ArrayList<Process>()
    private val clients = ArrayList<GuiLinkClient>()
    private val artnet = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 1000 }

    @AfterEach fun stop() { clients.forEach { it.close() }; children.reversed().forEach { it.destroy(); it.waitFor() }; artnet.close() }

    private fun start(vararg command: String, port: Regex): Pair<Process, Int> {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start().also { children += it }
        val lines = p.inputStream.bufferedReader()
        while (true) {
            val line = lines.readLine() ?: error("${command[0]} ist beendet")
            port.find(line)?.let { m ->
                Thread { runCatching { lines.forEachLine { println(it) } } }.apply { isDaemon = true }.start()
                return p to m.groupValues[1].toInt()
            }
        }
    }

    private val show by lazy { File(dir, "tour.archx") }
    private fun submaster() = start(System.getenv("ARCHX_SUBMASTER"), "--link-port", "0", "--target-ip", "127.0.0.1", "--protocol", "artnet", "--artnet-port", "${artnet.localPort}", port = Regex("Link 127\\.0\\.0\\.1:(\\d+)")).second
    private fun master(dmx: Int, gui: Int = 0) = start(
        System.getenv("ARCHX_MASTER"), "--gui-port", "$gui", "--dmx-port", "$dmx", "--show", show.path, "--interpreter", System.getenv("ARCHX_INTERPRETER"), port = Regex("GUI 127\\.0\\.0\\.1:(\\d+)"),
    )
    private fun pack() {
        val p = ProcessBuilder(System.getenv("ARCHX_INTERPRETER"), "pack", "../schema/testdata/showfile_example.bin", show.path).inheritIO().start()
        assertEquals(0, p.waitFor())
    }

    private inner class Rig(port: Int, private val wire: Wire = Wire()) : DeskRig({ wire.client.sendCommand(it) }) {
        init { wire.client = GuiLinkClient(port, desk).also { clients += it; it.start() } }
        fun run(ms: Long) { val end = now() + ms; while (now() < end) { desk.tick(now()); play.tick(now()); Thread.sleep(8) } }
        fun until(what: String, limit: Long = 8000, ok: () -> Boolean) { val end = now() + limit; while (!ok()) { assertTrue(now() < end, "wartet auf: $what, Meldungen: $said"); run(16) } }
        fun leave() { desk.finish(); wire.client.flush(500); wire.client.close(); clients -= wire.client }
    }
    private class Wire { lateinit var client: GuiLinkClient }
    private fun now() = System.nanoTime() / 1_000_000

    /** Neuester Stand eines Universe (ab 1), alles Ältere im Puffer verworfen. */
    private fun dmx(universe: Int = 1): IntArray {
        val buffer = DatagramPacket(ByteArray(2000), 2000)
        artnet.soTimeout = 1
        try { while (true) artnet.receive(buffer) } catch (_: SocketTimeoutException) {}
        artnet.soTimeout = 1000
        repeat(200) {
            artnet.receive(buffer)
            val d = buffer.data
            if (buffer.length > 18 && d[9].toInt() == 0x50 && (d[14].toInt() or (d[15].toInt() shl 8)) in setOf(universe - 1, universe) && seen(d, universe)) return IntArray(buffer.length - 18) { d[18 + it].toInt() and 255 }
        }
        error("kein Universe $universe")
    }
    private var base: Int? = null
    private fun seen(d: ByteArray, universe: Int): Boolean {
        val u = d[14].toInt() or (d[15].toInt() shl 8)
        return u == universe - 1 + (base ?: 0)
    }

    private fun look(vararg p: Pair<Channel, Float>) = p.associate { it.first to Look(it.second) }

    @Test fun aShowSurvivesFromTheFirstFaderToTheNextStart() {
        pack()
        val link = submaster()
        val (process, port) = master(link)
        val g = Rig(port)
        g.until("Session") { g.desk.known }
        assertTrue(g.desk.canSave)
        val type = g.desk.patch.types.first { t -> t.modes.any { it.attributes.containsAll(listOf("Dimmer", "Red")) } }
        val mode = type.modes.first { it.attributes.containsAll(listOf("Dimmer", "Red")) }
        assertTrue(g.desk.patch.add(AddRequest(type.id, mode.name, 2, 90, "Test #", 1, 300, 0)) is PatchResult.Ok)
        g.until("neue Fixtures") { g.model.fixtures.count { it.name.startsWith("Test ") } == 2 }
        val f = g.model.fixtures.first { it.name == "Test 1" }
        val id = f.patchId
        assertEquals(1 to 300, f.universe to f.address)
        val before = dmx()

        // Programmer, und auf welchem Kanal er ankommt
        g.prog.set(id, "Dimmer", 1f); g.run(150)
        val slot = dmx().indices.first { dmx()[it] != before[it] }
        assertTrue(slot in 299 until 299 + mode.channels, "Kanal ${slot + 1}")
        fun level() = dmx()[slot]
        assertEquals(255, level())
        fun reaches(want: Int) {
            val from = now(); var is_ = level()
            while (is_ != want && now() - from < 2000) { g.run(16); is_ = level() }
            println("REACH $want nach ${now() - from} ms")
            assertEquals(want, is_)
        }

        // Grand Master, Gruppe, Flash, Blackout, Highlight, Blind
        g.gm.changeLevel(0.5f); reaches(128)
        g.groups.groups += FixtureGroup("Testgruppe", setOf(id), 1)
        g.gm.setGroupLevel("Testgruppe", 0.5f); reaches(64)
        assertEquals(0.25f, g.gm.out(f, "Dimmer", 1f))
        g.gm.flash("Testgruppe", true); g.run(150); assertTrue(level() > 64)
        g.gm.flash("Testgruppe", false); reaches(64)
        g.prog.highlight(setOf(id)); reaches(128); assertEquals(0.5f, g.gm.out(f, "Dimmer", 1f, g.prog.highlighted))
        g.prog.highlight(emptySet()); reaches(64)
        g.gm.setGroupLevel("Testgruppe", 1f); g.gm.changeLevel(1f)
        g.prog.changeBlind(true); reaches(0)
        g.prog.changeBlind(false); reaches(255)

        // Effekt läuft beim Master und ist hier zu sehen
        g.prog.set(id, "Dimmer", 0.5f); g.prog.setFx(id, "Dimmer", Fx(Wave.SINE, 1f, 1f))
        val out = HashSet<Int>(); val shown = HashSet<Float>()
        repeat(20) { g.run(30); out += level(); shown += g.model.valueOf(id, "Dimmer")!! }
        assertTrue(out.max() - out.min() > 120, "$out"); assertTrue(shown.max() - shown.min() > 0.5f, "$shown")
        g.prog.release(listOf(id), listOf("Dimmer")); reaches(0)

        // Cues mit Blende
        val (list, one) = g.cues.record(5, look((id to "Dimmer") to 1f))
        g.play.go(list.id); g.run((one.fade * 500).toLong())
        assertTrue(level() in 90..165, "mitten in der Blende: ${level()}")
        assertEquals(one.id, g.play.run(list.id)?.cue?.id)
        assertTrue(abs(g.play.run(list.id)!!.progress - 0.5f) < 0.2f)
        g.run((one.fade * 500).toLong()); reaches(255); g.until("Anzeige am Ziel") { g.model.valueOf(id, "Dimmer") == 1f }
        g.play.setLevel(list.id, 0.5f); reaches(128)
        // Programmer liegt darüber, danach fällt es auf die Liste zurück
        g.prog.set(id, "Dimmer", 0.1f); reaches(26)
        g.prog.release(listOf(id), listOf("Dimmer")); reaches(128)
        g.play.release(list.id); g.run(1300); reaches(0); assertNull(g.play.run(list.id))

        // Neue GUI: alles ist noch da, das Licht läuft weiter
        g.presets.put(Preset(ParamGroup.COLOR, 14, "Mein Rot", mapOf("Red" to 0.9f)))
        g.prog.set(id, "Red", 0.7f); g.play.go(list.id); g.play.changeBpm(97); g.run(2200)
        g.groups.groups += FixtureGroup("Im letzten Moment", setOf(id), 2); g.leave(); Thread.sleep(200)
        assertEquals(128, level())
        val h = Rig(port)
        h.until("Session") { h.desk.known }; h.run(200)
        assertEquals(g.cues.lists.toList(), h.cues.lists.toList()); assertEquals(g.groups.groups.toList(), h.groups.groups.toList())
        assertEquals(g.prog.looks(), h.prog.looks()); assertEquals("Mein Rot", h.presets.at(ParamGroup.COLOR, 14)?.name)
        assertEquals(97, h.play.bpm); assertEquals(0.5f, h.play.level(list.id)); assertEquals(one.id, h.play.run(list.id)?.cue?.id)

        // Speichern, Master neu starten: die GUI verbindet sich von selbst wieder
        assertNull(h.desk.save()); h.until("gespeichert") { h.said.any { "gespeichert" in it } }
        process.destroy(); process.waitFor(); h.until("getrennt") { !h.model.connected }
        h.cues.record(6, look((id to "Dimmer") to 0.3f)); h.run(100)
        master(link, port)
        h.until("wieder verbunden") { h.model.connected }; h.run(600)
        assertEquals(emptyList(), h.said.filter { "gespeichert" !in it }, "der Stand war derselbe")
        assertNull(h.play.run(list.id), "der neue Master spielt noch nichts")
        assertEquals(0.7f, h.prog.level(id, "Red")); assertTrue(h.prog.has(id, "Red"))
        val i = Rig(port).also { h.leave() }
        i.until("Session") { i.desk.known }
        assertEquals(h.cues.lists.toList(), i.cues.lists.toList(), "auch die Liste, die ohne Master entstand")
        assertEquals("Test 1", i.model.fixtures.first { it.patchId == id }.name)

        // Lange Nachrichten: viele Fixtures und ein großer Cue
        val many = i.desk.patch.add(AddRequest(type.id, mode.name, 400, 200, "Viele #", 2, 1, 0))
        assertTrue(many is PatchResult.Ok, "$many")
        i.until("400 Fixtures") { i.model.fixtures.size > 400 }
        val big = i.model.fixtures.filter { it.name.startsWith("Viele") }.flatMap { x -> x.attributes.map { (x.patchId to it.name) to 0.123f } }
        i.cues.record(7, big.associate { it.first to Look(it.second) }); i.run(500); i.leave()
        val j = Rig(port); j.until("Session") { j.desk.known }
        assertEquals(i.cues.at(7), j.cues.at(7))
        assertEquals(emptyList(), i.said + j.said)
    }

    @Test fun theWorkspaceWorksOnTheRealMaster() {
        pack()
        val (_, port) = master(submaster())
        lateinit var model: FaderPanelModel
        lateinit var client: GuiLinkClient
        val desk = MasterDesk { client.sendCommand(it) }
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            model = remember { FaderPanelModel { _, _, _ -> }.apply { onChanged = { version++ } } }
            Workspace(model, version, remember { WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures") }, masterFile = null, cues = cues, desk = desk, drive = frames)
        }
        try {
            scene.shot("master_0_wartet")
            client = GuiLinkClient(port, desk).also { clients += it; it.start() }
            fun settle(ms: Int = 600) = repeat(ms / 50) { Thread.sleep(50); scene.wait(50) }
            settle(1500)
            assertTrue(desk.known && model.fixtures.isNotEmpty())
            scene.shot("master_1_fixtures")
            scene.key(Key.S, ctrl = true); settle()
            scene.shot("master_2_gespeichert")
            desk.patch.remove(model.fixtures.map { it.patchId }); settle()
            assertEquals(0, model.fixtures.size)
            scene.shot("master_3_leer")
        } finally { scene.close() }
    }

    /** Umstellen, während Licht läuft, und nach dem Neustart des Submasters geht es dort weiter. Alles bleibt auf diesem Rechner. */
    @Test fun theOutputMovesWhileTheShowRuns() {
        pack()
        val file = File(dir, "config/dmx-output.txt")
        // ein früher gewähltes Ziel, an dem niemand hört
        file.parentFile.mkdirs(); file.writeText("protocol: ART_NET target_ip: \"127.0.0.2\" priority: 100")
        fun submaster(port: Int) = start(System.getenv("ARCHX_SUBMASTER"), "--link-port", "$port", "--artnet-port", "${artnet.localPort}", "--settings", file.path, port = Regex("Link 127\\.0\\.0\\.1:(\\d+)"))
        fun silent(): Boolean { artnet.soTimeout = 300; return try { while (true) artnet.receive(DatagramPacket(ByteArray(2000), 2000)); false } catch (_: SocketTimeoutException) { true } }

        val (first, link) = submaster(0)
        val g = Rig(master(link).second)
        g.until("Stand der Ausgabe") { g.desk.known && g.desk.output?.settings != null }
        assertEquals("127.0.0.2", g.desk.output!!.settings!!.target)
        val f = g.model.fixtures.first { x -> x.attributes.any { it.name == "Dimmer" } }
        g.prog.set(f.patchId, "Dimmer", 1f); g.run(200)
        assertTrue(silent(), "hier dürfte noch nichts ankommen")

        val here = OutputSettings(OutputProtocol.ART_NET, "127.0.0.1")
        assertNull(g.desk.changeOutput(here)); g.until("umgestellt") { g.desk.output?.settings == here }
        assertTrue(255 in dmx(f.universe), "das Licht von vorher kommt ohne neuen Befehl an")

        g.desk.changeOutput(OutputSettings(OutputProtocol.SACN, "", "192.0.2.1")); g.until("abgelehnt") { g.desk.output?.error.orEmpty().isNotEmpty() }
        assertEquals(here, g.desk.output!!.settings); dmx(f.universe)

        first.destroy(); first.waitFor(); g.until("Submaster weg") { g.desk.output?.connected == false }
        assertEquals("Die DMX-Ausgabe läuft nicht mehr", g.said.last())
        submaster(link); g.until("Submaster wieder da") { g.desk.output?.settings == here }
        assertTrue(255 in dmx(f.universe))
    }

    /** Zwei handgeschriebene Geräte im Format der Open Fixture Library. */
    private fun library() = File(dir, "ofl").also { ofl ->
        File(ofl, "acme").mkdirs()
        File(ofl, "manufacturers.json").writeText("""{"acme": {"name": "ACME Lighting"}}""")
        fun json(name: String, modes: String) = """{"name": "$name", "meta": {"lastModifyDate": "2026-01-01"}, "availableChannels": {
            "Dimmer": {"fineChannelAliases": ["Dimmer fine"], "capability": {"type": "Intensity"}}, "Red": {"capability": {"type": "ColorIntensity", "color": "Red"}},
            "Pan": {"defaultValue": 128, "capability": {"type": "Pan", "angleStart": "0deg", "angleEnd": "540deg"}}}, "modes": [$modes]}"""
        File(ofl, "acme/beam-7.json").writeText(json("Beam 7", """{"name": "4ch", "channels": ["Pan", "Dimmer", "Dimmer fine", "Red"]}, {"name": "kaputt", "channels": ["Gibt es nicht"]}"""))
        repeat(20) { File(ofl, "acme/par-$it.json").writeText(json("Par $it", """{"name": "2ch", "channels": ["Dimmer", "Red"]}""")) }
    }

    @Test fun showsAreSwitchedAndFixturesComeFromTheLibrary() {
        pack()
        val (_, port) = start(
            System.getenv("ARCHX_MASTER"), "--gui-port", "0", "--dmx-port", "${submaster()}", "--show-dir", dir.path, "--autosave-dir", File(dir, "autosave").path,
            "--interpreter", System.getenv("ARCHX_INTERPRETER"), "--fixture-dir", library().path, "--fixture-reader", System.getenv("ARCHX_FIXTURES"), port = Regex("GUI 127\\.0\\.0\\.1:(\\d+)"),
        )
        val g = Rig(port)
        fun change(action: ShowAction, name: String, saveFirst: Boolean = false): String? {
            var answer: String? = "offen"; g.desk.change(action, name, saveFirst) { answer = it }; g.until("Antwort zu $name") { answer != "offen" }
            if (answer == null && action != ShowAction.SAVE_AS) g.until("Show $name") { "„$name“ geöffnet" in g.said }
            g.run(100); return answer
        }
        fun folder() = run { g.desk.askShows(); g.until("Liste der Shows") { g.desk.folder != null }; g.desk.folder!! }
        // die zuletzt gespeicherte Show aus dem Ordner
        g.until("Session") { g.desk.known }
        assertEquals("tour" to false, folder().let { it.current to it.unsaved })

        val first = g.model.fixtures.first()
        g.gm.changeLevel(0.5f); g.prog.set(first.patchId, "Dimmer", 1f); g.run(200)
        val slot = dmx().indexOfFirst { it == 128 }
        assertTrue(slot >= 0)

        // neue Show: das alte Licht ist aus, der Master bleibt, wo er stand
        assertNull(change(ShowAction.NEW, "Sommerfest"))
        assertEquals(emptyList(), g.model.fixtures); assertEquals(emptyMap(), g.prog.looks()); assertEquals(0.5f, g.gm.level)
        assertEquals(0, dmx()[slot])

        // ein Gerät aus der Bibliothek, bis auf den Kanal
        g.until("Bibliothek") { findTypes(g.desk.patch.types, "acme beam").isNotEmpty() }
        val beam = findTypes(g.desk.patch.types, "acme beam").single()
        assertEquals(listOf("4ch"), beam.modes.map { it.name })
        assertTrue(g.desk.patch.add(AddRequest(beam.id, "4ch", 1, 1, "Beam", 1, 101, 0)) is PatchResult.Ok)
        g.until("Beam") { g.model.fixtures.size == 1 }
        val id = g.model.fixtures.single().patchId
        g.gm.changeLevel(1f); g.prog.set(id, "Dimmer", 1f); g.prog.set(id, "Red", 0.5f); g.run(200)
        assertEquals(listOf(128, 255, 255, 128), dmx().slice(100..103))
        g.cues.record(1, look((id to "Dimmer") to 1f))
        g.groups.groups += FixtureGroup("Beams", setOf(id), 1); g.shows.save(); g.run(100)
        assertTrue(folder().unsaved)

        // kopieren, zurück zur alten Show und wieder her
        assertNull(change(ShowAction.SAVE_AS, "Sommerfest 2"))
        assertTrue(!folder().unsaved && g.prog.has(id, "Dimmer"))
        assertEquals("Name gibt es", change(ShowAction.SAVE_AS, "TOUR")?.let { "Name gibt es" })
        g.cues.record(2, look((id to "Red") to 1f)); g.run(100)
        assertNull(change(ShowAction.OPEN, "tour", saveFirst = true))
        assertEquals(first.name, g.model.fixtures.first().name)
        assertEquals(0, dmx()[101]); assertEquals(emptyList(), g.groups.groups.toList())
        assertNull(change(ShowAction.OPEN, "Sommerfest 2"))
        assertEquals("Beam" to 2, g.model.fixtures.single().name to g.cues.lists.size)
        assertEquals(listOf("Beams"), g.groups.groups.map { it.name })
        assertEquals("ACME Lighting", g.desk.patch.types.first().maker, "der Typ steckt jetzt in der Show")
        assertNull(change(ShowAction.OPEN, "Sommerfest")); assertEquals(emptyList(), g.model.fixtures, "vor dem Kopieren nie gespeichert")
        assertEquals(setOf("tour", "Sommerfest", "Sommerfest 2"), folder().names.toSet())
        assertEquals(emptyList(), g.said.filter { "geöffnet" !in it && "gespeichert" !in it })
    }

    @Test fun theShowDialogWorksOnTheRealMaster() {
        pack()
        val (_, port) = start(
            System.getenv("ARCHX_MASTER"), "--gui-port", "0", "--dmx-port", "${submaster()}", "--show", show.path,
            "--interpreter", System.getenv("ARCHX_INTERPRETER"), "--fixture-dir", library().path, "--fixture-reader", System.getenv("ARCHX_FIXTURES"), port = Regex("GUI 127\\.0\\.0\\.1:(\\d+)"),
        )
        lateinit var model: FaderPanelModel
        lateinit var client: GuiLinkClient
        val desk = MasterDesk { client.sendCommand(it) }
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            model = remember { FaderPanelModel { _, _, _ -> }.apply { onChanged = { version++ } } }
            Workspace(model, version, remember { WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures") }, masterFile = null, cues = cues, desk = desk, drive = frames)
        }
        try {
            client = GuiLinkClient(port, desk).also { clients += it; it.start() }
            fun settle(ms: Int = 600) = repeat(ms / 50) { Thread.sleep(50); scene.wait(50) }
            settle(1500)
            assertTrue(desk.known && findTypes(desk.patch.types, "beam").isNotEmpty())
            // nach dem Speichern sagt die offene Seite von selbst, dass alles gesichert ist
            desk.patch.rename(listOf(model.fixtures.first().patchId), "Vorne"); settle()
            scene.click("Testshow"); settle()
            assertTrue(scene.has("Es gibt Änderungen, die noch nicht in der Showdatei stehen."))
            scene.click("Speichern"); settle(1000); assertTrue(scene.has("Alles gespeichert."))
            scene.click("Menü"); settle(100)
            // Änderung, dann eine neue Show: erst fragt die GUI
            desk.patch.remove(listOf(model.fixtures.first().patchId)); settle()
            scene.click("Testshow"); settle()
            assertTrue(scene.has("tour") && scene.has("geöffnet") && scene.has("Es gibt Änderungen, die noch nicht in der Showdatei stehen."))
            scene.shot("master_4_shows")
            scene.click("Neue Show …"); settle(100); scene.type("tour"); scene.click("Anlegen"); settle(100)
            assertTrue(scene.has("Name gibt es schon"))
            scene.click("Name", 1); scene.type(" 2"); scene.shot("master_5_neu"); scene.click("Anlegen"); settle(100)
            assertTrue(scene.has("Änderungen speichern?"))
            scene.shot("master_6_fragt")
            scene.click("Speichern und weiter"); settle(1200)
            assertTrue(scene.has("tour 2") && model.fixtures.isEmpty())
            scene.shot("master_7_neue_show")

            // Gerät aus der Bibliothek suchen
            scene.click("Menü"); scene.click("Patch"); settle(200)
            scene.click("Neue Fixtures"); settle(100); scene.type("acme beam"); settle(100)
            assertTrue(scene.has("Beam 7") && !scene.has("Par 3"))
            scene.shot("master_8_bibliothek")
            scene.type("x"); settle(100); assertTrue(scene.has("Nichts gefunden"))
        } finally { scene.close() }
    }
}
