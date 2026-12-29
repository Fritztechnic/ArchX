package archx.gui

import archx.gui.guilink.AttributeView
import archx.gui.guilink.CellView
import archx.gui.guilink.CueListData
import archx.gui.guilink.FixtureTypeView
import archx.gui.guilink.FixtureView
import archx.gui.guilink.GuiCommand
import archx.gui.guilink.MasterEvent
import archx.gui.guilink.PatchData
import archx.gui.guilink.PatchView
import archx.gui.guilink.PlayAction
import archx.gui.guilink.ShowAction
import archx.gui.guilink.Target
import archx.gui.guilink.ValueData
import archx.gui.panel.AddRequest
import archx.gui.panel.Channel
import archx.gui.panel.FixtureGroup
import archx.gui.panel.Fx
import archx.gui.panel.Look
import archx.gui.panel.ParamGroup
import archx.gui.panel.PatchResult
import archx.gui.panel.Preset
import archx.gui.panel.PresetRef
import archx.gui.panel.Wave
import archx.gui.panel.cellId
import archx.gui.panel.channels
import archx.gui.ui.modules.findTypes
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Oberfläche und Master auf demselben Stand, ohne Netzwerk: der Test spielt den Master. */
class MasterDeskTest {
    private val sent = ArrayList<GuiCommand>()
    private var online = false
    private var ms = 0L

    private val types = listOf(
        FixtureTypeView(1, "Generic", "Par", "4ch", 4, listOf("Dimmer", "Red", "Green", "Blue")), FixtureTypeView(2, "Generic", "Par", "5ch", 5, listOf("Dimmer", "Red", "Green", "Blue", "Strobe")),
        FixtureTypeView(3, "Generic", "Spot", "", 5, listOf("Pan", "Tilt", "Dimmer")),
    )
    private var patch = PatchView(listOf(PatchData(1, 11, "Par 1", 1, 1, 1), PatchData(2, 12, "Par 2", 1, 1, 5), PatchData(3, 13, "Spot", 3, 0, 0)), types, 4)

    private fun shown() = patch.patch.filter { it.universe > 0 }.map { p ->
        val t = types.first { it.id == p.typeId }
        FixtureView(p.id, p.name, p.universe, p.address, t.attributes.map { AttributeView(it, 0f) }, channelCount = t.channelCount)
    }

    private inner class Gui : DeskRig({ c -> if (online) sent += c; online }) {
        fun tick(by: Long = 33) { ms += by; desk.tick(ms); play.tick(ms) }
        fun connect(session: MasterEvent.Session = session(), state: MasterEvent.MasterState = MasterEvent.MasterState(1f, false, emptyList(), 120), vararg more: MasterEvent) {
            online = true
            desk.onConnected()
            for (e in listOf(MasterEvent.ShowView(shown()), state, session) + more) desk.onEvent(e)
            tick()
        }
        fun drop() { online = false; desk.onDisconnected(); tick() }
        fun event(e: MasterEvent) { desk.onEvent(e); tick() }
    }

    private fun session(lists: List<CueListData> = emptyList(), console: String = "", programmer: List<ValueData> = emptyList()) = MasterEvent.Session("Tour", true, console, lists, programmer, patch)
    private fun gui() = Gui()
    private fun take(): List<GuiCommand> = sent.toList().also { sent.clear() }
    private fun look(vararg p: Pair<Channel, Float>) = p.associate { it.first to Look(it.second) }
    private fun set(id: Int, a: String, v: Float, source: String = "") = GuiCommand.SetValue(id, a, v, 0, true, null, source)

    @Test fun connectingChangesNothingAtTheMaster() {
        val g = gui()
        g.connect()
        repeat(5) { g.tick() }
        g.shows.save()
        assertEquals(emptyList(), take())
        assertEquals("Tour", g.shows.name)
        assertEquals(listOf(1, 2, 3), g.model.fixtures.map { it.patchId }, "auch das Fixture ohne Adresse ist da")
        assertFalse(g.history.canUndo)
    }

