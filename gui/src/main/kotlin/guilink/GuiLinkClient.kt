package archx.gui.guilink

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.collections.emptyList

/**
 * Verbindung der GUI zum Master (TCP 127.0.0.1, Rahmenformat siehe [FrameCodec]).
 * Gegenstück zum DmxLinkClient aus master/ (gleiche Bauweise), aber in BEIDE Richtungen.
 *
 * Regeln (jede wird von GuiLinkClientTest geprüft):
 *  - [sendCommand] blockiert nie auf dem Netzwerk. Es gibt true zurück, wenn der Befehl zum
 *    Senden vorgemerkt wurde, und false, solange keine Verbindung steht. Befehle ohne Verbindung
 *    werden VERWORFEN (der Master ist die Wahrheit; nach dem Verbinden schickt er eine ShowView).
 *  - Gleiche Regler (patchId + cell + attribute) werden zusammengefasst: pro Regler zählt nur der neueste
 *    Wert, auch bei allem anderen, das einen Stand beschreibt (Master, ganze Cuelisten). Was etwas auslöst
 *    (Go, Speichern, Patch ändern), geht einzeln raus, und nichts Späteres überholt es. Kein unbegrenzt wachsender Puffer, auch wenn der Master nicht liest.
 *  - Der Netzwerk-Thread verbindet sich selbst und wieder neu, mit [reconnectDelayMs] Pause
 *    zwischen den Versuchen (kein Busy-Loop; die Pause läuft auch bei vielen sendCommand-Aufrufen
 *    voll ab).
 *  - Eingehende Rahmen werden mit [FrameDecoder] zusammengesetzt und mit [parse] gelesen.
 *    Nicht lesbare Nachrichten (parse == null) werden übersprungen, die Verbindung bleibt offen.
 *    Ein Fehler im Framing beendet die Verbindung (danach Wiederverbinden).
 *  - [listener]: onConnected() nach dem Verbinden, onDisconnected() einmal pro verlorener
 *    Verbindung (nur wenn onConnected() vorher kam), onEvent() je Nachricht in Ankunftsreihenfolge.
 *    Wirft der Listener, wird das abgefangen und der Thread läuft weiter. Nach [close] kommen keine
 *    Aufrufe mehr.
 *  - Ein geschlossener Master wird auch im Leerlauf bemerkt (Lesen vom Socket).
 *  - [close] ist idempotent, kehrt zügig zurück (auch beim Verbinden/Warten), schließt den Socket.
 *
 * @param serialize / parse austauschbar, damit Tests ohne Protobuf laufen.
 */
