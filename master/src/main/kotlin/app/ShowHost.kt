package archx.master.app

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowList
import archx.guilink.proto.ShowOpened
import archx.guilink.proto.ShowRequest
import archx.guilink.proto.ShowSaved
import archx.master.dmxlink.OutputLink
import archx.master.guilink.GuiBridge
import archx.master.guilink.GuiLinkHandler
import archx.master.guilink.libraryMessage
import archx.master.guilink.linkUniverseOf
import dev.archx.master.ValueEngine
import dev.archx.schema.FixtureType
import dev.archx.schema.Showfile
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Hält die laufende Show und wechselt sie, ohne dass GUI oder DMX-Ausgabe getrennt werden.
 *
 * Regeln (ShowHostTest):
 *  - Eine neue Show wird erst ganz geladen und geprüft. Geht dabei etwas schief, läuft die alte unverändert weiter.
 *  - Beim Wechsel enden alle Wiedergaben. Grand Master und Blackout bleiben, wie sie sind: niemand soll im Dunkeln
 *    stehen oder geblendet werden, weil jemand eine Datei öffnet.
 *  - Universen, die nur die alte Show benutzt, bekommen einmal Nullen. Danach sendet die alte Show nichts mehr.
 *  - Nach OPEN und NEW bekommt die GUI zuerst ShowOpened und dann den ganzen Stand, nichts von der alten Show danach.
 *  - Dateiarbeit läuft in einem eigenen Thread, Befehle und Übergänge warten nie darauf.
 *  - Ungespeicherte Änderungen der alten Show landen beim Wechsel noch in den Sicherungen.
 *
 * @param store Datei der ersten Show, null = sie hat keine.
 * @param name ihr Name in [folder], leer = sie liegt nicht dort.
 * @param tell schickt eine Nachricht an die GUI.
 */
