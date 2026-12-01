package archx.master.guilink

import archx.guilink.proto.MasterToGui
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * TCP-Server für die Verbindung der GUI (nur 127.0.0.1). Gegenstück zum GuiLinkClient in gui/.
 * Rahmenformat: [archx.master.dmxlink.FrameCodec] / [archx.master.dmxlink.FrameDecoder].
 *
 * Regeln (GuiLinkServerTest):
 *  - Lauscht NUR auf Loopback, nie auf allen Adressen. [port] 0 = das Betriebssystem wählt (für Tests).
 *  - [start] wirft IllegalStateException bei zweitem Start oder nach [close], java.io.IOException wenn
 *    der Port nicht gebunden werden kann. Danach sind [localPort] und [localAddress] gültig.
 *  - Höchstens EINE aktive Verbindung: eine neue ersetzt die alte (die alte wird geschlossen).
 *  - Direkt nach dem Verbinden wird `handler.initialView()` gesendet (ein Rahmen), danach jeder Befehl
 *    der GUI an `handler.onCommand` (Reihenfolge bleibt).
 *  - Nicht lesbare Befehle (GuiToMaster.parseFrom wirft) und Befehle ohne gesetztes oneof werden
 *    übersprungen, die Verbindung bleibt offen. Ein Framing-Fehler schließt NUR diese Verbindung.
 *  - Wirft der Handler, wird das abgefangen: die Verbindung bleibt offen.
 *  - Ein angefangener Rahmen einer abgebrochenen Verbindung wird verworfen (neuer FrameDecoder je Verbindung).
 *  - [send] schickt eine Nachricht an die aktive Verbindung; false, wenn keine besteht oder das Schreiben
 *    fehlschlägt. Schreiben nie gleichzeitig aus zwei Threads (Rahmen dürfen sich nicht vermischen).
 *  - [close] ist idempotent, kehrt zügig zurück (< 1 s, auch bei blockierten Reads/accept) und schließt alles.
 */
class GuiLinkServer(
    private val handler: GuiLinkHandler,
    private val port: Int = DEFAULT_GUI_PORT,
) : AutoCloseable {

    companion object {
        /** TODO: Standardport festlegen und in ADR 0008 aufschreiben (die GUI nimmt ihn als Vorgabe). */
        const val DEFAULT_GUI_PORT = 46100
    }

    // Vorschlag für den Zustand (anpassen, wenn du es anders löst):
    private val lock = Object()
    private var serverSocket: ServerSocket? = null
    @Volatile private var active: Socket? = null          // aktive Verbindung
    private val writeLock = Any()
    private var started = false
    private var closed = false

    val localPort: Int get() = TODO("GuiLinkServer.localPort")
    val localAddress: InetAddress get() = TODO("GuiLinkServer.localAddress")

    /** Zählt jede angenommene Verbindung. */
    @Volatile var connectionsAccepted: Int = 0
        private set

    fun start() {
        // TODO: Zustand prüfen; ServerSocket(port, backlog, InetAddress.getLoopbackAddress()) (reuseAddress);
        //       Accept-Thread (Daemon) starten, der accept() ausführt.
        TODO("GuiLinkServer.start")
    }

    fun send(message: MasterToGui): Boolean {
        // TODO: active lesen; unter writeLock FrameCodec.encode(message.toByteArray()) schreiben + flush;
        //       IOException -> false. Eine Show ohne Fixtures serialisiert zu 2 Bytes (0a 00), nie leer.
        TODO("GuiLinkServer.send")
    }

    override fun close() {
        // TODO: Idempotent, darf nicht werfen. closed = true, ServerSocket und aktive Verbindung schließen
        //       (weckt accept/read), Threads mit Zeitlimit joinen.
    }

    private fun acceptLoop() {
        // TODO: Schleife bis closed: accept(); alte Verbindung schließen (ersetzen); active setzen;
        //       connectionsAccepted++; Reader-Thread für die neue Verbindung starten.
    }

    private fun readLoop(socket: Socket) {
        // TODO: 1. initialView() senden (über denselben Schreibweg wie send; der Handler darf werfen).
        //       2. Lesen -> FrameDecoder.feed -> je Payload GuiToMaster.parseFrom (try/catch
        //          InvalidProtocolBufferException) -> msgCase == SET_VALUE? -> handler.onCommand (try/catch).
        //       3. read() == -1, IOException oder decoder.failed -> Verbindung beenden; active nur dann
        //          auf null setzen, wenn es noch DIESE Verbindung ist (sie kann ersetzt worden sein).
        // Falle: Nie unter einem Lock lesen oder den Handler aufrufen.
    }
}
