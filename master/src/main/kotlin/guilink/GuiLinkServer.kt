package archx.master.guilink

import archx.guilink.proto.GuiLink
import archx.guilink.proto.MasterToGui
import archx.master.dmxlink.FrameCodec
import archx.master.dmxlink.FrameDecoder
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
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
 *  - Direkt nach dem Verbinden wird `handler.initialMessages()` gesendet (die Sicht zuerst), danach jeder Befehl
 *    der GUI an `handler.onCommand` (Reihenfolge bleibt).
 *  - Nicht lesbare Befehle (GuiToMaster.parseFrom wirft) und Befehle ohne gesetztes oneof werden
 *    übersprungen, die Verbindung bleibt offen. Ein Framing-Fehler schließt NUR diese Verbindung.
 *  - Wirft der Handler, wird das abgefangen: die Verbindung bleibt offen.
 *  - Ein angefangener Rahmen einer abgebrochenen Verbindung wird verworfen (neuer FrameDecoder je Verbindung).
 *  - [send] schickt eine Nachricht an die aktive Verbindung; false, wenn keine besteht oder das Schreiben
 *    fehlschlägt. Eine zu große ShowView geht in mehreren Rahmen raus
 *    ([splitForLink]), alles andere Große in Stücken ([payloadsOf], zurück mit [CommandReader]). Schreiben nie gleichzeitig aus zwei Threads (Rahmen dürfen sich nicht vermischen).
 *  - [close] ist idempotent, kehrt zügig zurück (< 1 s, auch bei blockierten Reads/accept) und schließt alles.
 */
class GuiLinkServer(
    private val handler: GuiLinkHandler,
    private val port: Int = DEFAULT_GUI_PORT,
) : AutoCloseable {

    companion object {
        /** Standardport aus ADR 0008; die GUI nimmt ihn als Vorgabe. */
        const val DEFAULT_GUI_PORT = 46100

        /** Pause nach einem fehlgeschlagenen accept(), damit die Schleife nicht leerläuft. */
        private const val ACCEPT_RETRY_MS = 100L
    }

    private val lock = Object()
    private var serverSocket: ServerSocket? = null
    @Volatile private var active: Socket? = null          // aktive Verbindung
    private val writeLock = Any()
    private var started = false
    private var closed = false
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var clientThread: Thread? = null

    val localPort: Int get() = synchronized(lock){
        serverSocket?.localPort?: port
    }
    val localAddress: InetAddress get() = synchronized(lock){
        serverSocket?.inetAddress ?: InetAddress.getLoopbackAddress()
    }

    /** Zählt jede angenommene Verbindung. */
    @Volatile var connectionsAccepted: Int = 0
        private set

    fun start() {
        synchronized(lock){
            check(!started) { "Server already started" }
            check(!closed) { "Server already closed" }
            // Lädt die Beschreibung der Nachrichten. Sonst täte es der erste Vergleich zweier Nachrichten und hielte das Licht 200 ms auf.
            GuiLink.getDescriptor()

            val socket = ServerSocket()

            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(localAddress,localPort), 50)
            }catch (e: IOException) {
                runCatching { socket.close() }
                throw e
            }

            serverSocket = socket
            started = true

            acceptThread = Thread(::acceptLoop, "gui_link_server_accept").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun send(message: MasterToGui): Boolean = active?.let { sendToSocket(it, message) } ?: false

    override fun close() {
        val ss: ServerSocket?
        val clientSocket: Socket?
        val acceptT: Thread?
        val clientT: Thread?

        synchronized(lock) {
            if (closed) return
            closed = true

            ss = serverSocket
            clientSocket = active
            active = null

            acceptT = acceptThread
            clientT = clientThread
            lock.notifyAll()
        }

        // Außerhalb des Locks schließen, um Deadlocks zu vermeiden und blockierte accept()/read()-Aufrufe sofort zu wecken
        runCatching { ss?.close() }
        runCatching { clientSocket?.close() }

        acceptT?.interrupt()
        clientT?.interrupt()

        // Mit kurzem Zeitlimit (< 1 s laut KDoc!) auf das Ende der Threads warten
        runCatching { acceptT?.join(200) }
        runCatching { clientT?.join(200) }
    }

    private fun acceptLoop() {

        val socket = synchronized(lock){ serverSocket }
            ?:return

        while (!isClosed()){
            val client = try {
                socket.accept()
            }catch (_: IOException){
                // Geschlossen: Ende. Sonst vorübergehend (z. B. keine freien Datei-Handles): kurz warten, weiter annehmen.
                if (socket.isClosed) break
                try {
                    Thread.sleep(ACCEPT_RETRY_MS)
                }catch (_: InterruptedException){
                    break
                }
                continue
            }

            runCatching { client.tcpNoDelay = true }   // Einzelne Werte sofort senden, nicht sammeln (Nagle).

            val previousSocket: Socket?
            synchronized(lock){
                if (closed){
                    runCatching { client.close() }
                    break
                }
                previousSocket = active
                active = client
                connectionsAccepted++

                clientThread = Thread({readLoop(client)}, "gui_link_server_client").apply {
                    isDaemon = true
                    start()
                }
            }

            runCatching { previousSocket?.close() }
        }
    }

    private fun readLoop(socket: Socket) {
        // Nie unter einem Lock lesen oder den Handler aufrufen.
        val decoder = FrameDecoder()
        val commands = CommandReader()
        val buffer = ByteArray(4096)

        try {

            val init = try {
                handler.initialMessages()
            }catch (_: Throwable){
                emptyList()
            }
            for (message in init) sendToSocket(socket, message)

            val input = socket.getInputStream()
            while (!isClosed() && active === socket) {
                val bytesRead = input.read(buffer)
                if (bytesRead == -1)break

                val payloads = decoder.feed(buffer, 0, bytesRead)

                for (payload in payloads) {
                    val proto = commands.read(payload) ?: continue

                    try {
                        handler.onCommand(proto)
                    }catch (_: Throwable){

                    }
                }

                if (decoder.failed)break
            }
        }catch (_: IOException){

        }finally {
            val gone = synchronized(lock){
                (active === socket).also { if (it) active = null }
            }
            runCatching { socket.close() }
            if (gone) runCatching { handler.onDisconnected() }
        }
    }

    private fun sendToSocket(target: Socket, message: MasterToGui): Boolean {
        val frames = try {
            splitForLink(message).flatMap(::payloadsOf).map(FrameCodec::encode)
        } catch (_: IllegalArgumentException) {
            return false   // unvernünftig groß
        }
        return try {
            synchronized(writeLock) {
                if (active !== target || closed) return false
                val out = target.getOutputStream()
                for (frame in frames) out.write(frame)
                out.flush()
                true
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun isClosed(): Boolean = synchronized(lock) { closed }
}
