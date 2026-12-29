package archx.master.app

import archx.dmxlink.DmxLink
import archx.guilink.proto.OutputSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutputControlTest {
    private val sent = mutableListOf<ByteArray>()
    private var connected = true
    private val control = OutputControl { if (connected) sent.add(it) else false }

    private fun status(edit: DmxLink.OutputStatus.Builder.() -> Unit = {}) = DmxLink.OutputStatus.newBuilder().apply {
        settingsBuilder.setProtocol(DmxLink.OutputSettings.Protocol.SACN).setInterfaceIp("10.0.0.5").priority = 120
        addCardsBuilder().setName("eth0").setAddress("10.0.0.5").broadcast = "10.0.0.255"
        edit()
    }.build().toByteArray()

    private fun news() = control.takeUpdate()?.outputState

    @Test
    fun aChangeGoesToTheSubmasterAsItIs() {
        control.change(OutputSettings.newBuilder().setProtocol(OutputSettings.Protocol.SACN).setTargetIp("1.2.3.4").setInterfaceIp("5.6.7.8").setPriority(7).build())
        val frame = DmxLink.DmxFrame.parseFrom(sent.single())
        assertTrue(frame.data.isEmpty, "ein älterer Submaster muss die Nachricht überspringen")
        with(frame.setOutput) {
            assertEquals(DmxLink.OutputSettings.Protocol.SACN, protocol)
            assertEquals(listOf("1.2.3.4", "5.6.7.8", "7"), listOf(targetIp, interfaceIp, "$priority"))
        }
        assertNull(news(), "die Antwort kommt vom Submaster")
    }

    @Test
    fun everyStatusIsPassedOnOnce() {
        control.onMessage(status { failing = true; error = "geht nicht" })
        val state = assertNotNull(news())
        assertTrue(state.connected && state.failing)
        assertEquals("geht nicht", state.error)
        assertEquals(OutputSettings.newBuilder().setProtocol(OutputSettings.Protocol.SACN).setInterfaceIp("10.0.0.5").setPriority(120).build(), state.settings)
        assertEquals(listOf("eth0", "10.0.0.5", "10.0.0.255"), state.cardsList.single().run { listOf(name, address, broadcast) })
        assertNull(news())
        control.onMessage(status { failing = true; error = "geht nicht" })
        assertNotNull(news(), "auch dieselbe Antwort ist eine")
    }

    @Test
    fun withoutASubmasterTheChangeIsAnsweredHere() {
        connected = false
        control.change(OutputSettings.getDefaultInstance())
        val state = assertNotNull(news())
        assertFalse(state.connected)
        assertTrue(state.error.isNotEmpty())
        control.onConnection(true)
        assertEquals("", news()?.error)
    }

    @Test
    fun aLostConnectionForgetsWhatWasKnown() {
        control.onMessage(status())
        control.onConnection(false)
        val state = assertNotNull(news())
        assertFalse(state.connected || state.hasSettings())
        assertEquals(0, state.cardsCount)
    }

    @Test
    fun aNewGuiGetsTheStateAndThenOnceMore() {
        control.onMessage(status())
        val first = control.state()
        assertEquals("10.0.0.5", first.outputState.settings.interfaceIp)
        assertEquals(first, control.takeUpdate())
        assertNull(control.takeUpdate())
    }

    @Test
    fun somethingUnreadableChangesNothing() {
        control.onMessage(byteArrayOf(-1, -1))
        assertNull(news())
    }
}
