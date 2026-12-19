package archx.master.bench

import archx.master.dmxlink.FrameCodec
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.locks.LockSupport
import javax.xml.catalog.CatalogFeatures.defaults
import kotlin.system.exitProcess

/**
 * Sender der Messung auf der JVM-Seite (Gegenstück zu native/bench/tools/link_bench_tx.cpp), damit auch der Weg
 * JVM -> TCP -> C++ gemessen wird (Garbage Collector, JIT). Der Empfänger ist dasselbe C++-Programm `link_bench_rx`.
 * Ein Strom je Lauf (die gemischten Szenarien gibt es nur in C++).
 */
data class BenchTxOptions(
    val host: String = "127.0.0.1",
    val port: Int,
    val size: Int = 520,
    val hz: Double = 44.0,
    val burst: Int = 1,
    val batched: Boolean = false,
    val seconds: Double = 10.0,
    val nodelay: Boolean = true,
)

data class BenchTxResult(
    val connected: Boolean,
    val error: String,
    val sent: Long,
    val skippedTicks: Long,
    val durationS: Double,
)

object LinkBenchTx {
    /** Ergebnis von [parseArgs]. */
    sealed interface Args {
        data class Run(val options: BenchTxOptions) : Args
        data object Help : Args
        data class Invalid(val message: String) : Args
    }

