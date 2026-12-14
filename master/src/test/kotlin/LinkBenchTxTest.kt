package archx.master.bench

import archx.master.dmxlink.FrameDecoder
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LinkBenchTxTest {
    private val toClose = mutableListOf<AutoCloseable>()
    private fun <T : AutoCloseable> track(c: T): T = c.also { toClose.add(it) }

    @AfterEach
    fun cleanup() {
        toClose.reversed().forEach { runCatching { it.close() } }
        toClose.clear()
    }

    // ------------------------------------------------------------ parseArgs

    private fun parse(vararg a: String) = LinkBenchTx.parseArgs(arrayOf(*a))

    private fun opts(vararg a: String): BenchTxOptions {
        val r = parse(*a)
        assertIs<LinkBenchTx.Args.Run>(r, "erwartet Run, war $r")
        return r.options
    }

    private fun assertInvalid(needle: String, vararg a: String) {
        val r = parse(*a)
        assertIs<LinkBenchTx.Args.Invalid>(r, "sollte abgelehnt werden: ${a.toList()} -> $r")
        assertTrue(r.message.contains(needle), "Meldung nennt '$needle' nicht: ${r.message}")
    }

    @Test
    fun parseGivesTheDefaultsForAPortOnly() {
        assertEquals(BenchTxOptions(port = 46200), opts("--port", "46200"))
    }

    @Test
    fun parseAppliesAllOptions() {
        val o = opts(
            "--port", "46200", "--host", "localhost", "--size", "64", "--hz", "1000", "--burst", "4",
            "--batched", "on", "--seconds", "2.5", "--nodelay", "off",
        )
        assertEquals(BenchTxOptions("localhost", 46200, 64, 1000.0, 4, true, 2.5, false), o)
    }

    @Test
    fun parseRecognizesHelp() {
        assertEquals(LinkBenchTx.Args.Help, parse("--help"))
        assertEquals(LinkBenchTx.Args.Help, parse("-h"))
    }

    @Test
    fun parseRequiresAPort() {
        assertInvalid("--port")
        assertInvalid("--port", "--size", "64")
    }

    @Test
    fun parseRejectsBadNumbersAndRanges() {
        for (bad in listOf("0", "65536", "-1", "abc", "12abc", "", "1.5")) assertInvalid("--port", "--port", bad)
        for (bad in listOf("15", "65537", "x", "")) assertInvalid("--size", "--port", "1", "--size", bad)
        for (bad in listOf("0", "-1", "NaN", "Infinity", "abc", "100001")) assertInvalid("--hz", "--port", "1", "--hz", bad)
        for (bad in listOf("0", "-2", "abc")) assertInvalid("--burst", "--port", "1", "--burst", bad)
        for (bad in listOf("0", "-1", "NaN", "abc")) assertInvalid("--seconds", "--port", "1", "--seconds", bad)
    }

    @Test
    fun parseSwitchesAcceptOnlyOnAndOff() {
        for (bad in listOf("yes", "true", "1", "", "ON")) {
            assertInvalid("--batched", "--port", "1", "--batched", bad)
            assertInvalid("--nodelay", "--port", "1", "--nodelay", bad)
        }
    }

    @Test
    fun parseRejectsMissingValuesAndUnknownArguments() {
        assertInvalid("--hz", "--port", "1", "--hz")
        assertInvalid("--bogus", "--port", "1", "--bogus")
        assertInvalid("stray", "--port", "1", "stray")
    }

    @Test
    fun theLastOccurrenceWins() {
        assertEquals(2000, opts("--port", "1000", "--port", "2000").port)
    }

    // ------------------------------------------------------------ run (gegen einen Test-Server)

    private class Capture(val frames: MutableList<ByteArray> = mutableListOf(), var eof: Boolean = false)

    /** Nimmt eine Verbindung an, liest bis EOF und sammelt alle Rahmen; läuft in einem eigenen Thread. */
    private fun startServer(): Pair<ServerSocket, Capture> {
        val server = track(ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
        val cap = Capture()
        Thread {
            try {
                server.soTimeout = 5000
                val s = server.accept()
                val dec = FrameDecoder()
                val buf = ByteArray(65536)
                val input = s.getInputStream()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    synchronized(cap) { cap.frames += dec.feed(buf, 0, n) }
                }
                synchronized(cap) { cap.eof = true }
                s.close()
            } catch (_: SocketTimeoutException) {
            } catch (_: IOException) {
            }
        }.also { it.isDaemon = true; it.start() }
        return server to cap
    }

    private fun waitEof(cap: Capture) {
        val end = System.nanoTime() + 3_000_000_000
        while (System.nanoTime() < end) {
            if (synchronized(cap) { cap.eof }) return
            Thread.sleep(5)
        }
    }

    @Test
    fun runSendsTheRequestedRateAsNumberedProbes() {
        val (server, cap) = startServer()
        val r = LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 64, hz = 50.0, seconds = 0.6))
        assertTrue(r.connected)
        assertEquals("", r.error)
        waitEof(cap)
        val frames = synchronized(cap) { cap.frames.toList() }
        assertEquals(r.sent, frames.size.toLong())
        assertTrue(r.sent in 25..35, "gesendet: ${r.sent} (erwartet etwa 30 bei 50 Hz und 0,6 s)")
        frames.forEachIndexed { i, f ->
            assertEquals(64, f.size)
            val p = Probe.decode(f)!!
            assertEquals(i.toLong(), p.seq, "Nummern müssen bei 0 beginnen und lückenlos zählen")
        }
        assertTrue(synchronized(cap) { cap.eof }, "Der Sender muss die Verbindung am Ende schließen")
    }

    @Test
    fun runStampsEveryProbeWithTheSendTime() {
        val (server, cap) = startServer()
        val t0 = System.nanoTime()
        LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 16, hz = 100.0, seconds = 0.3))
        val t1 = System.nanoTime()
        waitEof(cap)
        val stamps = synchronized(cap) { cap.frames.map { Probe.decode(it)!!.sendNs } }
        assertTrue(stamps.isNotEmpty())
        assertTrue(stamps.all { it in t0..t1 }, "Zeitstempel müssen aus System.nanoTime() während des Laufs stammen")
        assertEquals(stamps.sorted(), stamps, "Zeitstempel müssen aufsteigen")
    }

    @Test
    fun aBurstSendsAllMessagesOfATickWithContiguousNumbers() {
        for (batched in listOf(false, true)) {
            val (server, cap) = startServer()
            val r = LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 64, hz = 20.0, burst = 8, batched = batched, seconds = 0.5))
            waitEof(cap)
            val frames = synchronized(cap) { cap.frames.toList() }
            assertEquals(r.sent, frames.size.toLong(), "batched=$batched")
            assertEquals(0L, r.sent % 8, "batched=$batched: nur ganze Stöße")
            assertTrue(r.sent >= 8 * 8, "batched=$batched: gesendet ${r.sent}")
            assertEquals((0 until frames.size).map { it.toLong() }, frames.map { Probe.decode(it)!!.seq }, "batched=$batched")
            server.close()
        }
    }

    @Test
    fun aBatchedBurstSharesOneTimestampPerTick() {
        val (server, cap) = startServer()
        LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 32, hz = 20.0, burst = 4, batched = true, seconds = 0.3))
        waitEof(cap)
        val stamps = synchronized(cap) { cap.frames.map { Probe.decode(it)!!.sendNs } }
        stamps.chunked(4).forEach { group -> assertEquals(1, group.toSet().size, "ein Stoß, ein Zeitstempel: $group") }
    }

    @Test
    fun anUnbatchedBurstStampsEachMessageSeparately() {
        val (server, cap) = startServer()
        LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 32, hz = 20.0, burst = 8, batched = false, seconds = 0.3))
        waitEof(cap)
        val stamps = synchronized(cap) { cap.frames.map { Probe.decode(it)!!.sendNs } }
        assertTrue(stamps.chunked(8).any { it.toSet().size > 1 }, "jede Nachricht braucht ihre eigene Zeit vor dem write")
    }

    @Test
    fun runReportsAMissingServerWithoutThrowing() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val r = LinkBenchTx.run(BenchTxOptions(port = port, seconds = 0.2))
        assertFalse(r.connected)
        assertTrue(r.error.isNotEmpty())
        assertEquals(0L, r.sent)
    }

    @Test
    fun runHonoursTheDuration() {
        val (server, _) = startServer()
        val t0 = System.nanoTime()
        val r = LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 16, hz = 100.0, seconds = 0.4))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(ms in 380..900, "Laufzeit $ms ms")
        assertTrue(r.durationS in 0.38..0.9)
    }

    @Test
    fun runCountsSkippedTicksWhenItCannotKeepUp() {
        val (server, _) = startServer()
        val r = LinkBenchTx.run(BenchTxOptions(port = server.localPort, size = 520, hz = 100_000.0, burst = 64, seconds = 0.3))
        assertTrue(r.connected)
        assertTrue(r.skippedTicks > 0)
    }
}
