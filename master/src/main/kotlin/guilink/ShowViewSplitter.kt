package archx.master.guilink

import archx.guilink.proto.FixtureView
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowView
import archx.guilink.proto.ShowViewPart
import archx.master.dmxlink.FrameCodec

/** Reserve für die Hüllen (oneof, ShowView) und die Länge vor jedem Fixture. */
private const val ENVELOPE_BYTES = 16
private const val PER_FIXTURE_BYTES = 6

/**
 * Teilt eine zu große ShowView in eine ShowView und folgende ShowViewParts auf, jede höchstens [maxBytes] groß.
 * Alles andere bleibt, wie es ist. Ein einzelnes Fixture über der Grenze wird ausgelassen:
 * besser fehlt eines als die ganze Show.
 */
fun splitForLink(message: MasterToGui, maxBytes: Int = FrameCodec.MAX_PAYLOAD_SIZE): List<MasterToGui> {
    if (message.msgCase != MasterToGui.MsgCase.SHOW_VIEW || message.serializedSize <= maxBytes) return listOf(message)

    val chunks = mutableListOf<List<FixtureView>>()
    var chunk = mutableListOf<FixtureView>()
    var size = ENVELOPE_BYTES
    for (fixture in message.showView.fixturesList) {
        val bytes = fixture.serializedSize + PER_FIXTURE_BYTES
        if (ENVELOPE_BYTES + bytes > maxBytes) continue
        if (size + bytes > maxBytes) {
            chunks += chunk
            chunk = mutableListOf()
            size = ENVELOPE_BYTES
        }
        chunk += fixture
        size += bytes
    }
    chunks += chunk

    return chunks.mapIndexed { i, fixtures ->
        val builder = MasterToGui.newBuilder()
        if (i == 0) builder.setShowView(ShowView.newBuilder().addAllFixtures(fixtures))
        else builder.setShowViewPart(ShowViewPart.newBuilder().addAllFixtures(fixtures))
        builder.build()
    }
}
