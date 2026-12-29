package archx.master.app

import archx.master.dmxlink.DmxLinkClient
import archx.master.dmxlink.OutputLink
import archx.master.guilink.GuiBridge
import archx.master.guilink.GuiLinkServer
import dev.archx.master.ValueEngine
import dev.archx.schema.Showfile
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Der komplette Master (Phase 2) als Klasse, testbar ohne eigenen Prozess:
 *
 *   GUI <--TCP--> GuiLinkServer --> GuiBridge --> ValueEngine
 *                                       |
 *                                  OutputLink --> DmxLinkClient --TCP--> DMX-Submaster
 *
 * Die Show kommt von außen (Phase 2: eingebaute Beispielshow; Phase 8: der Savefile-Interpreter in Rust
 * lädt/speichert Showfiles, der Master liest selbst keine Dateien).
 *
 * Regeln (MasterAppTest):
 *  - [start] richtet alles in dieser Reihenfolge ein und lässt bei einem Fehler NICHTS laufen:
 *      1. ValueEngine(show) + engine.load()        (prüft die Show, wirft bei ungültiger Show)
 *      2. DmxLinkClient anlegen (noch nicht starten) und GuiBridge mit OutputLink darauf
 *      3. GuiLinkServer starten                     <- schlägt zuerst fehl, wenn der GUI-Port belegt ist
 *      4. bridge.publishAll() und danach DmxLinkClient.start()   (Standardwerte sofort ausgeben)
 *  - Zweiter [start] oder Start nach [close]: IllegalStateException.
 *  - [close] ist idempotent, kehrt zügig zurück, schließt GUI-Server und DMX-Client (in dieser Reihenfolge).
 */
class MasterApp(
    private val config: MasterConfig,
    private val show: Showfile,
) : AutoCloseable {

    private var engine: ValueEngine? = null
    private var dmxClient: DmxLinkClient? = null
    private var bridge: GuiBridge? = null
    private var guiServer: GuiLinkServer? = null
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

        try {

            val localEngine = ValueEngine(show).apply { load() }

            localDmx = DmxLinkClient(port = config.dmxPort, host = config.dmxHost)
            val localBridge = GuiBridge(localEngine, OutputLink { universe, data -> localDmx.sendFrame(universe, data) })

            localGui = GuiLinkServer(localBridge, config.guiPort).apply { start() }

            localBridge.publishAll()
            localDmx.start()

            val cleanUp = synchronized(lock){
                if (closed){
                    true
                }
                else{
                    engine = localEngine
                    bridge = localBridge
                    dmxClient = localDmx
                    guiServer = localGui
                    false
                }
            }

            if (cleanUp){
                runCatching { localGui?.close() }
                runCatching { localDmx?.close() }
            }

        }catch (t: Throwable){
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

        synchronized(lock){
            if (closed) return

            closed = true

            guiToClose = guiServer
            dmxToClose = dmxClient

            guiServer = null
            dmxClient = null
            bridge = null
            engine = null
        }

        runCatching { guiToClose?.close() }
        runCatching { dmxToClose?.close() }
        
    }
}