class ShowHost(
    show: Showfile,
    store: ShowStore?,
    name: String,
    private val folder: ShowFolder?,
    private val output: OutputLink,
    private val tell: (MasterToGui) -> Unit,
) : GuiLinkHandler, AutoCloseable {

    /** Wohin eine Show gespeichert wird. */
    private class Place(val name: String, val keeper: ShowKeeper)

    private inner class OpenShow(show: Showfile, store: ShowStore?, name: String) {
        private val gate = Any()
        private var muted = false
        val engine = ValueEngine(show).apply { load() }
        val bridge: GuiBridge = GuiBridge(engine, OutputLink { universe, data -> synchronized(gate) { if (!muted) output.sendFrame(universe, data) } },
            canSave = { place != null }, requestSave = { place?.keeper?.requestSave() ?: false },
            library = { library })
        @Volatile var place: Place? = store?.let { placeIn(it, name) }

        val unsaved: Boolean get() = place?.keeper?.unsaved ?: (bridge.showRevision != 0L)

        fun placeIn(store: ShowStore, name: String, saved: Long = bridge.showRevision) = Place(name, ShowKeeper(
            store, show = bridge::currentShow, revision = { bridge.showRevision }, onSaved = { tell(showSaved(it)) }, saved = saved,
        ))

        /** Danach kommt von dieser Show nichts mehr bei den Lampen an. */
        fun mute() = synchronized(gate) { muted = true }
    }

    private val telling = Any()     // hält die Reihenfolge der Nachrichten an die GUI beim Wechsel
    private val files = Executors.newSingleThreadExecutor { task -> Thread(task, "master_shows").apply { isDaemon = true } }
    @Volatile private var library = emptyList<FixtureType>()
    @Volatile private var current = OpenShow(show, store, name)

    /** Ab jetzt lassen sich auch diese Typen patchen. */
    fun offer(types: List<FixtureType>) = synchronized(telling) {
        library = types
        tell(libraryMessage(types))
    }

    fun publishAll() = current.bridge.publishAll()

    fun tick() = current.bridge.tick()

    fun sendUpdates() = synchronized(telling) { current.bridge.takeUpdates().forEach(tell) }

    override fun initialView(): MasterToGui = current.bridge.initialView()

    override fun initialMessages(): List<MasterToGui> = current.bridge.initialMessages()

    override fun onDisconnected() = current.bridge.onDisconnected()

    override fun onCommand(command: GuiToMaster) {
        when (command.msgCase) {
            GuiToMaster.MsgCase.LIST_SHOWS -> later { tell(showList()) }
            GuiToMaster.MsgCase.SHOW_REQUEST -> later { answer(command.showRequest) }
            else -> current.bridge.onCommand(command)
        }
    }

    private fun later(work: () -> Unit) {
        try {
            files.execute { runCatching(work) }
        } catch (_: RejectedExecutionException) {
            // Der Master wird gerade beendet.
        }
    }

    private fun showList(): MasterToGui {
        val list = ShowList.newBuilder().setCurrent(current.place?.name.orEmpty()).setUnsaved(current.unsaved)
        val names = folder?.let { runCatching(it::names).onFailure { e -> System.err.println("Shows nicht lesbar: ${e.message}") }.getOrNull() }
        if (names != null) list.setAvailable(true).addAllNames(names)
        return MasterToGui.newBuilder().setShowList(list).build()
    }

    private fun answer(request: ShowRequest) {
        try {
            carryOut(request)
        } catch (e: Exception) {
            tell(showOpened(request.action, error = e.message ?: e.toString()))
        }
    }

    /** @throws Exception mit einer Meldung für den Benutzer; dann läuft die bisherige Show weiter. */
    private fun carryOut(request: ShowRequest) {
        val folder = folder ?: throw IOException("Der Master kennt keinen Ordner für Shows")
        val name = request.name
        val names = folder.names()
        if (request.action == ShowRequest.Action.OPEN) {
            // Nur Namen aus dem Ordner: so führt keiner woandershin.
            if (name !in names) throw IOException("„$name“ gibt es nicht")
        } else {
            showNameError(name)?.let { throw IOException(it) }
            if (names.any { it.equals(name, ignoreCase = true) }) throw IOException("„$name“ gibt es schon")
        }
        if (request.saveFirst && request.action != ShowRequest.Action.SAVE_AS) {
            val place = current.place ?: throw IOException("Die laufende Show hat noch keine Datei, bitte zuerst „Speichern unter“")
            place.keeper.saveNow()?.let { throw IOException("Die laufende Show ließ sich nicht speichern: $it") }
        }
        when (request.action) {
            ShowRequest.Action.OPEN -> {
                val store = folder.open(name)
                switchTo(OpenShow(store.load(), store, name), request.action)
            }
            ShowRequest.Action.NEW -> {
                val show = Showfile.newBuilder().setName(name).setNextPatchId(1).build()
                switchTo(OpenShow(show, folder.create(name, show), name), request.action)
            }
            ShowRequest.Action.SAVE_AS -> saveAs(folder, name)
            else -> throw IOException("Das kann dieser Master nicht")
        }
    }

    private fun saveAs(folder: ShowFolder, name: String) {
        val show = current
        // Zuerst die Nummer: kommt währenddessen eine Änderung, gilt sie als ungespeichert.
        val revision = show.bridge.showRevision
        val store = folder.create(name, show.bridge.currentShow().toBuilder().setName(name).build())
        val before = show.place
        show.bridge.rename(name)
        show.place = show.placeIn(store, name, saved = revision)
        tell(showOpened(ShowRequest.Action.SAVE_AS, name))
        before?.keeper?.close()
    }

    private fun switchTo(next: OpenShow, action: ShowRequest.Action) {
        val old = current
        synchronized(telling) {
            next.engine.grandMaster = old.engine.grandMaster
            next.engine.blackout = old.engine.blackout
            old.mute()
            // Wo nichts mehr steht, bliebe sonst das letzte Bild stehen.
            (old.bridge.usedUniverses() - next.bridge.usedUniverses()).forEach { output.sendFrame(linkUniverseOf(it), DARK) }
            current = next
            next.bridge.publishAll()
            tell(showOpened(action, next.place?.name.orEmpty()))
            next.bridge.initialMessages().forEach(tell)
        }
        old.place?.keeper?.close()
    }

    /** Sichert noch, was offen ist. Erst aufrufen, wenn keine Befehle mehr kommen. */
    override fun close() {
        files.shutdown()
        runCatching { files.awaitTermination(3, TimeUnit.SECONDS) }
        current.place?.keeper?.close()
    }

    private fun showSaved(error: String?): MasterToGui =
        MasterToGui.newBuilder().setShowSaved(ShowSaved.newBuilder().setError(error.orEmpty())).build()

    private fun showOpened(action: ShowRequest.Action, name: String = "", error: String = ""): MasterToGui =
        MasterToGui.newBuilder().setShowOpened(ShowOpened.newBuilder().setAction(action).setName(name).setError(error)).build()

    private companion object {
        val DARK = ByteArray(512)
    }
}
