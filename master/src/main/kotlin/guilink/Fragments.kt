package archx.master.guilink

import archx.guilink.proto.Fragment
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.master.dmxlink.FrameCodec
import com.google.protobuf.ByteString
import com.google.protobuf.InvalidProtocolBufferException

/** Platz für Hülle und Längenangaben um die Stücke. */
private const val OVERHEAD = 32

/** Mehr sammelt der Empfänger nicht: eine kaputte Gegenseite darf den Speicher nicht füllen. */
const val MAX_MESSAGE_BYTES = 32 * 1024 * 1024

/**
 * Die Rahmeninhalte für [message]. Passt sie in einen Rahmen, ist es sie selbst, sonst Stücke, die der Empfänger wieder
 * zusammensetzt. Die Stücke müssen direkt hintereinander gesendet werden.
 * @throws IllegalArgumentException über [MAX_MESSAGE_BYTES].
 */
fun payloadsOf(message: MasterToGui, maxBytes: Int = FrameCodec.MAX_PAYLOAD_SIZE): List<ByteArray> {
    if (message.serializedSize <= maxBytes) return listOf(message.toByteArray())
    require(message.serializedSize <= MAX_MESSAGE_BYTES) { "Nachricht mit ${message.serializedSize} Bytes ist zu groß" }
    val whole = message.toByteString()
    val step = maxBytes - OVERHEAD
    return (0 until whole.size() step step).map { from ->
        val to = minOf(from + step, whole.size())
        MasterToGui.newBuilder()
            .setFragment(Fragment.newBuilder().setData(whole.substring(from, to)).setLast(to == whole.size()))
            .build().toByteArray()
    }
}

/** Liest Befehle der GUI und setzt gestückelte zusammen. Einer je Verbindung, nur aus einem Thread. */
class CommandReader {
    private var collected = ByteString.EMPTY

    /** Null, wenn noch Stücke fehlen oder die Nachricht nicht lesbar ist. */
    fun read(payload: ByteArray): GuiToMaster? {
        val message = parse(ByteString.copyFrom(payload)) ?: return null
        if (message.msgCase != GuiToMaster.MsgCase.FRAGMENT) {
            collected = ByteString.EMPTY   // Der Rest einer angefangenen Nachricht kommt nicht mehr.
            return message
        }
        val part = message.fragment
        if (collected.size() + part.data.size() > MAX_MESSAGE_BYTES) {
            collected = ByteString.EMPTY
            return null
        }
        collected = collected.concat(part.data)
        if (!part.last) return null
        return parse(collected).also { collected = ByteString.EMPTY }
    }

    private fun parse(bytes: ByteString): GuiToMaster? = try {
        GuiToMaster.parseFrom(bytes).takeIf { it.msgCase != GuiToMaster.MsgCase.MSG_NOT_SET }
    } catch (_: InvalidProtocolBufferException) {
        null
    }
}
