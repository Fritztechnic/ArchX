package archx.master.app

import archx.dmxlink.DmxLink
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.NetworkCard
import archx.guilink.proto.OutputSettings
import archx.guilink.proto.OutputState
import com.google.protobuf.InvalidProtocolBufferException

/**
 * Vermittelt zwischen GUI und DMX-Submaster, wohin gesendet wird. Der Submaster ist die Wahrheit: er prüft, stellt um und
 * merkt es sich. Der Master gibt nur weiter und kennt den letzten gemeldeten Stand.
 *
 * Regeln (OutputControlTest):
 *  - [takeUpdate] liefert jeden neuen Stand einmal, [state] immer den aktuellen. Nach [state] kommt er noch einmal als
 *    Neuigkeit, damit ein gleichzeitig gemeldeter nicht von einem älteren überholt wird.
 *  - Jeder [change] ergibt eine Neuigkeit, auch wenn sich nichts ändert: die GUI wartet auf eine Antwort.
 *  - Reißt die Leitung zum Submaster ab, ist über seine Ausgabe nichts mehr bekannt.
 *
 * @param request schickt dem Submaster eine Nachricht, false = das ging nicht.
 */
class OutputControl(private val request: (ByteArray) -> Boolean) {
    private var current = OutputState.getDefaultInstance()
    private var news = false

    fun change(wanted: OutputSettings) {
        val settings = DmxLink.OutputSettings.newBuilder()
            .setProtocol(if (wanted.protocol == OutputSettings.Protocol.SACN) DmxLink.OutputSettings.Protocol.SACN else DmxLink.OutputSettings.Protocol.ART_NET)
            .setTargetIp(wanted.targetIp).setInterfaceIp(wanted.interfaceIp).setPriority(wanted.priority)
        if (!request(DmxLink.DmxFrame.newBuilder().setSetOutput(settings).build().toByteArray())) {
            update { setError("Die DMX-Ausgabe ist nicht erreichbar") }
        }
    }

    fun onConnection(isUp: Boolean) = update { clear().setConnected(isUp) }

    /** Eine Nachricht vom Submaster. */
    fun onMessage(payload: ByteArray) {
        val status = try {
            DmxLink.OutputStatus.parseFrom(payload)
        } catch (_: InvalidProtocolBufferException) {
            return
        }
        update {
            clear().setConnected(true).setError(status.error).setFailing(status.failing)
            settings = OutputSettings.newBuilder()
                .setProtocol(if (status.settings.protocol == DmxLink.OutputSettings.Protocol.SACN) OutputSettings.Protocol.SACN else OutputSettings.Protocol.ART_NET)
                .setTargetIp(status.settings.targetIp).setInterfaceIp(status.settings.interfaceIp).setPriority(status.settings.priority).build()
            status.cardsList.forEach { addCards(NetworkCard.newBuilder().setName(it.name).setAddress(it.address).setBroadcast(it.broadcast)) }
        }
    }

    @Synchronized
    fun state(): MasterToGui {
        news = true
        return message()
    }

    @Synchronized
    fun takeUpdate(): MasterToGui? = if (news) message().also { news = false } else null

    private fun message() = MasterToGui.newBuilder().setOutputState(current).build()

    @Synchronized
    private fun update(edit: OutputState.Builder.() -> Unit) {
        current = current.toBuilder().apply(edit).build()
        news = true
    }
}