class GuiLinkClient(
    private val port: Int,
    private val listener: GuiLinkListener,
    private val host: String = "127.0.0.1",
    private val serialize: (GuiCommand) -> ByteArray = GuiProto::serialize,
    private val parse: (ByteArray) -> MasterEvent? = ShowViewAssembler()::parse,
    private val reconnectDelayMs: Long = 500,
) : AutoCloseable {

    // Vorschlag für den Zustand (anpassen, wenn du es anders löst):
    private val lock = Object()
    private val pending = LinkedHashMap<Pair<Int, Any>, GuiCommand>()  // neuester Befehl je Regler
    private var writing = false  // herausgenommen, aber noch nicht geschrieben
    private var stretch = 0  // zählt die Auslöser, zusammengefasst wird nur dazwischen
    private var started = false
    private var closed = false
    @Volatile private var connected = false
    @Volatile private var socket: Socket? = null
    @Volatile private var worker: Thread? = null

    /** true, solange eine TCP-Verbindung steht (best effort). */
    val isConnected: Boolean get() = connected

    /** @throws IllegalStateException wenn schon gestartet oder geschlossen. */
    fun start() {
        // TODO: Zustand unter lock prüfen und started = true setzen, Daemon-Thread für run() starten.
        synchronized(lock) {
            check(!started) { "Already started" }
            check(!closed) { "Already closed" }

            started = true

            worker = Thread(::run).apply {
                isDaemon = true
                start()
            }
        }
    }

    /**
     * Merkt den Befehl zum Senden (neuester je Regler) und weckt den Sende-Thread.
     * @return false, wenn nicht verbunden (Befehl verworfen).
     * @throws IllegalStateException nach [close].
     */
    fun sendCommand(command: GuiCommand): Boolean {
        // TODO: unter lock: closed -> ISE; !connected -> return false; sonst in pending ablegen
        //       (gleicher Schlüssel ersetzt den alten Eintrag), lock.notifyAll(), return true.

        synchronized(lock) {
            check(!closed) { "Already closed" }

            if(!connected) {
                return false
            }

            val key = subjectOf(command)
            if (key == null) {
                pending[Pair(++stretch, command)] = command
                stretch++
            } else pending[Pair(stretch, key)] = command

            lock.notifyAll()
            return true
        }


    }

    /** Wovon der Befehl den Stand beschreibt. null = er löst etwas aus. */
    private fun subjectOf(command: GuiCommand): Any? = when (command) {
        is GuiCommand.SetValue -> Triple(command.patchId, command.cell, command.attribute)
        is GuiCommand.ReleaseValue -> Triple(command.patchId, command.cell, command.attribute)
        is GuiCommand.PutCueList -> "list" to command.list.id
        is GuiCommand.DeleteCueList -> "list" to command.list
        is GuiCommand.SetListLevel -> "level" to command.list
        is GuiCommand.SetMaster, is GuiCommand.SetGroupMasters, is GuiCommand.Highlight, is GuiCommand.SetTempo, is GuiCommand.SetConsoleData, is GuiCommand.SetOutput -> command::class
        is GuiCommand.Play, is GuiCommand.SetPatch, GuiCommand.SaveShow, GuiCommand.ListShows, is GuiCommand.ShowRequest -> null
    }

    /** Wartet höchstens [timeoutMs], bis alles Gemerkte geschrieben ist. Für das Beenden, [close] verwirft den Rest. */
    fun flush(timeoutMs: Long) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        synchronized(lock) {
            while (connected && !closed && (pending.isNotEmpty() || writing)) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) return
                lock.wait(left)
            }
        }
    }

    override fun close() {
        // TODO: Idempotent, darf nicht werfen. closed = true, socket?.close() (weckt blockierte
        //       Reads/Writes/connect), lock.notifyAll(), Thread mit Zeitlimit joinen (z. B. 2 s).

        synchronized(lock) {
            if (closed) {
                return
            }
            closed = true
            lock.notifyAll()
        }
        runCatching { socket?.close() }
        worker?.join(2000)
    }

    private fun run() {
        // TODO: Schleife bis closed, pro Durchlauf EIN neues Socket (nach close() nicht wiederverwendbar):
        //   1. connect (Timeout!), socket-Feld setzen, connected = true, listener.onConnected().
        //   2. Reader-Thread: liest Bytes -> FrameDecoder.feed -> parse -> listener.onEvent
        //      (try/catch um den Listener!). read() == -1 oder IOException: Verbindung beenden.
        //      decoder.failed: Verbindung beenden.
        //   3. Writer-Schleife (dieser Thread): auf pending warten (lock.wait), Befehle unter
        //      lock herausnehmen, AUSSERHALB des locks serialisieren und schreiben (ein write je
        //      Rahmen: FrameCodec.encode(serialize(cmd)), flush).
        //   4. Verbindung weg -> connected = false, pending leeren, listener.onDisconnected()
        //      (nur wenn onConnected kam und nicht closed), Socket schließen.
        //   5. Pause bis zum Zeitpunkt (deadline), nicht bis zum nächsten notifyAll:
        //      sendCommand weckt sonst jedes Mal die Wartezeit auf (siehe DmxLinkClient.waitReconnectDelay).
        // Falle: nie unter dem lock schreiben, lesen oder den Listener aufrufen.

        while(!isClosed()){
            val s = Socket();
            var wasConnected = false

            try {

                synchronized(lock) {

                    if(closed) {
                        s.close();
                        return;
                    }
                    socket = s
                }

                s.connect(InetSocketAddress(host, port), 5000)
                // sonst wartet ein Go hinter einem anderen Befehl bis zu 200 ms auf dessen Bestätigung
                s.tcpNoDelay = true

                synchronized(lock) {
                    if(closed) {
                        s.close();
                        return;
                    }

                    connected = true
                }

                wasConnected = true

                try {
                    listener.onConnected()
                }catch (_: Throwable) {}

                val peerGone = AtomicBoolean(false)
                startReaderThreads(s, peerGone)

                val out = s.getOutputStream()
                while (!isClosed() && !peerGone.get()){
                    val batch: List<GuiCommand> = synchronized(lock){
                      while (!closed && !peerGone.get() && pending.isEmpty()){
                          lock.wait()
                      }
                        if (closed|| peerGone.get()){
                            emptyList()
                        }
                        else{
                            pending.values.toList().also { pending.clear(); writing = true }
                        }

                    }

                    if (!batch.isEmpty()){
                        for (cmd in batch){
                            for (part in GuiProto.split(serialize(cmd))) out.write(FrameCodec.encode(part))
                        }
                        out.flush()
                        synchronized(lock) { writing = false; lock.notifyAll() }
                    }
                }
            }catch (_: IOException){}
            finally {

                val notifyDisconect: Boolean
                synchronized(lock) {
                    connected = false
                    socket = null
                    pending.clear()
                    writing = false
                    lock.notifyAll()
                    notifyDisconect = wasConnected  && !closed
                }

                try {
                    s.close()
                }catch (_: IOException){}

                if (notifyDisconect) {
                    try {
                        listener.onDisconnected()
                    }catch (_: Throwable){}
                }
            }

            if (!isClosed()){
                waitReconnectDelay()
            }

        }

    }

    private fun isClosed(): Boolean = synchronized(lock) { closed }

    private fun waitReconnectDelay() {
        val deadline = System.nanoTime() + reconnectDelayMs * 1_000_000
        synchronized(lock) {
            while (!closed) {
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000
                if (remainingMs <= 0) break
                lock.wait(remainingMs)
            }
        }
    }

    private fun startReaderThreads(s: Socket, peerGone: AtomicBoolean) {
        thread(isDaemon = true, name = "gui-link-reader") {
            val decoder = FrameDecoder()
            val buffer = ByteArray(4096)
            try {
                val input = s.getInputStream()
                while(!isClosed() && !peerGone.get()) {
                    val bytesRead = input.read(buffer)
                    if (bytesRead == -1) break

                    val payloads = decoder.feed(buffer, 0, bytesRead)

                    for (payload in payloads) {
                        val event = parse(payload)?: continue
                        try {
                            listener.onEvent(event)
                        }catch (_: Throwable) {}
                    }
                    if (decoder.failed) break
                }
            }catch (_: IOException){}
            finally {
                peerGone.set(true)
                synchronized(lock) { lock.notifyAll() }
            }
        }
    }
}
