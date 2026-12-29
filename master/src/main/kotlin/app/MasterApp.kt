package archx.master.app

import archx.guilink.proto.GuiToMaster
import archx.master.dmxlink.DmxLinkClient
import archx.master.dmxlink.OutputLink
import archx.master.guilink.GuiLinkHandler
import archx.master.guilink.GuiLinkServer
import dev.archx.schema.FixtureType
import dev.archx.schema.Showfile
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** So oft pro Sekunde rechnen Übergänge weiter, passend zur Bildrate der DMX-Ausgabe. */
private const val FADE_RATE_HZ = 44

/** So oft pro Sekunde bekommt die GUI geänderte Werte. Mehr sieht niemand. */
private const val GUI_UPDATE_RATE_HZ = 30

/**
 * Der komplette Master (Phase 2) als Klasse, testbar ohne eigenen Prozess:
 *
 *   GUI <--TCP--> GuiLinkServer --> ShowHost --> GuiBridge --> ValueEngine
 *                                                    |
 *                                               OutputLink --> DmxLinkClient --TCP--> DMX-Submaster
 *
 * Wohin der Submaster sendet, geht an der Show vorbei: [OutputControl].
 *
 * Die erste Show kommt von außen. Mit einem [ShowStore] speichert und sichert der [ShowKeeper] sie, mit einem [ShowFolder]
 * kann die GUI andere öffnen und anlegen ([ShowHost]). Der Master liest und schreibt selbst keine Dateien.
 *
 * Regeln (MasterAppTest):
 *  - [start] richtet alles in dieser Reihenfolge ein und lässt bei einem Fehler NICHTS laufen:
 *      1. DmxLinkClient anlegen (noch nicht starten)
 *      2. ShowHost mit OutputLink darauf             (prüft die Show, wirft bei ungültiger Show)
 *      3. GuiLinkServer starten                     <- schlägt zuerst fehl, wenn der GUI-Port belegt ist
 *      4. host.publishAll() und danach DmxLinkClient.start()   (Standardwerte sofort ausgeben)
 *  - Danach laufen zwei Takte in eigenen Threads: Übergänge ([ShowHost.tick]) und Neuigkeiten für die GUI
 *    ([ShowHost.sendUpdates]). Getrennt, weil eine GUI, die nicht liest, nur den zweiten aufhalten darf.
 *  - Zweiter [start] oder Start nach [close]: IllegalStateException.
 *  - [close] ist idempotent, kehrt zügig zurück, schließt GUI-Server und DMX-Client (in dieser Reihenfolge).
 */
class MasterApp(
    private val config: MasterConfig,
    private val show: Showfile,
    private val store: ShowStore? = null,
    /** Name von [show] in [folder], leer = sie liegt nicht dort. */
    private val showName: String = "",
    private val folder: ShowFolder? = null,
    /** Liest zusätzliche Gerätetypen. Läuft nach dem Start im Hintergrund, bis dahin geht alles andere schon. */
    private val readLibrary: (() -> List<FixtureType>)? = null,
) : AutoCloseable {

    private var dmxClient: DmxLinkClient? = null
    private var host: ShowHost? = null
    private var guiServer: GuiLinkServer? = null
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
        var localHost: ShowHost? = null
        var localTimers = emptyList<ScheduledExecutorService>()

        try {

            lateinit var client: DmxLinkClient
            val output = OutputControl { client.request(it) }
            client = DmxLinkClient(port = config.dmxPort, host = config.dmxHost, onMessage = output::onMessage, onConnection = output::onConnection)
            localDmx = client
            localHost = ShowHost(show, store, showName, folder, OutputLink { universe, data -> client.sendFrame(universe, data) },
                tell = { message -> localGui?.send(message) })

            localGui = GuiLinkServer(Commands(localHost, output), config.guiPort).apply { start() }

            localHost.publishAll()
            localDmx.start()

            val running = localHost
            val gui = localGui
            localTimers = listOf(
                repeating("master_fades", FADE_RATE_HZ) { running.tick() },
                repeating("master_gui_updates", GUI_UPDATE_RATE_HZ) { running.sendUpdates(); output.takeUpdate()?.let(gui::send) },
            )

            readLibrary?.let { read ->
                thread(isDaemon = true, name = "master_library") {
                    runCatching { running.offer(read()) }.onFailure { System.err.println("Keine Gerätebibliothek: ${it.message ?: it}") }
                }
            }

            val cleanUp = synchronized(lock){
                if (closed){
                    true
                }
                else{
                    host = localHost
                    dmxClient = localDmx
                    guiServer = localGui
                    timers = localTimers
                    false
                }
            }

            if (cleanUp){
                localTimers.forEach { it.shutdownNow() }
                runCatching { localGui?.close() }
                runCatching { localHost.close() }
                runCatching { localDmx?.close() }
            }

        }catch (t: Throwable){
            localTimers.forEach { it.shutdownNow() }
            runCatching { localGui?.close() }
            runCatching { localHost?.close() }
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
        val hostToClose: ShowHost?
        val timersToStop: List<ScheduledExecutorService>

        synchronized(lock){
            if (closed) return

            closed = true

            guiToClose = guiServer
            dmxToClose = dmxClient
            hostToClose = host
            timersToStop = timers

            guiServer = null
            dmxClient = null
            host = null
        }

        timersToStop.forEach { it.shutdownNow() }
        runCatching { guiToClose?.close() }
        runCatching { hostToClose?.close() }   // erst wenn keine Befehle mehr kommen
        runCatching { dmxToClose?.close() }
    }

    /** Alles geht an die Show, nur die DMX-Ausgabe gehört zu keiner. */
    private class Commands(private val host: ShowHost, private val output: OutputControl) : GuiLinkHandler by host {
        override fun initialMessages() = host.initialMessages() + output.state()
        override fun onCommand(command: GuiToMaster) = if (command.hasSetOutput()) output.change(command.setOutput) else host.onCommand(command)
    }

    /** Ruft [action] regelmäßig in einem eigenen Daemon-Thread auf. Ein Fehler beendet nur diesen einen Durchlauf. */
    private fun repeating(name: String, rateHz: Int, action: () -> Unit): ScheduledExecutorService {
        val executor = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, name).apply { isDaemon = true } }
        val periodNanos = 1_000_000_000L / rateHz
        executor.scheduleAtFixedRate({ runCatching(action) }, periodNanos, periodNanos, TimeUnit.NANOSECONDS)
        return executor
    }
}
