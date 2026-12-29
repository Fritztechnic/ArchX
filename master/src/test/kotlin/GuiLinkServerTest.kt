package archx.master.guilink

import archx.guilink.proto.FixtureView
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.SetValue
import archx.guilink.proto.ShowView
import archx.master.dmxlink.FrameCodec
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val testView: MasterToGui = MasterToGui.newBuilder().setShowView(
    ShowView.newBuilder().addFixtures(FixtureView.newBuilder().setPatchId(1).setName("Par").setUniverse(1).setAddress(1)),
).build()

private fun cmd(patch: Int, attr: String, value: Float): GuiToMaster =
    GuiToMaster.newBuilder().setSetValue(SetValue.newBuilder().setPatchId(patch).setAttribute(attr).setValue(value)).build()

/** Unabhängiges Orakel: eigener Rahmenbau statt FrameCodec. */
private fun framed(payload: ByteArray): ByteArray {
    val n = payload.size
    return byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()) + payload
}

private fun awaitTrue(timeoutMs: Long = 3000, cond: () -> Boolean): Boolean {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < end) {
        if (cond()) return true
        Thread.sleep(5)
    }
    return cond()
}

private class FakeHandler : GuiLinkHandler {
    val commands = CopyOnWriteArrayList<GuiToMaster>()
    @Volatile var throwOnNextCommand = false
    override fun initialView(): MasterToGui = testView
    override fun onCommand(command: GuiToMaster) {
        if (throwOnNextCommand) {
            throwOnNextCommand = false
            throw IllegalStateException("Handler-Fehler (Absicht)")
        }
        commands += command
    }
}

private fun Socket.readFrame(): ByteArray? {
    val input = getInputStream()
    val header = input.readNBytes(4)
    if (header.isEmpty()) return null
    check(header.size == 4) { "Header abgeschnitten" }
    val len = (header[0].toInt() and 0xFF) or ((header[1].toInt() and 0xFF) shl 8) or
        ((header[2].toInt() and 0xFF) shl 16) or ((header[3].toInt() and 0xFF) shl 24)
    val payload = input.readNBytes(len)
    check(payload.size == len) { "Payload abgeschnitten" }
    return payload
}

private fun Socket.writeRaw(bytes: ByteArray) {
    getOutputStream().write(bytes)
    getOutputStream().flush()
}

/** true, sobald die Gegenseite die Verbindung geschlossen hat (EOF oder Reset). */
private fun Socket.waitForClose(timeoutMs: Int = 3000): Boolean {
    soTimeout = timeoutMs
    return try {
        getInputStream().read() == -1
    } catch (_: SocketTimeoutException) {
        false
    } catch (_: IOException) {
        true
    }
}

class GuiLinkServerTest {
    private val handler = FakeHandler()
    private val toClose = mutableListOf<AutoCloseable>()

    private fun <T : AutoCloseable> track(c: T): T = c.also { toClose.add(it) }

    private fun startedServer(): GuiLinkServer = track(GuiLinkServer(handler, port = 0)).also { it.start() }

    /** Verbindet einen Test-Client und liest die erste Nachricht (die initiale Sicht). */
    private fun connect(server: GuiLinkServer): Socket {
        val s = track(Socket("127.0.0.1", server.localPort))
        s.soTimeout = 3000
        val first = s.readFrame()
        assertEquals(testView, MasterToGui.parseFrom(first!!), "erste Nachricht muss die initiale Sicht sein")
        return s
    }

    @AfterEach
    fun cleanup() {
        toClose.reversed().forEach { runCatching { it.close() } }
        toClose.clear()
    }

    // ------------------------------------------------------------ Start / Stopp

    @Test
    fun startPicksAPortAndListensOnLoopbackOnly() {
        val server = startedServer()
        assertTrue(server.localPort > 0)
        assertTrue(server.localAddress.isLoopbackAddress, "darf nur auf Loopback lauschen, war ${server.localAddress}")
    }

    @Test
    fun startTwiceOrAfterCloseFails() {
        val server = startedServer()
        assertFailsWith<IllegalStateException> { server.start() }
        server.close()
        assertFailsWith<IllegalStateException> { server.start() }
    }

    @Test
    fun startOnABusyPortFailsWithAnIoException() {
        val busy = track(ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
        val server = track(GuiLinkServer(handler, port = busy.localPort))
        assertFailsWith<IOException> { server.start() }
    }

    @Test
    fun closeIsIdempotentAndWorksWithoutStart() {
        val never = GuiLinkServer(handler, port = 0)
        never.close()
        never.close()
        val server = startedServer()
        server.close()
        server.close()
    }

    @Test
    fun closeWithAConnectedClientReturnsQuicklyAndClosesIt() {
        val server = startedServer()
        val client = connect(server)
        val port = server.localPort
        val t0 = System.nanoTime()
        server.close()
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 1000)
        assertTrue(client.waitForClose(1000))
        assertFailsWith<IOException> { Socket("127.0.0.1", port) }    // Port ist zu
    }

