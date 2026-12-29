// Maintains and streams the latest DMX frames from the master to the submaster.

package archx.master.dmxlink

import archx.master.dmxlink.DmxFrameProto.MAX_UNIVERSE
import archx.master.dmxlink.DmxFrameProto.UNIVERSE_SIZE
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.TreeMap
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Sends DMX frames from the master to the DMX submaster over TCP.
 *
 * [sendFrame] validates and copies the data, stores only the latest frame per
 * universe, and wakes the sender thread without blocking on network I/O.
 * The sender reconnects with a [reconnectDelayMs] pause between attempts to
 * avoid a busy loop. After every connection, it sends all stored frames in
 * ascending universe order, then sends only changed frames in that order.
 * Peer closure is detected even while idle so the complete state can be
 * restored after a submaster restart. [close] is idempotent and closes the
 * socket promptly, including while connecting or waiting.
 *
 * The submaster answers with messages of its own, in the same framing ([onMessage]).
 *
 * Wire format: [FrameCodec.encode] applied to `serializer(universe, data)`.
 *
 * @param serializer injectable so tests can run without Protobuf.
 */
class DmxLinkClient(
    private val port: Int,
    private val host: String = "127.0.0.1",
    private val serializer: (universe: Int, data: ByteArray) -> ByteArray = DmxFrameProto::serialize,
    private val reconnectDelayMs: Long = 500,
    /** A message from the submaster. Runs on the reader thread. */
    private val onMessage: (ByteArray) -> Unit = {},
    /** [isConnected] has changed. A lost connection is reported before the next one is made. */
    private val onConnection: (Boolean) -> Unit = {},
) : AutoCloseable {

    private val lock = Object()
    private val latest = TreeMap<Int, ByteArray>()   // Latest copied frame per universe.
    private val dirty = TreeSet<Int>()               // Universes changed since the last send.
    private val requests = ArrayDeque<ByteArray>()   // Encoded. Go out before the frames, and only on the current connection.
    private var started = false
    private var closed = false
    @Volatile private var connected = false
    @Volatile private var socket: Socket? = null
    private var worker: Thread? = null

    /** True while a TCP connection appears to be active; intended for display only. */
    val isConnected: Boolean get() = connected

    /**
     * Starts the sender thread as a daemon so it does not keep the JVM alive.
     *
     * @throws IllegalStateException if the client has already been started or closed.
     */
    fun start() {
        synchronized(lock) {
            check(!closed) { "sender is already closed" }
            check(!started) { "sender is already started" }
            started = true
            worker = Thread(::run).apply {
                isDaemon = true
                start()
            }
        }
    }

    /**
     * Stores a frame and returns immediately. May be called before [start];
     * the frame is sent after the first connection.
     *
     * @throws IllegalArgumentException if [universe] is outside 0..32767 or
     *         [data] does not contain 512 bytes.
     * @throws IllegalStateException if called after [close].
     */
    fun sendFrame(universe: Int, data: ByteArray) {
        require(universe in 0..MAX_UNIVERSE){
            "universe must be in 0..$MAX_UNIVERSE, but was $universe"
        }

        require(data.size == UNIVERSE_SIZE){
            "data must contain exactly $UNIVERSE_SIZE bytes, but contained ${data.size}"
        }

        synchronized(lock) {
            check(!closed) { "sender is already closed" }

            latest[universe] = data.copyOf()
            dirty += universe
            lock.notifyAll()
        }

    }

    /**
     * Sends a message that is not a frame, once and in order. Unlike frames it is not kept for later.
     *
     * @return false if the submaster is not connected or the message does not fit into a frame.
     */
    fun request(payload: ByteArray): Boolean = synchronized(lock) {
        // Encode here: an exception in the sender thread would darken all universes.
        val frame = runCatching { FrameCodec.encode(payload) }.getOrNull()
        if (frame == null || closed || !connected) return false
        requests += frame
        lock.notifyAll()
        true
    }

    override fun close() {
        synchronized(lock) {
            if (closed) {
                return
            }
            closed = true
            lock.notifyAll()
        }
        runCatching { socket?.close() }
        worker?.interrupt()
        runCatching { worker?.join(2000) }
        runCatching { socket?.close() }
    }

    private fun run() {
        try {
            while (!isClosed()) {
                val s = Socket()
                synchronized(lock){
                    if (closed){
                        runCatching { s.close() }
                        return
                    }
                    socket = s
                }
                try {
                    s.tcpNoDelay = true   // A frame must not wait for the next one (Nagle).
                    s.connect(InetSocketAddress(host, port), 5000)
                    if (isClosed()) break
                    synchronized(lock) { connected = true }
                    report(true)

                    val peerGone = AtomicBoolean(false)
                    watchForPeerClose(s, peerGone)

                    sendAllLatest(s)

                    while (true) {
                        val stop = synchronized(lock) {
                            while (!closed && !peerGone.get() && dirty.isEmpty() && requests.isEmpty()) {
                                lock.wait()
                            }
                            closed || peerGone.get()
                        }
                        if (stop) break
                        sendRequests(s)
                        sendDirtyFrames(s)
                    }
                } catch (_: IOException) {
                    // Connection or write failed, or close() closed the socket.
                }catch (_: InterruptedException){}
                finally {
                    val lost = synchronized(lock) {
                        requests.clear()
                        connected.also { connected = false }
                    }
                    runCatching { s.close() }
                    synchronized(lock){
                        if (socket === s) socket = null
                    }
                    if (lost) report(false)
                }
                waitReconnectDelay()
            }
        } catch (_: InterruptedException) {
            // close() interrupts the reconnect delay.
        }
    }

    private fun report(isUp: Boolean) {
        runCatching { onConnection(isUp) }
    }

    private fun isClosed(): Boolean = synchronized(lock) { closed }

    private fun watchForPeerClose(s: Socket, peerGone: AtomicBoolean) {
        thread(isDaemon = true, name = "dmx-link-reader") {
            try {
                val input = s.getInputStream()
                val decoder = FrameDecoder()
                val buffer = ByteArray(4096)
                while (true) {
                    val size = input.read(buffer)
                    if (size == -1) break
                    // After a framing error nothing readable follows. The light matters more, so keep the connection.
                    if (!decoder.failed) decoder.feed(buffer, 0, size).forEach { runCatching { onMessage(it) } }
                }
            } catch (_: IOException) {
                // The socket was closed locally or by the peer.
            }
            peerGone.set(true)
            synchronized(lock) { lock.notifyAll() }
        }
    }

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

    private fun sendRequests(s: Socket) {
        val waiting = synchronized(lock) { requests.toList().also { requests.clear() } }
        if (waiting.isEmpty()) return
        val output = s.getOutputStream()
        waiting.forEach(output::write)
        output.flush()
    }

    private fun sendAllLatest(s: Socket) {
        val frames = synchronized(lock) {
            val copy = latest.map { (u, d) -> u to d }
            dirty.clear()
            copy
        }
        if (frames.isNotEmpty()) writeFrames(s, frames)
    }

    private fun sendDirtyFrames(s: Socket) {
        val frames = mutableListOf<Pair<Int, ByteArray>>()

        synchronized(lock) {
            for (universe in dirty) {
                latest[universe]?.let { data ->
                    frames += universe to data
                }
            }

            dirty.clear()
        }

        if (frames.isEmpty()) {
            return
        }

        writeFrames(s, frames)
    }

    private fun writeFrames(s: Socket, frames: List<Pair<Int, ByteArray>>) {
        val payload = ByteArrayOutputStream()
        for ((universe, data) in frames) {
            // One frame that cannot be encoded must not end the thread and darken all other universes.
            val encoded = runCatching { FrameCodec.encode(serializer(universe, data)) }.getOrNull() ?: continue
            payload.write(encoded)
        }
        val output = s.getOutputStream()
        output.write(payload.toByteArray())
        output.flush()
    }
}
