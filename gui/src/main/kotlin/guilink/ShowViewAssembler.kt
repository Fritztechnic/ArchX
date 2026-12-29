package archx.gui.guilink

import archx.guilink.proto.MasterToGui
import com.google.protobuf.ByteString
import com.google.protobuf.InvalidProtocolBufferException

/**
 * Setzt eine Show zusammen, die der Master auf mehrere Nachrichten verteilt hat (show_view, dann show_view_part).
 * Nach jedem Teil kommt die bis dahin vollständige Sicht als [MasterEvent.ShowView] heraus, der Rest der GUI
 * merkt von der Aufteilung nichts. Andere lange Nachrichten kommen in Stücken ([archx.guilink.proto.Fragment]) und erst ganz heraus. Alles andere liest [GuiProto]. Nur aus einem Thread benutzen.
 */
class ShowViewAssembler {
    private var fixtures = emptyList<FixtureView>()
    private var pieces = ByteString.EMPTY

    fun parse(payload: ByteArray): MasterEvent? {
        val message = try {
            MasterToGui.parseFrom(payload)
        } catch (_: InvalidProtocolBufferException) {
            return null
        }
        if (message.msgCase != MasterToGui.MsgCase.FRAGMENT) {
            pieces = ByteString.EMPTY   // der Rest einer angefangenen Nachricht kommt nicht mehr
            return whole(payload)
        }
        if (pieces.size() + message.fragment.data.size() > MAX_BYTES) { pieces = ByteString.EMPTY; return null }
        pieces = pieces.concat(message.fragment.data)
        if (!message.fragment.last) return null
        return whole(pieces.toByteArray()).also { pieces = ByteString.EMPTY }
    }

    private fun whole(payload: ByteArray): MasterEvent? {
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

    private companion object { const val MAX_BYTES = 32 * 1024 * 1024 }
}