    // ------------------------------------------------------------ Verbinden und Befehle

    @Test
    fun theInitialViewIsSentRightAfterConnecting() {
        val server = startedServer()
        connect(server)                                   // prüft die erste Nachricht selbst
        assertEquals(1, server.connectionsAccepted)
    }

    @Test
    fun commandsReachTheHandlerInOrder() {
        val server = startedServer()
        val client = connect(server)
        client.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.25f).toByteArray()))
        client.writeRaw(FrameCodec.encode(cmd(2, "Blau", 0.5f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 2 })
        assertEquals(listOf(cmd(1, "Rot", 0.25f), cmd(2, "Blau", 0.5f)), handler.commands.toList())
    }

    @Test
    fun commandsInOneWriteAndSplitAcrossWritesAreBothHandled() {
        val server = startedServer()
        val client = connect(server)
        val a = FrameCodec.encode(cmd(1, "Rot", 0.1f).toByteArray())
        val b = FrameCodec.encode(cmd(1, "Gruen", 0.2f).toByteArray())
        val c = FrameCodec.encode(cmd(1, "Blau", 0.3f).toByteArray())
        client.writeRaw(a + b)                            // zwei Rahmen in einem Schreiben
        client.writeRaw(c.copyOfRange(0, 2))              // mitten im Header
        Thread.sleep(80)
        client.writeRaw(c.copyOfRange(2, 7))              // mitten im Payload
        Thread.sleep(80)
        client.writeRaw(c.copyOfRange(7, c.size))
        assertTrue(awaitTrue { handler.commands.size == 3 })
        assertEquals(listOf("Rot", "Gruen", "Blau"), handler.commands.map { it.setValue.attribute })
    }

    @Test
    fun unreadableAndEmptyCommandsAreSkippedAndTheConnectionStaysOpen() {
        val server = startedServer()
        val client = connect(server)
        client.writeRaw(framed(byteArrayOf(-1, -1, -1)))             // kein gültiges Protobuf
        client.writeRaw(framed(byteArrayOf(0x78, 0x01)))             // gültig, aber kein oneof (nur unbekanntes Feld)
        client.writeRaw(FrameCodec.encode(cmd(3, "Dimmer", 1f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 1 })
        assertEquals(3, handler.commands[0].setValue.patchId)
        assertFalse(client.waitForClose(300), "Verbindung wurde wegen ungültigem Inhalt geschlossen")
    }

    @Test
    fun aHandlerExceptionDoesNotCloseTheConnection() {
        val server = startedServer()
        val client = connect(server)
        handler.throwOnNextCommand = true
        client.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.1f).toByteArray()))        // Handler wirft
        client.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.2f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 1 })
        assertEquals(0.2f, handler.commands[0].setValue.value)
    }

    // ------------------------------------------------------------ Fehler / Wiederverbinden

    @Test
    fun aFramingErrorClosesOnlyThatConnection() {
        val server = startedServer()
        val bad = connect(server)
        bad.writeRaw(byteArrayOf(0, 0, 0, 0))                // Länge 0 = Protokollfehler
        assertTrue(bad.waitForClose(), "Verbindung nach Framing-Fehler nicht geschlossen")
        val good = connect(server)                           // Server läuft weiter und sendet wieder die Sicht
        good.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.5f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 1 })
    }

    @Test
    fun anOversizeLengthClosesTheConnection() {
        val server = startedServer()
        val client = connect(server)
        client.writeRaw(byteArrayOf(-1, -1, -1, 0x7F))
        assertTrue(client.waitForClose())
    }

    @Test
    fun aNewConnectionReplacesTheOldOne() {
        val server = startedServer()
        val first = connect(server)
        val second = connect(server)                         // bekommt ebenfalls die initiale Sicht
        assertTrue(first.waitForClose(), "alte Verbindung wurde nicht geschlossen")
        second.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.5f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 1 })
        assertEquals(2, server.connectionsAccepted)
    }

    @Test
    fun aHalfReceivedFrameOfADeadConnectionIsDiscarded() {
        val server = startedServer()
        val dead = connect(server)
        val half = FrameCodec.encode(cmd(1, "Rot", 0.9f).toByteArray())
        dead.writeRaw(half.copyOfRange(0, half.size - 3))
        Thread.sleep(50)
        dead.close()
        val fresh = connect(server)
        fresh.writeRaw(FrameCodec.encode(cmd(2, "Blau", 0.1f).toByteArray()))
        assertTrue(awaitTrue { handler.commands.size == 1 })
        Thread.sleep(100)
        assertEquals(1, handler.commands.size)               // kein Müll aus dem alten Rest
        assertEquals(2, handler.commands[0].setValue.patchId)
    }

    @Test
    fun reconnectingGetsTheInitialViewAgain() {
        val server = startedServer()
        connect(server).close()
        connect(server)                                      // prüft die Sicht erneut
        assertEquals(2, server.connectionsAccepted)
    }

    // ------------------------------------------------------------ send

    @Test
    fun sendReturnsFalseWithoutAConnectionAndDeliversWithOne() {
        val server = startedServer()
        assertFalse(server.send(testView))
        val client = connect(server)
        val changed = MasterToGui.newBuilder().setValueChanged(
            archx.guilink.proto.ValueChanged.newBuilder().setPatchId(1).setAttribute("Rot").setValue(0.75f),
        ).build()
        assertTrue(awaitTrue { server.send(changed) })
        assertEquals(changed, MasterToGui.parseFrom(client.readFrame()!!))
    }

    @Test
    fun sendingAnEmptyShowViewWorks() {
        val server = startedServer()
        val client = connect(server)
        val empty = MasterToGui.newBuilder().setShowView(ShowView.getDefaultInstance()).build()
        assertTrue(server.send(empty))
        val payload = client.readFrame()!!
        assertEquals(2, payload.size)                        // 0a 00, nie ein leerer Rahmen
        assertEquals(empty, MasterToGui.parseFrom(payload))
    }

    @Test
    fun concurrentSendsDoNotMixFrames() {
        val server = startedServer()
        val client = connect(server)
        val threads = (1..4).map { id ->
            Thread {
                repeat(200) { i ->
                    server.send(
                        MasterToGui.newBuilder().setValueChanged(
                            archx.guilink.proto.ValueChanged.newBuilder().setPatchId(id).setAttribute("Rot").setValue(i / 200f),
                        ).build(),
                    )
                }
            }
        }
        threads.forEach { it.start() }
        var received = 0
        while (received < 800) {
            val p = client.readFrame() ?: break
            MasterToGui.parseFrom(p)                         // wirft bei vermischten/abgeschnittenen Rahmen
            received++
        }
        threads.forEach { it.join(5000) }
        assertEquals(800, received)
    }

    // Ab etwa 400 Fixtures passte die Sicht nicht in einen Rahmen: der Client flog raus und verband sich endlos neu.
    @Test
    fun aViewTooBigForOneFrameArrivesInParts() {
        val fixtures = (1..3000).map { id ->
            FixtureView.newBuilder().setPatchId(id).setName("Scheinwerfer $id").setUniverse(1 + id / 40).setAddress(1).build()
        }
        val big = MasterToGui.newBuilder().setShowView(ShowView.newBuilder().addAllFixtures(fixtures)).build()
        assertTrue(big.serializedSize > FrameCodec.MAX_PAYLOAD_SIZE)
        val server = startedServer()
        val client = connect(server)
        assertTrue(server.send(big))

        val first = MasterToGui.parseFrom(client.readFrame()!!)
        assertEquals(MasterToGui.MsgCase.SHOW_VIEW, first.msgCase)
        val received = first.showView.fixturesList.toMutableList()
        while (received.size < fixtures.size) received += MasterToGui.parseFrom(client.readFrame()!!).showViewPart.fixturesList
        assertEquals(fixtures, received)
        client.writeRaw(FrameCodec.encode(cmd(1, "Rot", 0.5f).toByteArray()))      // Verbindung lebt noch
        assertTrue(awaitTrue { handler.commands.size == 1 })
    }

    @Test
    fun aMessageThatFitsNoFrameArrivesInFragments() {
        val server = startedServer()
        val client = connect(server)
        val huge = MasterToGui.newBuilder().setValueChanged(
            archx.guilink.proto.ValueChanged.newBuilder().setAttribute("x".repeat(FrameCodec.MAX_PAYLOAD_SIZE)),
        ).build()
        assertTrue(server.send(huge))
        var data = com.google.protobuf.ByteString.EMPTY
        do {
            val part = MasterToGui.parseFrom(client.readFrame()!!).fragment
            data = data.concat(part.data)
        } while (!part.last)
        assertEquals(huge, MasterToGui.parseFrom(data))
    }
}
