package archx.gui.guilink

import archx.guilink.proto.MasterToGui
import com.google.protobuf.InvalidProtocolBufferException

/**
 * Setzt eine Show zusammen, die der Master auf mehrere Nachrichten verteilt hat (show_view, dann show_view_part).
 * Nach jedem Teil kommt die bis dahin vollständige Sicht als [MasterEvent.ShowView] heraus, der Rest der GUI
 * merkt von der Aufteilung nichts. Alles andere liest [GuiProto]. Nur aus einem Thread benutzen.
 */
class ShowViewAssembler {
    private var fixtures = emptyList<FixtureView>()

    fun parse(payload: ByteArray): MasterEvent? {
        val event = GuiProto.parse(payload)
        if (event is MasterEvent.ShowView) fixtures = event.fixtures
        return event ?: part(payload)
    }

    private fun part(payload: ByteArray): MasterEvent? {
        val message = try {
            MasterToGui.parseFrom(payload)
        } catch (_: InvalidProtocolBufferException) {
            return null
        }
        if (message.msgCase != MasterToGui.MsgCase.SHOW_VIEW_PART) return null
        fixtures = fixtures + message.showViewPart.fixturesList.map(GuiProto::fixtureOf)
        return MasterEvent.ShowView(fixtures)
    }
}