    @Test fun programmerHoldsAndReleasesAtTheMaster() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 0.4f, PresetRef(ParamGroup.COLOR, 3))
        assertEquals(listOf<GuiCommand>(set(1, "Red", 0.4f, "COLOR.3")), take())
        assertEquals(0.4f, g.model.valueOf(1, "Red"))
        g.event(MasterEvent.ValueChanged(1, "Red", 0.9f))
        assertEquals(0.4f, g.prog.level(1, "Red"), "eine Meldung von vorher zählt nicht")
        g.prog.release(listOf(1), listOf("Red"))
        assertEquals(listOf<GuiCommand>(GuiCommand.ReleaseValue(1, "Red")), take())
        g.event(MasterEvent.ValueChanged(1, "Red", 0.9f))
        assertEquals(0.9f, g.prog.level(1, "Red"))
    }

    @Test fun effectsRunAtTheMasterAndShowHere() {
        val g = gui(); g.connect()
        g.prog.set(1, "Dimmer", 0.5f); take()
        g.prog.setFx(1, "Dimmer", Fx(Wave.PULSE, 1f, 2f, 0.25f))
        val fx = (take().single() as GuiCommand.SetValue).effect!!
        assertEquals(listOf(5f, 1f, 2f, 0.25f), listOf(fx.wave.toFloat(), fx.size, fx.beats, fx.phase))
        g.event(MasterEvent.ValueChanged(1, "Dimmer", 0.8f))
        assertEquals(0.8f, g.model.valueOf(1, "Dimmer"))
        assertEquals(0.5f, g.prog.level(1, "Dimmer"), "der Regler zeigt die Mitte")
        assertEquals(emptyList(), take())
    }

    @Test fun blindTakesEverythingBackAndReturnsIt() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 1f); take()
        g.prog.changeBlind(true)
        g.prog.set(2, "Red", 1f)
        assertEquals(listOf<GuiCommand>(GuiCommand.ReleaseValue(1, "Red")), take())
        g.prog.changeBlind(false)
        assertEquals(setOf<GuiCommand>(set(1, "Red", 1f), set(2, "Red", 1f)), take().toSet())
    }

    @Test fun mastersAreTheMastersJob() {
        val g = gui(); g.connect()
        g.groups.groups += FixtureGroup("Alle", setOf(1, 2), 1)
        g.prog.set(1, "Dimmer", 0.8f); take()
        g.gm.changeLevel(0.5f)
        g.gm.setGroupLevel("Alle", 0.5f)
        g.gm.flash("Alle", true)
        val c = take()
        assertEquals(GuiCommand.SetMaster(0.5f, false), c[0])
        assertEquals(listOf(Target(1), Target(2)), (c[1] as GuiCommand.SetGroupMasters).groups.single().targets)
        assertTrue((c[2] as GuiCommand.SetGroupMasters).groups.single().flash)
        val f = g.model.fixtures.first()
        assertEquals(0.5f, g.gm.out(f, "Dimmer", 0.8f))
        g.gm.flash("Alle", false)
        assertEquals(0.2f, g.gm.out(f, "Dimmer", 0.8f), 1e-5f)
        assertEquals(0.7f, g.gm.out(f, "Red", 0.7f), "mit Dimmer bleiben Farben unberührt")
        assertEquals(0.8f, g.prog.level(1, "Dimmer"))
        assertEquals(listOf(0.5f, 1f, 0.3f), listOf("Dimmer", "Red", "Strobe").map { g.gm.out(f, it, 0.3f, setOf(1)) }, "Highlight")
    }

    @Test fun listsAreSentOnceBeforeTheGo() {
        val g = gui(); g.connect()
        val (list, _) = g.cues.record(1, look((1 to "Dimmer") to 1f))
        g.play.go(list.id)
        val c = take()
        assertEquals(listOf(1000), (c[0] as GuiCommand.PutCueList).list.cues.map { it.number })
        assertEquals(GuiCommand.Play(list.id, PlayAction.GO), c[1])
        repeat(3) { g.tick() }
        assertEquals(emptyList(), take())
        g.cues.remove(list); g.tick()
        assertEquals(listOf<GuiCommand>(GuiCommand.DeleteCueList(list.id)), take())
    }

    @Test fun aChangedPresetUpdatesOnlyTheCuesThatUseIt() {
        val g = gui(); g.connect()
        val ref = PresetRef(ParamGroup.COLOR, 3)
        g.cues.record(1, mapOf((1 to "Red") to Look(1f, null, ref)))
        g.cues.record(2, look((1 to "Dimmer") to 1f))
        g.tick(); take()
        g.presets.put(Preset(ParamGroup.COLOR, 3, "Rot", mapOf("Red" to 0.3f))); g.tick()
        val put = take().single() as GuiCommand.PutCueList
        assertEquals(1, put.list.slot)
        assertEquals(ValueData(Target(1), "Red", 0.3f, null, "COLOR.3"), put.list.cues.single().values.single())
    }

    @Test fun theDisplayFollowsTheMaster() {
        val g = gui(); g.connect()
        val (list, cue) = g.cues.record(1, look((1 to "Dimmer") to 1f)); g.tick()
        g.event(MasterEvent.PlaybackState(list.id, 1000, 500, 0, 2000, false, false, 1f))
        val run = g.play.run(list.id)!!
        assertEquals(cue.id, run.cue?.id)
        assertEquals(0.25f, run.progress, 0.03f)
        g.tick(1000)
        assertEquals(0.77f, run.progress, 0.03f)
        take(); g.play.pause(list.id)
        assertEquals(listOf<GuiCommand>(GuiCommand.Play(list.id, PlayAction.PAUSE)), take())
        g.event(MasterEvent.PlaybackState(list.id, 1000, 1500, 0, 2000, true, false, 1f))
        val held = g.play.run(list.id)!!.progress
        g.tick(5000)
        assertEquals(held, g.play.run(list.id)!!.progress)
        g.event(MasterEvent.PlaybackState(list.id, 0, 0, 0, 1000, false, true, 1f))
        assertTrue(g.play.run(list.id)!!.releasing)
        g.event(MasterEvent.PlaybackState(list.id, 0, 1000, 0, 1000, false, false, 1f))
        assertNull(g.play.run(list.id))
    }

    /** Was ein zweites Mal gestartetes Pult sieht, nachdem [work] am ersten passiert ist. */
    private fun reopened(work: Gui.() -> Unit): Gui {
        val first = gui(); first.connect(); first.work(); first.shows.save(); first.tick()
        val c = take()
        val lists = c.filterIsInstance<GuiCommand.PutCueList>().associate { it.list.id to it.list }.values.toList()
        val prog = c.filterIsInstance<GuiCommand.SetValue>().associateBy { it.patchId to it.attribute }.values.map { ValueData(Target(it.patchId, it.cell), it.attribute, it.value, it.effect, it.source) }
        val console = c.filterIsInstance<GuiCommand.SetConsoleData>().lastOrNull()?.text.orEmpty()
        val masters = c.filterIsInstance<GuiCommand.SetGroupMasters>().lastOrNull()?.groups.orEmpty()
        return gui().also { it.connect(session(lists, console, prog), MasterEvent.MasterState(0.6f, false, masters, 99), *lists.map { l -> MasterEvent.PlaybackState(l.id, 0, 0, 0, 0, false, false, 0.7f) }.toTypedArray()) }
    }

    @Test fun anotherGuiContinuesWhereTheFirstStopped() {
        lateinit var before: Gui
        val g = reopened {
            before = this
            groups.groups += FixtureGroup("Vorn", setOf(1), 3, missing = setOf(77))
            gm.setGroupLevel("Vorn", 0.4f)
            presets.put(Preset(ParamGroup.COLOR, 12, "Eigenes", mapOf("Red" to 0.1f)))
            cues.record(2, mapOf((1 to "Red") to Look(0.1f, Fx(Wave.SINE, 0.5f, 4f), PresetRef(ParamGroup.COLOR, 12))), 1.5f)
            prog.set(1, "Dimmer", 0.6f)
            prog.setFx(1, "Dimmer", Fx(Wave.UP, 0.2f, 1f))
        }
        repeat(3) { g.tick() }; g.shows.save()
        assertEquals(emptyList(), take(), "nichts davon ist eine Änderung")
        assertEquals(before.cues.lists.toList(), g.cues.lists.toList())
        assertEquals(before.prog.looks(), g.prog.looks())
        assertEquals("Eigenes", g.presets.at(ParamGroup.COLOR, 12)?.name)
        assertEquals(setOf(77), g.groups.at(3)?.missing)
        assertEquals(listOf(0.6f, 0.4f, 0.7f, 99f), listOf(g.gm.level, g.gm.groupLevel("Vorn"), g.play.level(g.cues.lists[0].id), g.play.bpm.toFloat()))
        val id = g.cues.newId()
        assertTrue(g.cues.lists.none { l -> l.id == id || l.cues.any { it.id == id } })
    }

    @Test fun workDoneOfflineReachesAMasterThatDidNotChange() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 1f); take()
        val held = listOf(ValueData(Target(1), "Red", 1f))
        g.drop()
        g.prog.set(1, "Red", 0.2f); g.prog.set(2, "Red", 0.3f); g.gm.changeLevel(0.5f)
        val (list, _) = g.cues.record(1, look((1 to "Dimmer") to 1f)); g.tick()
        assertEquals(emptyList(), take())
        g.connect(session(programmer = held))
        val c = take()
        assertTrue(c.containsAll(listOf(set(1, "Red", 0.2f), set(2, "Red", 0.3f), GuiCommand.SetMaster(0.5f, false))), "$c")
        assertEquals(list.id, c.filterIsInstance<GuiCommand.PutCueList>().single().list.id)
        assertEquals(0.2f, g.model.valueOf(1, "Red"))
        assertEquals(emptyList(), g.said)
    }

    @Test fun aRestartedMasterGetsTheProgrammerBack() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 1f); take()
        g.drop(); g.connect(session())
        assertEquals(listOf<GuiCommand>(set(1, "Red", 1f)), take())
        assertEquals(emptyList(), g.said)
    }

    @Test fun aMasterWithADifferentShowWinsAndUndoBringsOursBack() {
        val g = gui(); g.connect()
        g.cues.record(1, look((1 to "Dimmer") to 1f)); g.tick(); g.history.note()
        val ours = g.cues.lists.toList()
        g.drop(); take()
        g.connect(session())
        assertEquals(0, g.cues.lists.size)
        assertEquals(1, g.said.size)
        g.history.note(); g.history.undo(); g.tick()
        assertEquals(ours, g.cues.lists.toList())
        assertEquals(1, take().filterIsInstance<GuiCommand.PutCueList>().size)
    }

    @Test fun dataOfANewerGuiIsNeverOverwritten() {
        val g = gui()
        g.connect(session(console = "archx-gui-show\t99\nneu"))
        g.groups.groups += FixtureGroup("A", setOf(1), 1)
        g.shows.save()
        assertTrue(take().none { it is GuiCommand.SetConsoleData })
        assertTrue(g.shows.problem != null)
    }

    @Test fun savingSendsEverythingFirst() {
        val g = gui(); g.connect()
        g.groups.groups += FixtureGroup("A", setOf(1), 1)
        g.cues.record(1, look((1 to "Dimmer") to 1f))
        assertNull(g.desk.save())
        assertEquals(listOf("SetConsoleData", "PutCueList", "SaveShow"), take().map { it::class.simpleName })
        g.event(MasterEvent.ShowSaved("")); g.event(MasterEvent.ShowSaved("Platte voll"))
        assertEquals(listOf("„Tour“ gespeichert", "Show nicht gespeichert: Platte voll"), g.said)
    }

    // ------------------------------------------------------------------ Patch

    @Test fun patchEditsGoToTheMasterAndItsAnswerCounts() {
        val g = gui(); g.connect()
        val svc = g.desk.patch
        assertEquals(listOf("4ch", "5ch"), svc.types.first { it.name == "Par" }.modes.map { it.name })
        assertEquals("Standard", svc.types.first { it.name == "Spot" }.modes.single().name)
        assertEquals(5, g.model.fixtures.last().channels())
        assertTrue(svc.add(AddRequest(svc.types[0].id, "5ch", 2, 20, "Neu #", 1, 1, 0)) is PatchResult.Ok)
        val asked = (take().single() as GuiCommand.SetPatch).patch
        assertEquals(listOf(PatchData(4, 20, "Neu 1", 2, 1, 9), PatchData(5, 21, "Neu 2", 2, 1, 14)), asked.takeLast(2))
        patch = PatchView(asked, types, 6)
        g.desk.onEvent(MasterEvent.ShowView(shown())); g.event(MasterEvent.PatchResult("", patch))
        assertEquals(listOf(1, 2, 3, 4, 5), g.model.fixtures.map { it.patchId })
        svc.remove(listOf(5)); svc.undo()
        val back = take().map { (it as GuiCommand.SetPatch).patch.size }
        assertEquals(listOf(4, 5), back)
    }

    @Test fun aRefusedPatchShowsWhatIsReallyThere() {
        val g = gui(); g.connect()
        g.desk.patch.rename(listOf(1), "Anders")
        g.event(MasterEvent.PatchResult("Der Typ fehlt", patch))
        assertTrue(g.said.single().contains("Der Typ fehlt"))
        assertFalse(g.desk.patch.canUndo)
        take(); g.desk.patch.setNumber(2, 50)
        assertEquals("Par 1", (take().single() as GuiCommand.SetPatch).patch[0].name)
    }

    @Test fun valuesOfAFixtureWithoutAddressWaitForThePatch() {
        val g = gui(); g.connect()
        g.prog.set(3, "Pan", 0.3f)
        assertEquals(emptyList(), take())
        patch = patch.copy(patch = patch.patch.map { if (it.id == 3) it.copy(universe = 1, address = 100) else it })
        g.desk.onEvent(MasterEvent.ShowView(shown())); g.event(MasterEvent.PatchResult("", patch))
        assertEquals(listOf<GuiCommand>(set(3, "Pan", 0.3f)), take())
    }

    @Test fun cellsAreFixturesOfTheirOwn() {
        val g = gui()
        online = true
        g.desk.onConnected()
        val bar = FixtureView(1, "Bar", 1, 1, listOf(AttributeView("Dimmer", 0f)), listOf(CellView(1, "", listOf(AttributeView("Red", 0f))), CellView(2, "Mitte", listOf(AttributeView("Red", 0.5f)))), 3)
        for (e in listOf(MasterEvent.ShowView(listOf(bar)), MasterEvent.MasterState(1f, false, emptyList(), 120), session())) g.desk.onEvent(e)
        g.tick()
        val cell = cellId(1, 2)
        val f = g.model.fixtures.first { it.patchId == cell }
        assertEquals("Bar, Mitte", f.name)
        assertEquals(0.5f, g.model.valueOf(cell, "Red"))
        g.prog.set(cell, "Red", 1f)
        assertEquals(listOf<GuiCommand>(GuiCommand.SetValue(1, "Red", 1f, 2, true)), take())
        g.event(MasterEvent.ValueChanged(1, "Red", 0.25f, 1))
        assertEquals(0.25f, g.model.valueOf(cellId(1, 1), "Red"))
        g.gm.changeLevel(0.5f)
        assertEquals(1f, g.gm.out(f, "Red", 1f), "der gemeinsame Dimmer ist schon gedimmt")
    }

    @Test fun aMasterWithoutSessionStillTakesValues() {
        val g = gui()
        online = true
        g.desk.onConnected(); g.desk.onEvent(MasterEvent.ShowView(shown())); g.tick()
        g.tick(600)
        g.prog.set(1, "Red", 1f); g.gm.changeLevel(0.5f); g.tick()
        assertFalse(g.desk.known)
        assertEquals(listOf<GuiCommand>(set(1, "Red", 1f)), take())
    }

    @Test fun anotherShowReplacesEverythingWithoutAWarning() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 1f)
        g.groups.groups += FixtureGroup("Alt", setOf(1), 1)
        g.gm.changeLevel(0.5f); g.tick(); take()
        var result: String? = "offen"
        g.desk.change(ShowAction.OPEN, "Tour 2", saveFirst = true) { result = it }
        // erst kommt alles Offene, dann die Bitte
        assertEquals(GuiCommand.ShowRequest(ShowAction.OPEN, "Tour 2", true), take().last())

        // was jetzt noch passiert, könnte schon bei der neuen Show ankommen
        g.prog.set(1, "Red", 0.3f); g.cues.record(1, look((1 to "Red") to 1f)); g.shows.save(); g.gm.changeBlackout(true); g.tick()
        assertEquals(listOf<GuiCommand>(GuiCommand.SetMaster(0.5f, true)), take())

        patch = PatchView(emptyList(), types, 1)
        g.desk.onEvent(MasterEvent.ShowOpened(ShowAction.OPEN, "Tour 2", ""))
        g.connect(session().copy(showName = "Tour 2"), MasterEvent.MasterState(0.5f, true, emptyList(), 100))
        assertNull(result)
        assertEquals("Tour 2", g.shows.name)
        assertEquals(emptyList(), g.model.fixtures); assertEquals(emptyList(), g.groups.groups.toList()); assertEquals(emptyList(), g.cues.lists.toList())
        assertEquals(emptyMap(), g.prog.looks())
        assertEquals(0.5f to true, g.gm.level to g.gm.blackout); assertEquals(100, g.play.bpm)
        assertFalse(g.history.canUndo)
        assertEquals(listOf("„Tour 2“ geöffnet"), g.said)
        repeat(3) { g.tick() }; g.shows.save()
        assertEquals(emptyList(), take(), "die neue Show bleibt, wie sie ist")
    }

    @Test fun ifTheShowCannotBeOpenedWorkGoesOn() {
        val g = gui(); g.connect()
        g.prog.set(1, "Red", 1f); g.tick()
        var result: String? = null
        g.desk.change(ShowAction.OPEN, "Kaputt") { result = it }
        g.prog.set(1, "Green", 0.4f); g.prog.release(listOf(1), listOf("Red"))
        g.cues.record(1, look((1 to "Red") to 1f)); take()
        g.event(MasterEvent.ShowOpened(ShowAction.OPEN, "", "the file is damaged"))
        assertEquals("the file is damaged", result)
        val late = take()
        assertTrue(set(1, "Green", 0.4f) in late && GuiCommand.ReleaseValue(1, "Red") in late && late.any { it is GuiCommand.PutCueList }, "$late")
        assertEquals(emptyList(), g.said)

        g.desk.change(ShowAction.OPEN, "Weg") { result = it }
        g.drop()
        assertTrue("Verbindung" in result!!)
    }

    @Test fun saveAsKeepsWorkingInTheNewShow() {
        val g = gui(); g.connect(session().copy(canSave = false))
        g.prog.set(1, "Red", 1f); take()
        var result: String? = "offen"
        g.desk.change(ShowAction.SAVE_AS, "Kopie") { result = it }
        g.event(MasterEvent.ShowOpened(ShowAction.SAVE_AS, "Kopie", ""))
        assertNull(result)
        assertEquals("Kopie" to true, g.shows.name to g.desk.canSave)
        assertTrue(g.prog.has(1, "Red"))
        assertNull(g.desk.save())
    }

    @Test fun libraryTypesCanBePatchedButTheShowsOwnComeFirst() {
        val g = gui(); g.connect()
        fun names() = g.desk.patch.types.map { t -> Triple(t.maker, t.name, t.modes.map { it.name }) }
        val before = names()
        g.event(MasterEvent.FixtureLibrary(listOf(types[0], FixtureTypeView(2_000_005, "Generic", "Par", "5ch", 5, listOf("Red")), FixtureTypeView(2_000_006, "ACME", "Beam 7", "14ch", 14, listOf("Pan", "Dimmer")))))
        assertEquals(before, names().dropLast(1))
        assertEquals(3, g.model.fixtures.size)
        val beam = findTypes(g.desk.patch.types, "beam acme").single()
        assertTrue(g.desk.patch.add(AddRequest(beam.id, "14ch", 1, 50, "Beam", 2, 1, 0)) is PatchResult.Ok)
        assertEquals(2_000_006, take().filterIsInstance<GuiCommand.SetPatch>().single().patch.last().typeId)
        assertEquals(g.desk.patch.types, findTypes(g.desk.patch.types, " "))
        assertEquals(emptyList(), findTypes(g.desk.patch.types, "beam generic"))
    }
}
