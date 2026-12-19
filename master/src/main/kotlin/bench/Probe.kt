package archx.master.bench

import java.io.ByteArrayOutputStream

/**
 * Mess-Nachricht ("Probe") der Leitungsmessung, byte-genau wie native/bench/include/bench/probe.h.
 *
 * Aufbau (little-endian), Referenzwerte in schema/testdata/bench_probe_vectors.txt:
 *   Byte  0..7   seq      (ULong; hier als Long, die Bytes sind identisch)
 *   Byte  8..15  sendNs   (Long, Zeitstempel von System.nanoTime())
 *   Byte 16..    Füllbytes 0xA5
 *
 * Uhr: System.nanoTime() und die steady_clock des C++-Empfängers sind unter Linux auf demselben Rechner dieselbe Uhr
 * (CLOCK_MONOTONIC). Unter Windows oder macOS gilt das nicht: Dann zeigt der Bericht negative Latenzen.
 */
object Probe {
    const val HEADER_SIZE = 16
    const val MAX_SIZE = 65_536

    data class Decoded(val seq: Long, val sendNs: Long)

    /**
     * ZIEL
     *   Eine Probe der Gesamtgröße [size] bauen.
     *
     * EIN-/AUSGABE (Beispiele; alle Bytes in bench_probe_vectors.txt)
     *   encode(1, 1_000_000, 16)  -> 01 00 00 00 00 00 00 00 | 40 42 0f 00 00 00 00 00
     *   encode(0, 0, 520)         -> 16 Nullbytes, danach 504 x 0xA5
     *   encode(0, 0, 15)          -> IllegalArgumentException
     *
     * SCHRITTE
     *   1. require(size in HEADER_SIZE..MAX_SIZE).
     *   2. val out = ByteArray(size) { 0xA5.toByte() }
     *   3. for (i in 0 until 8) { out[i] = (seq ushr (8 * i)).toByte(); out[8 + i] = (sendNs ushr (8 * i)).toByte() }
     *      (ushr, nicht shr: bei negativen Zahlen füllt shr mit Einsen auf; toByte() schneidet auf das niedrigste Byte ab.)
     *
     * FALLEN
     *   * seq = -1L (alle Bits gesetzt) muss als 8 x 0xFF ankommen: der größte uint64 im C++-Test.
     *   * ByteBuffer.order(ByteOrder.LITTLE_ENDIAN) geht auch, dann aber Füllbytes danach setzen.
     *
     * TEST: ProbeTest
     */
    fun encode(seq: Long, sendNs: Long, size: Int): ByteArray {
        require(size in HEADER_SIZE..MAX_SIZE){
            "Probe size must be in $HEADER_SIZE..$MAX_SIZE, got $size"
        }
        val out = ByteArray(size){0xA5.toByte()}
        for(i in 0 until 8){
            out[i] = (seq ushr (8 * i)).toByte()
            out[i + 8] = (sendNs ushr (8 * i)).toByte()
        }
        return out
    }

    /**
     * Das Gegenstück: liest seq und sendNs; null, wenn [payload] kürzer als [HEADER_SIZE] ist.
     * Das Füllmaterial wird nicht geprüft.
     *
     * SCHRITTE: Schleife über 0..7: seq = seq or ((payload[i].toLong() and 0xFF) shl (8 * i)), ebenso sendNs mit Byte 8 + i.
     * FALLE: `and 0xFF` vor dem Schieben, sonst wird ein negatives Byte vorzeichenerweitert und verfälscht alle höheren Bytes.
     *
     * TEST: ProbeTest
     */
    fun decode(payload: ByteArray): Decoded? {
        if (payload.size < HEADER_SIZE) return null

        var seq = 0L
        var sendNs = 0L
        for(i in 0 until 8){
            val shift = 8 * i
            seq = seq or ((payload[i].toLong() and 0xFFL) shl shift)
            sendNs = sendNs or ((payload[i + 8].toLong() and 0xFFL) shl shift)
        }
        return Decoded(seq = seq, sendNs = sendNs)
    }
}
