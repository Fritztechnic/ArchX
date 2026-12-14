// Programm "link_bench_rx": Empfänger der Messung. Gibt am Ende EINE JSON-Zeile mit dem Bericht aus.
//
// TODO (kleiner Rest ohne eigenen Test; wird beim Handtest geprüft):
//
// AUFRUF
//   link_bench_rx --port 46200 [--scenario dmx_1u_44hz] [--expected-sent N] [--timeout-s 60]
//
// SCHRITTE
//   1. Argumente lesen (--port Pflicht, 0..65535; --scenario Beschriftung für den Bericht, Vorgabe "unnamed";
//      --expected-sent Vorgabe 0 = höchste Nummer + 1; --timeout-s Vorgabe 60). Fehler: Meldung auf stderr, Rückgabe 2.
//   2. BenchReceiver rx; if (!rx.Start(port)) -> Meldung, Rückgabe 1.
//   3. Auf stderr "link_bench_rx wartet auf 127.0.0.1:<rx.port()>" (damit das Skript weiß, dass er bereit ist).
//   4. rx.WaitFinished(timeout_s * 1000) - false (Zeitüberschreitung): Meldung auf stderr; trotzdem berichten.
//   5. BenchReport r = rx.Report(expected_sent, scenario); std::cout << ToJson(r) << "\n"; std::cerr << ToText(r);
//   6. rx.Stop(); Rückgabe 0 (auch bei Verlusten: die Bewertung macht tools/bench_summary.py).
//
// FALLEN
//   * Das JSON gehört nach stdout, alles andere nach stderr (das Skript liest stdout).
//   * Strg+C: nicht nötig zu behandeln, die Messung ist kurz.
#include <iostream>

int main() {
  std::cerr << "link_bench_rx: noch nicht implementiert (siehe TODO in link_bench_rx.cpp)\n";
  return 1;
}