    /**
     * ZIEL
     *   Kommandozeile -> [BenchTxOptions], ohne Ausnahme, mit klaren Meldungen.
     *
     * OPTIONEN
     *   --port N (Pflicht, 1..65535)   --host H (nicht leer)   --size N (16..65536)   --hz X (> 0, endlich, <= 100000)
     *   --burst N (>= 1)   --batched on|off   --seconds X (> 0)   --nodelay on|off   --help / -h
     *
     * EIN-/AUSGABE (Beispiele)
     *   arrayOf("--port", "46200")                          -> Run(BenchTxOptions(port = 46200)) mit allen Vorgaben
     *   arrayOf("--port", "46200", "--burst", "64", "--batched", "on", "--hz", "44") -> Run(... burst = 64, batched = true ...)
     *   arrayOf()                                           -> Invalid("--port fehlt")
     *   arrayOf("--port", "46200", "--size", "15")          -> Invalid("--size: ...")
     *
     * SCHRITTE / FALLEN: wie MasterConfig.parse (Wert im nächsten Argument, die letzte Angabe gewinnt, die Meldung nennt die
     * Option, toIntOrNull/toDoubleOrNull statt toInt/toDouble). Zusätzlich: toDoubleOrNull akzeptiert "NaN" und "Infinity":
     * mit isFinite() abfangen. "on"/"off" sind die einzigen gültigen Werte für die Schalter.
     *
     * TEST: LinkBenchTxTest (parse_*)
     */
    fun parseArgs(args: Array<String>): Args {
        var host: String? = null
        var port: Int? = null
        var size: Int? = null
        var hz: Double? = null
        var burst: Int? = null
        var batched: Boolean? = null
        var seconds: Double? = null
        var nodelay: Boolean? = null

        var i = 0
        while (i < args.size) {
            val opt = args[i]
            if (opt == "-h" || opt == "--help"){
                return Args.Help
            }

            fun nextValue(): String? = if (i+1 < args.size) args[++i] else null

            when (opt) {
                "--host" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--host: Value missing")
                    if (v.isBlank()) return Args.Invalid("--host: Value is blank")
                    host = v
                }
                "--port" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--port: Value missing")
                    val p = v.toIntOrNull()
                        ?: return Args.Invalid("--port: Invalid Intger: $v")
                    if (p !in 1..65535) return Args.Invalid("--port: Value must be between 1 to 65535")
                    port = p
                }
                "--size" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--size: Value missing")
                    val s = v.toIntOrNull()
                        ?: return Args.Invalid("--size: Invalid Intger: $v")
                    if (s !in 16..65536) return Args.Invalid("--size: Value must be between 16 to 65536")
                    size = s
                }
                "--hz" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--hz: Value missing")
                    val h = v.toDoubleOrNull()
                        ?: return Args.Invalid("--hz: Invalid Double: $v")
                    if (!h.isFinite() || h <= 0.0 || h > 100_000.0) return Args.Invalid("--hz: must be finite, bigger than 0 and smaller than 100_000.0")
                    hz = h
                }
                "--burst" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--burst: Value missing")
                    val b = v.toIntOrNull()
                        ?: return Args.Invalid("--burst: Invalid Integer: $v")
                    if (b < 1) return Args.Invalid("--burst: Value must be bigger or equal to 1")
                    burst = b
                }
                "--batched" -> {
                    val v = nextValue()
                    ?: return Args.Invalid("--batched: Value missing")
                    batched = parseSwitch(v)
                        ?: return Args.Invalid("--batched: expects 'on' or 'off'")
                }
                "--seconds" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--seconds: Value missing")
                    val sec = v.toDoubleOrNull()
                        ?:  return Args.Invalid("--seconds: Invalid Double: $v")
                    if (!sec.isFinite() || sec <= 0.0) return Args.Invalid("--seconds: must be bigger than zero and finite")
                    seconds = sec
                }
                "--nodelay" -> {
                    val v = nextValue()
                        ?: return Args.Invalid("--nodelay: Value missing")
                    nodelay = parseSwitch(v)
                        ?: return Args.Invalid("--nodelay: expects 'on' or 'off'")
                }
                else -> return Args.Invalid("Invalid Option: $opt")

            }
            i++
        }
        val resolvedPort = port
            ?:return Args.Invalid("--port: port missing")
        val defaults = BenchTxOptions(port = resolvedPort)

        return Args.Run(
            defaults.copy(
                host = host
                    ?: defaults.host,
                size = size
                    ?: defaults.size,
                hz = hz
                    ?: defaults.hz,
                burst = burst
                    ?: defaults.burst,
                batched = batched
                    ?: defaults.batched,
                seconds = seconds
                    ?: defaults.seconds,
                nodelay = nodelay
                    ?:defaults.nodelay,
            )
        )

    }

    private fun parseSwitch(value: String): Boolean? = when (value) {
        "on" -> true
        "off" -> false
        else -> null
    }

    /**
     * ZIEL
     *   Wie RunSender in C++: [options] als Strom auf die Leitung schicken, jede Nachricht als Rahmen
     *   (FrameCodec.encode) mit einer Probe (Probe.encode(seq, System.nanoTime(), size)).
     *
     * SCHRITTE
     *   1. Socket verbinden (127.0.0.1:port, Timeout 2 s). Fehler -> BenchTxResult(connected = false, error = ...), keine Ausnahme.
     *   2. socket.tcpNoDelay = options.nodelay.   (Das ist DIE Einstellung, um die es bei der Messung geht.)
     *   3. Takte planen: Sollzeit des k-ten Takts = start + k * 1e9 / hz (aus k berechnet, nicht aufaddiert). Ist der Takt mehr
     *      als eine Periode zu spät, auf den aktuellen Takt springen und die übersprungenen zählen (skippedTicks), nie nachholen.
     *   4. Warten bis zur Sollzeit: LockSupport.parkNanos(Sollzeit - jetzt) in einer Schleife (parkNanos kann früher
     *      zurückkehren). Thread.sleep hat nur Millisekunden-Auflösung und ist für 1 kHz zu grob.
     *   5. Pro Takt `burst` Nachrichten mit fortlaufender seq (ab 0, ohne Lücke):
     *        nicht batched: je Nachricht Probe mit System.nanoTime() VOR dem write, ein write + flush je Nachricht;
     *        batched:       ein Zeitstempel für alle, alle Rahmen in einen ByteArrayOutputStream, ein write + flush.
     *   6. Nach options.seconds: socket.shutdownOutput() und schließen (der Empfänger sieht EOF).
     *
     * FALLEN
     *   * Den Ausgabestrom NICHT mit `.use {}` je Takt schließen (das schließt den Socket, vgl. den Fehler im DmxLinkClient).
     *   * Aufwärmen: Die ersten Sekunden einer JVM sind langsamer (JIT). Das gehört bewusst in die Messung, aber ein
     *     zusätzlicher kurzer Lauf davor (--seconds 2 verwerfen) macht die Zahlen stabiler; das erledigt tools/run_bench.sh.
     *   * Kein Boxing/keine Allokation im heißen Pfad, soweit vermeidbar (ein ByteArray je Nachricht ist in Ordnung).
     *
     * TEST: LinkBenchTxTest (run_*)
     */
    fun run(options: BenchTxOptions): BenchTxResult {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(options.host, options.port), 2_000)
        }catch (e: Exception) {
            runCatching { socket.close() }
            return BenchTxResult(
                connected = false,
                error = e.message
                    ?: e.javaClass.simpleName,
                sent = 0L,
                skippedTicks = 0L,
                durationS = 0.0,
            )
        }

        var sent = 0L
        var skippedTicks = 0L
        val startNs = System.nanoTime()

        try {
            socket.tcpNoDelay = options.nodelay
            val out = socket.getOutputStream()

            val periodNs = 1_000_000_000.0 / options.hz
            val endNs = startNs + (options.seconds * 1_000_000_000).toLong()
            val batchBuffer = if (options.batched) ByteArrayOutputStream(options.burst * (options.size + 16)) else null


            var tick = 0L
            while (true) {
                val targetNs = startNs + (tick * periodNs).toLong()
                if (targetNs >= endNs) break

                while (true) {
                    val remaining = targetNs - System.nanoTime()
                    if (remaining <= 0L) break
                    LockSupport.parkNanos(remaining)
                }

                val afterWaitsNs = System.nanoTime()
                val latensNs = afterWaitsNs - targetNs
                if (latensNs > periodNs) {
                    val missed = (latensNs / periodNs).toLong()
                    skippedTicks += missed
                    tick += missed
                    if (startNs + (tick * periodNs).toLong() >= endNs) break
                }

                if (options.batched && batchBuffer != null) {
                    batchBuffer.reset()
                    val ts = System.nanoTime()
                    for (b in 0 until options.burst) {
                        val payload = Probe.encode(sent, ts, options.size)
                        val frame = FrameCodec.encode(payload)
                        batchBuffer.write(frame)
                        sent++
                    }
                    batchBuffer.writeTo(out)
                    out.flush()
                } else {
                    for (b in 0 until options.burst) {
                        val ts = System.nanoTime()
                        val payload = Probe.encode(sent, ts, options.size)
                        val frame = FrameCodec.encode(payload)
                        out.write(frame)
                        out.flush()
                        sent++
                    }
                }
                tick++
            }
            runCatching { socket.shutdownOutput() }
            val durationS = (System.nanoTime() - startNs ) /  1_000_000_000.0
            return BenchTxResult(
                connected = true,
                error = "",
                sent = sent,
                skippedTicks = skippedTicks,
                durationS = durationS,
            )
        }catch (e: Exception) {
            val durationS = (System.nanoTime() - startNs ) /  1_000_000_000.0
            return BenchTxResult(
                connected = true,
                error = e.message
                    ?:e.javaClass.simpleName,
                sent = sent,
                skippedTicks = skippedTicks,
                durationS = durationS,
            )
        }finally {
            runCatching { socket.close() }
        }
    }
}

