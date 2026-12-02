package archx.master.dmxlink

import java.io.ByteArrayOutputStream

/**
 * Setzt aus einem TCP-Datenstrom wieder Rahmen zusammen (Gegenstück zu [FrameCodec.encode]).
 * TCP liefert Bytes in beliebigen Stücken: ein Rahmen kann auf mehrere [feed]-Aufrufe verteilt sein,
 * ein Aufruf kann mehrere Rahmen enthalten.
 *
 * Fehlerverhalten (Protokollfehler = Länge 0 oder > [FrameCodec.MAX_PAYLOAD_SIZE]):
 *  - [failed] wird true, sobald der Header komplett ist (nicht erst nach dem Payload).
 *  - Rahmen, die VOR dem Fehler vollständig waren, werden von diesem [feed]-Aufruf noch geliefert.
 *  - Danach liefert [feed] nur noch leere Listen, bis [reset] aufgerufen wird.
 *  - Bei ungültiger Länge wird nie ein Puffer in der angekündigten Größe angelegt.
 * Nicht thread-sicher: ein Decoder pro Verbindung, nur aus einem Thread benutzen.
 *
 * Gleiche Logik wie gui/.../guilink/FrameDecoder.kt und FrameDecoder in native/dmx/link/frame_codec.cpp
 * (Absicht: kein gemeinsames Modul, siehe docs/step-2-5a.md).
 */
class FrameDecoder {
    // TODO: Zustand (Vorschlag: Header-Puffer + Zähler, erwartete Länge, ByteArrayOutputStream
    //       oder ByteArray + Position für den Payload, failed-Flag).

    private val headerBuffer = ByteArray(FrameCodec.HEADER_SIZE)

    private var headerBytesReceived = 0

    private var expectedPayloadSize = 0

    private var payloadBuffer = ByteArrayOutputStream()

    private var hasFailed = false



    /** true nach einem Protokollfehler. */
    val failed: Boolean get() = this.hasFailed

    /** Bytes eines angefangenen, noch unvollständigen Rahmens, Header eingerechnet. 0 an einer Rahmengrenze. */
    val bufferedBytes: Int get() = headerBytesReceived + payloadBuffer.size()

    /** Verarbeitet `data[offset until offset + length]` und liefert die dabei fertig gewordenen Payloads. */
    fun feed(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): List<ByteArray> {
        // TODO: Zwei Zustände: Header sammeln / Payload sammeln, Schleife über die Eingabe.
        //       Gleiche Logik wie FrameDecoder::feed in native/dmx/link/frame_codec.cpp.
        if(failed){
            return emptyList()
        }

        require(offset >= 0) { "offset must be non-negative but was $offset" }

        require(length >= 0) { "length must be non-negative but was $length" }

        require(offset + length <= data.size) { "offset + length out of bounds $offset" }





        val completedPayloads = mutableListOf<ByteArray>()

        var position = offset

        val end = offset + length

        while (position < end) {
            if (headerBytesReceived < FrameCodec.HEADER_SIZE) {
                val remainingHeaderBytes = FrameCodec.HEADER_SIZE - headerBytesReceived
                val availibleInputBytes = end - position
                val bytesToCopy = minOf(remainingHeaderBytes, availibleInputBytes)

                System.arraycopy(data, position, headerBuffer, headerBytesReceived, bytesToCopy)

                headerBytesReceived += bytesToCopy
                position += bytesToCopy

                if (headerBytesReceived < FrameCodec.HEADER_SIZE) {
                    break
                }

                expectedPayloadSize = FrameCodec.payloadLength(headerBuffer)

                if (expectedPayloadSize <= 0 || expectedPayloadSize > FrameCodec.MAX_PAYLOAD_SIZE) {
                    hasFailed = true
                    break
                }
            }





            val remainingPayloadBytes = expectedPayloadSize - payloadBuffer.size()
            val availibleInputBytes = end - position
            val bytesToCopy = minOf(remainingPayloadBytes, availibleInputBytes)

            if (bytesToCopy < 0) {
                hasFailed = true
                break
            }


            payloadBuffer.write(data, position, bytesToCopy)
            position += bytesToCopy

            if (payloadBuffer.size() == expectedPayloadSize) {
                completedPayloads.add(payloadBuffer.toByteArray())

                payloadBuffer.reset()
                headerBytesReceived = 0
                expectedPayloadSize = 0
            }
        }

        return completedPayloads

    }

    /** Verwirft angefangene Daten und den Fehlerzustand (neue Verbindung). */
    fun reset() {
        headerBytesReceived = 0
        payloadBuffer.reset()
        expectedPayloadSize = 0
        hasFailed = false
    }
}

