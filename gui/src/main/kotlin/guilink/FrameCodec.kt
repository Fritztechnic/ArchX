package archx.gui.guilink

/**
 * Rahmen auf dem Draht: `[4 Bytes Länge, little-endian, vorzeichenlos][Payload]`, 1..[MAX_PAYLOAD_SIZE].
 * Identisch zu master/.../dmxlink/FrameCodec.kt (Absicht: kein gemeinsames Modul, siehe docs/step-2-5.md;
 * beide Seiten prüfen gegen schema/testdata/dmx_link_vectors.txt).
 */
object FrameCodec {
    const val HEADER_SIZE = 4
    const val MAX_PAYLOAD_SIZE = 65_536

    /**
     * @throws IllegalArgumentException bei leerer Payload oder mehr als [MAX_PAYLOAD_SIZE] Bytes.
     */
    fun encode(payload: ByteArray): ByteArray {
        require(payload.size in 1..MAX_PAYLOAD_SIZE){
            "payload size must be between 1 and $MAX_PAYLOAD_SIZE"
        }

        val frame = ByteArray(HEADER_SIZE + payload.size)

        for (i in 0 until HEADER_SIZE) {
            frame[i] = ((payload.size shr (8*i)) and  0xFF).toByte()
        }

        payload.copyInto(frame, HEADER_SIZE)

        return frame
    }

    fun payloadLength(header: ByteArray): Int {
        require(header.size >= HEADER_SIZE) {
            "header must contain at least $HEADER_SIZE bytes"
        }

        return (header[0].toInt() and 0xFF) or
                ((header[1].toInt() and 0xFF) shl 8) or
                ((header[2].toInt() and 0xFF) shl 16) or
                ((header[3].toInt() and 0xFF) shl 24)
    }

}
