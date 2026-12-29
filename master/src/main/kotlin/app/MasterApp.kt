package archx.master.app

import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowSaved
import archx.master.dmxlink.DmxLinkClient
import archx.master.dmxlink.OutputLink
import archx.master.guilink.GuiBridge
import archx.master.guilink.GuiLinkServer
import dev.archx.master.ValueEngine
import dev.archx.schema.Showfile
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** So oft pro Sekunde rechnen Übergänge weiter, passend zur Bildrate der DMX-Ausgabe. */
private const val FADE_RATE_HZ = 44

/** So oft pro Sekunde bekommt die GUI geänderte Werte. Mehr sieht niemand. */
private const val GUI_UPDATE_RATE_HZ = 20

/**
 * Der komplette Master (Phase 2) als Klasse, testbar ohne eigenen Prozess:
 *
 *   GUI <--TCP--> GuiLinkServer --> GuiBridge --> ValueEngine
 *                                       |
 *                                  OutputLink --> DmxLinkClient --TCP--> DMX-Submaster
 *
 * Die Show kommt von außen. Mit einem [ShowStore] speichert und sichert der [ShowKeeper] sie; der Master liest und
 * schreibt selbst keine Dateien.
 *
 * Regeln (MasterAppTest):
 *  - [start] richtet alles in dieser Reihenfolge ein und lässt bei einem Fehler NICHTS laufen:
 *      1. ValueEngine(show) + engine.load()        (prüft die Show, wirft bei ungültiger Show)
 *      2. DmxLinkClient anlegen (noch nicht starten) und GuiBridge mit OutputLink darauf
 *      3. GuiLinkServer starten                     <- schlägt zuerst fehl, wenn der GUI-Port belegt ist
 *      4. bridge.publishAll() und danach DmxLinkClient.start()   (Standardwerte sofort ausgeben)
 *  - Danach laufen zwei Takte in eigenen Threads: Übergänge ([GuiBridge.tick]) und Neuigkeiten für die GUI
 *    ([GuiBridge.takeUpdates]). Getrennt, weil eine GUI, die nicht liest, nur den zweiten aufhalten darf.
 *  - Zweiter [start] oder Start nach [close]: IllegalStateException.
 *  - [close] ist idempotent, kehrt zügig zurück, schließt GUI-Server und DMX-Client (in dieser Reihenfolge).
 */
class MasterApp(
    private val config: MasterConfig,
    private val show: Showfile,
    private val store: ShowStore? = null,
) : AutoCloseable {

    private var engine: ValueEngine? = null
    private var dmxClient: DmxLinkClient? = null
    private var bridge: GuiBridge? = null
    private var guiServer: GuiLinkServer? = null
    @Volatile private var showKeeper: ShowKeeper? = null   // nur mit ShowStore
    private var timers: List<ScheduledExecutorService> = emptyList()
    private val lock = Any()

    private var started = false
    private var closed = false
    /** Der tatsächlich gebundene GUI-Port (nach [start]; bei guiPort = 0 der vom System gewählte). */
    val guiPort: Int get() = synchronized(lock){
        check(started && !closed){"Master not running"}
        guiServer!!.localPort
    }

    /** @throws IllegalStateException bei zweitem Start/nach close, java.io.IOException wenn der GUI-Port nicht bindbar ist. */
    fun start() {
        synchronized(lock){
            check(!started && !closed){"Master already started"}
            started = true
        }

        var localDmx: DmxLinkClient? = null
        var localGui: GuiLinkServer? = null
        var localTimers = emptyList<ScheduledExecutorService>()

        try {

            val localEngine = ValueEngine(show).apply { load() }

            localDmx = DmxLinkClient(port = config.dmxPort, host = config.dmxHost)
            val localBridge = GuiBridge(localEngine, OutputLink { universe, data -> localDmx.sendFrame(universe, data) },
                canSave = store != null, requestSave = { showKeeper?.requestSave() ?: false })

            localGui = GuiLinkServer(localBridge, config.guiPort).apply { start() }

            localBridge.publishAll()
            localDmx.start()

            val gui = localGui
            localTimers = listOf(
                repeating("master_fades", FADE_RATE_HZ) { localBridge.tick() },
                repeating("master_gui_updates", GUI_UPDATE_RATE_HZ) { localBridge.takeUpdates().forEach(gui::send) },
            )

            val keeper = store?.let {
                ShowKeeper(it, show = localBridge::currentShow, revision = { localBridge.showRevision }, onSaved = { error -> gui.send(showSaved(error)) })
            }

            val cleanUp = synchronized(lock){
                if (closed){
                    true
                }
                else{
                    engine = localEngine
                    bridge = localBridge
                    dmxClient = localDmx
                    guiServer = localGui
                    timers = localTimers
                    showKeeper = keeper
                    false
                }
            }

            if (cleanUp){
                keeper?.close()
                localTimers.forEach { it.shutdownNow() }
                runCatching { localGui?.close() }
                runCatching { localDmx?.close() }
            }

        }catch (t: Throwable){
            localTimers.forEach { it.shutdownNow() }
            runCatching { localGui?.close() }
            runCatching { localDmx?.close() }

            synchronized(lock){
                started = false
            }

            throw t
        }
    }

    override fun close() {
        val guiToClose: GuiLinkServer?
        val dmxToClose: DmxLinkClient?
        val timersToStop: List<ScheduledExecutorService>

        synchronized(lock){
            if (closed) return

            closed = true

            guiToClose = guiServer
            dmxToClose = dmxClient
            timersToStop = timers

            guiServer = null
            dmxClient = null
            bridge = null
            engine = null
        }

        timersToStop.forEach { it.shutdownNow() }
        runCatching { guiToClose?.close() }
        runCatching { showKeeper?.close() }   // erst wenn keine Befehle mehr kommen
        runCatching { dmxToClose?.close() }
    }

    private fun showSaved(error: String?): MasterToGui =
        MasterToGui.newBuilder().setShowSaved(ShowSaved.newBuilder().setError(error.orEmpty())).build()

    /** Ruft [action] regelmäßig in einem eigenen Daemon-Thread auf. Ein Fehler beendet nur diesen einen Durchlauf. */
    private fun repeating(name: String, rateHz: Int, action: () -> Unit): ScheduledExecutorService {
        val executor = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, name).apply { isDaemon = true } }
        val periodNanos = 1_000_000_000L / rateHz
        executor.scheduleAtFixedRate({ runCatching(action) }, periodNanos, periodNanos, TimeUnit.NANOSECONDS)
        return executor
    }
}
