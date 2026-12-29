package archx.master.app

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.ListShows
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.RecordCue
import archx.guilink.proto.SaveShow
import archx.guilink.proto.SetMaster
import archx.guilink.proto.SetValue
import archx.guilink.proto.ShowRequest
import archx.guilink.proto.ShowRequest.Action
import archx.master.dmxlink.OutputLink
import dev.archx.schema.Showfile
import dev.archx.schema.copy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import patchbuilding.ExampleShow
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShowHostTest {
    /** Ein Ordner im Speicher. */
    private class Folder : ShowFolder {
        val shows = ConcurrentHashMap<String, Showfile>()
        val backups = ConcurrentHashMap<String, Showfile>()
        var broken: String? = null

        override fun names() = shows.keys.sorted()
        override fun open(name: String) = object : ShowStore {
            override fun load() = shows.getValue(name)
            override fun save(show: Showfile) { broken?.let { throw IOException(it) }; shows[name] = show }
            override fun backUp(show: Showfile) { backups[name] = show }
        }
        override fun create(name: String, show: Showfile): ShowStore {
            if (shows.putIfAbsent(name, show) != null) throw IOException("already exists")
            return open(name)
        }
    }

    private val example = ExampleShow().exampleShow()
    /** Dieselben Fixtures, aber das zweite in Universum 3. */
    private val moved = example.copy { name = "Moved"; patch[1] = patch[1].copy { universe = 3 } }
    private val folder = Folder().apply { shows["a"] = example; shows["b"] = moved }
    private val told = LinkedBlockingQueue<MasterToGui>()
    private val frames = LinkedBlockingQueue<Pair<Int, ByteArray>>()
    private val hosts = mutableListOf<ShowHost>()

    private fun host(name: String = "a", store: ShowStore? = this.folder.open("a"), folder: ShowFolder? = this.folder, show: Showfile = example) =
        ShowHost(show, store, name, folder, OutputLink { u, d -> frames += u to d }, told::add).also { hosts += it }

    @AfterEach
    fun cleanUp() = hosts.forEach { it.close() }

    private fun ShowHost.send(fill: GuiToMaster.Builder.() -> Unit) = onCommand(GuiToMaster.newBuilder().apply(fill).build())
    private fun ShowHost.red(patch: Int, value: Float) = send { setValue = SetValue.newBuilder().setPatchId(patch).setAttribute("Red").setValue(value).build() }
    private fun ShowHost.record() = send { recordCue = RecordCue.newBuilder().setCueListId(1).build() }

    private fun next(): MasterToGui = told.poll(3, TimeUnit.SECONDS) ?: error("Keine Nachricht")

    private fun ShowHost.request(action: Action, name: String, saveFirst: Boolean = false): String {
        send { showRequest = ShowRequest.newBuilder().setAction(action).setName(name).setSaveFirst(saveFirst).build() }
        val answer = generateSequence(::next).first { it.hasShowOpened() }.showOpened
        assertEquals(action, answer.action)
        if (answer.error.isEmpty()) assertEquals(name, answer.name)
        return answer.error
    }

    private fun ShowHost.list() = run {
        send { listShows = ListShows.getDefaultInstance() }
        generateSequence(::next).first { it.hasShowList() }.showList
    }

    @Test
    fun listsTheShowsAndTellsWhichOneIsOpen() {
        val h = host()
        val list = h.list()
        assertTrue(list.available)
        assertEquals(listOf("a", "b"), list.namesList)
        assertEquals("a", list.current)
        assertFalse(list.unsaved)
        h.red(1, 1f)
        h.record()
        assertTrue(h.list().unsaved)
        h.send { saveShow = SaveShow.getDefaultInstance() }
        assertEquals("", generateSequence(::next).first { it.hasShowSaved() }.showSaved.error)
        assertFalse(h.list().unsaved)
        assertEquals(1, folder.shows.getValue("a").cueListsCount)
    }

    @Test
    fun withoutAFolderNothingCanBeOpened() {
        val h = host(name = "", store = null, folder = null)
        assertFalse(h.list().available)
        assertContains(h.request(Action.OPEN, "b"), "Ordner")
    }

    @Test
    fun openingSendsTheAnswerFirstAndThenTheWholeNewState() {
        val h = host()
        h.send { showRequest = ShowRequest.newBuilder().setName("b").build() }
        assertTrue(next().hasShowOpened())
        assertEquals(listOf(1, 3), next().showView.fixturesList.map { it.universe })
        assertTrue(next().hasMasterState())
        val session = next().session
        assertEquals("Moved", session.showName)
        assertTrue(session.canSave)
        assertEquals("b", h.list().current)
    }

    @Test
    fun theOldShowGoesDarkAndTheMasterStays() {
        val h = host(name = "b", store = folder.open("b"), show = moved)
        h.send { setMaster = SetMaster.newBuilder().setGrandMaster(0.5f).build() }
        h.red(2, 1f)
        frames.clear()
        assertEquals("", h.request(Action.OPEN, "a"))
        val sent = generateSequence { frames.poll(200, TimeUnit.MILLISECONDS) }.toList()
        // Universum 3 (auf der Leitung 2) gibt es nicht mehr
        assertEquals(setOf(0, 2), sent.map { it.first }.toSet())
        assertTrue(sent.all { (_, data) -> data.all { it.toInt() == 0 } })
        val state = generateSequence { told.poll() }.first { it.hasMasterState() }.masterState
        assertEquals(0.5f, state.grandMaster)

        h.red(1, 1f)
        assertEquals(0, frames.poll(3, TimeUnit.SECONDS)?.first)
    }

    @Test
    fun aShowThatCannotBeUsedChangesNothing() {
        folder.shows["broken"] = example.copy { patch[0] = patch[0].copy { fixtureTypeId = 99 } }
        val h = host()
        h.red(1, 1f)
        frames.clear()
        assertTrue(h.request(Action.OPEN, "broken").isNotEmpty())
        assertContains(h.request(Action.OPEN, "../b"), "gibt es nicht")
        assertNull(frames.poll())
        assertEquals("a", h.list().current)
        assertEquals(1f, h.initialView().showView.fixturesList[0].attributesList.first { it.name == "Red" }.value)
    }

    @Test
    fun unsavedChangesAreSavedOnRequestAndOtherwiseBackedUp() {
        val h = host()
        h.red(1, 1f)
        h.record()
        assertEquals("", h.request(Action.OPEN, "b", saveFirst = true))
        assertEquals(1, folder.shows.getValue("a").cueListsCount)
        assertEquals("", h.request(Action.OPEN, "a"))
        h.red(1, 1f)   // Werte der GUI enden mit der alten Show
        h.send { recordCue = RecordCue.newBuilder().setCueListId(2).build() }
        assertEquals("", h.request(Action.OPEN, "b"))
        h.list()   // wartet, bis der Wechsel ganz fertig ist
        assertEquals(1, folder.shows.getValue("a").cueListsCount)
        assertEquals(2, folder.backups.getValue("a").cueListsCount)
    }

    @Test
    fun ifSavingFailsTheOldShowStaysOpen() {
        val h = host()
        h.record()
        folder.broken = "Platte voll"
        assertContains(h.request(Action.OPEN, "b", saveFirst = true), "Platte voll")
        assertEquals("a", h.list().current)
        val example = host(name = "", store = null)
        assertContains(example.request(Action.OPEN, "b", saveFirst = true), "Speichern unter")
    }

    @Test
    fun aNewShowIsEmptyAndHasAFile() {
        val h = host()
        assertEquals("", h.request(Action.NEW, "Sommerfest 2027"))
        assertEquals("Sommerfest 2027", folder.shows.getValue("Sommerfest 2027").name)
        val list = h.list()
        assertEquals("Sommerfest 2027", list.current)
        assertFalse(list.unsaved)
        assertEquals(0, h.initialView().showView.fixturesCount)
    }

    @Test
    fun saveAsContinuesTheRunningShowInANewFile() {
        val h = host(name = "", store = null)
        h.red(1, 1f)
        h.record()
        assertTrue(h.list().unsaved)
        assertEquals("", h.request(Action.SAVE_AS, "Kopie"))
        val copy = folder.shows.getValue("Kopie")
        assertEquals("Kopie" to 1, copy.name to copy.cueListsCount)
        assertEquals("Kopie", h.list().current)
        assertFalse(h.list().unsaved)
        // die Werte laufen weiter, und Speichern geht jetzt in die neue Datei
        assertEquals(1f, h.initialView().showView.fixturesList[0].attributesList.first { it.name == "Red" }.value)
        h.send { recordCue = RecordCue.newBuilder().setCueListId(2).build() }
        h.send { saveShow = SaveShow.getDefaultInstance() }
        assertEquals("", generateSequence(::next).first { it.hasShowSaved() }.showSaved.error)
        assertEquals("Kopie" to 2, folder.shows.getValue("Kopie").let { it.name to it.cueListsCount })
    }

    @Test
    fun newNamesNeverReplaceAShowOrLeaveTheFolder() {
        val h = host()
        for (name in listOf("A", "b", "", " x", "../x", "x/y", "a\\b", ".x", "x.", "x\n", "x".repeat(41))) {
            assertTrue(h.request(Action.NEW, name).isNotEmpty(), name)
            assertTrue(h.request(Action.SAVE_AS, name).isNotEmpty(), name)
        }
        assertEquals(setOf("a", "b"), folder.shows.keys)
        assertEquals(moved, folder.shows["b"])
    }

    @Test
    fun theLibraryIsOfferedAtOnceAndAfterEveryConnect() {
        val h = host()
        assertFalse(h.initialMessages().any { it.hasFixtureLibrary() })
        h.offer(usableTypes(example.fixtureTypesList))
        assertEquals(1, next().fixtureLibrary.typesCount)
        assertEquals("", h.request(Action.NEW, "Neu"))
        assertTrue(h.initialMessages().last().hasFixtureLibrary())
    }
}
