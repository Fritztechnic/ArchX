package archx.master.bench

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
        TODO("LinkBenchTx.parseArgs")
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
        TODO("LinkBenchTx.run")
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
    System.err.println("LinkBenchTx: noch nicht implementiert (siehe TODO in LinkBenchTx.kt) - Argumente: ${args.joinToString(" ")}")
}
