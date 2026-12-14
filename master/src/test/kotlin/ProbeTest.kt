package archx.master.bench

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Referenzwerte: schema/testdata/bench_probe_vectors.txt (erzeugt von tools/gen_bench_probe_vectors.py, derselbe Satz wie in C++). */
private class ProbeVector(val name: String, val seq: Long, val sendNs: Long, val size: Int, val bytes: ByteArray)

private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

private val vectors: List<ProbeVector> by lazy {
    var dir: File? = File("").absoluteFile
    var file: File? = null
    while (dir != null && file == null) {
        File(dir, "schema/testdata/bench_probe_vectors.txt").takeIf { it.exists() }?.let { file = it }
        dir = dir.parentFile
    }
    val f = file ?: error("schema/testdata/bench_probe_vectors.txt nicht gefunden (vom Arbeitsverzeichnis aus nach oben gesucht)")
    f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("|") }.filter { it[0] == "probe" }.map {
        // seq steht als vorzeichenlose Zahl in der Datei: toULong().toLong() behält die Bits
        ProbeVector(it[1], it[2].toULong().toLong(), it[3].toLong(), it[4].toInt(), hex(it[5]))
    }
}

class ProbeTest {
    @Test
    fun encodeMatchesTheGoldenVectors() {
        assertTrue(vectors.isNotEmpty(), "keine Referenzwerte gefunden")
        for (v in vectors) assertContentEquals(v.bytes, Probe.encode(v.seq, v.sendNs, v.size), "Vektor ${v.name}")
    }

    @Test
    fun decodeReadsTheGoldenVectors() {
        for (v in vectors) {
            val d = assertNotNull(Probe.decode(v.bytes), "Vektor ${v.name} nicht lesbar")
            assertEquals(v.seq, d.seq, "Vektor ${v.name}: seq")
            assertEquals(v.sendNs, d.sendNs, "Vektor ${v.name}: sendNs")
        }
    }

    @Test
    fun encodeRejectsSizesOutside16To65536() {
        assertFailsWith<IllegalArgumentException> { Probe.encode(1, 1, 15) }
        assertFailsWith<IllegalArgumentException> { Probe.encode(1, 1, 0) }
        assertFailsWith<IllegalArgumentException> { Probe.encode(1, 1, Probe.MAX_SIZE + 1) }
        assertEquals(16, Probe.encode(1, 1, 16).size)
        assertEquals(Probe.MAX_SIZE, Probe.encode(1, 1, Probe.MAX_SIZE).size)
    }

    @Test
    fun thePaddingIs0xA5() {
        val p = Probe.encode(7, 9, 40)
        for (i in 16 until p.size) assertEquals(0xA5, p[i].toInt() and 0xFF)
    }

    @Test
    fun decodeRejectsTooShortInput() {
        val p = Probe.encode(1, 2, 16)
        for (n in 0 until 16) assertNull(Probe.decode(p.copyOf(n)), "Länge $n")
    }

    @Test
    fun decodeIgnoresWhateverIsAfterTheHeader() {
        val p = Probe.encode(5, 6, 64)
        for (i in 16 until p.size) p[i] = (i * 13).toByte()
        assertEquals(Probe.Decoded(5, 6), Probe.decode(p))
    }

    @Test
    fun extremeValuesSurviveARoundTrip() {
        for (seq in longArrayOf(0, 255, 256, 1L shl 32, -1L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            for (ts in longArrayOf(0, -1, 1L shl 40, Long.MIN_VALUE, Long.MAX_VALUE)) {
                assertEquals(Probe.Decoded(seq, ts), Probe.decode(Probe.encode(seq, ts, 16)), "seq=$seq ts=$ts")
            }
        }
    }
}