/**
 * Programm: `./gradlew -q benchTx --args="--port 46200 --size 520 --hz 44 --burst 64 --seconds 10"`
 * (Gradle-Aufgabe siehe docs/step-3-1.md). Gibt am Ende eine JSON-Zeile aus, wie link_bench_tx:
 *   {"scenario":"kotlin","sent":N,"skipped_ticks":N,"duration_s":F,"nodelay":true|false}
 *
 * TODO: parseArgs -> Help: Hilfe drucken; Invalid: Meldung auf System.err, exitProcess(2); Run: run(...), bei
 *       !connected Meldung auf System.err und exitProcess(1), sonst die JSON-Zeile auf stdout (nur stdout, alles andere stderr).
 */
fun main(args: Array<String>) {
    when (val parsed = LinkBenchTx.parseArgs(args)) {
        is LinkBenchTx.Args.Help -> {
            println(
                """
                Verwendung: LinkBenchTx --port N [OPTIONEN]
                  --port N          Destination-Port (Has to be, 1..65535)
                  --host H          Destination-Host (Standard: 127.0.0.1)
                  --size N          Payload size in Bytes (16..65536, Standard: 520)
                  --hz X            Clock rate in Hz (> 0..100000, Standard: 44.0)
                  --burst N         Messages per Tick (>= 1, Standard: 1)
                  --batched on|off  All Burst-Messages send bundled together (Standard: off)
                  --seconds X       Measurement duration in seconds (> 0, Standard: 10.0)
                  --nodelay on|off  set TCP_NODELAY  (Standard: on)
                  --help, -h        Show help
                """.trimIndent()
            )
        }

        is LinkBenchTx.Args.Invalid -> {
            System.err.println(parsed.message)
            exitProcess(2)
        }

        is LinkBenchTx.Args.Run -> {
            val result = LinkBenchTx.run(parsed.options)
            if (!result.connected){
                System.err.println("Connection to ${parsed.options.host}:${parsed.options.port} failed: ${result.error}")
                exitProcess(1)
            }
            if (result.error.isNotEmpty()) {
                System.err.println("Error during sending: ${result.error}")
            }

            val durationFormatted = String.format(Locale.US, "%.6f", result.durationS)
            println(
                    """{"scenario":"kotlin","sent":${result.sent},"skipped_ticks":${result.skippedTicks},"duration_s":$durationFormatted,"nodelay":${parsed.options.nodelay}}"""
            )
        }
    }


}
