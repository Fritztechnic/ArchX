// Programm "link_bench_tx": Sender der Messung. Gibt am Ende EINE JSON-Zeile mit dem Ergebnis des Senders aus.
//
// TODO (kleiner Rest ohne eigenen Test; wird beim Handtest geprüft):
//
// AUFRUF
//   link_bench_tx --scenario dmx_64u_44hz_burst --port 46200 [--host 127.0.0.1] [--seconds 10] [--nodelay on|off]
//   link_bench_tx --list              (alle Szenarien mit Namen und Beschreibung ausgeben, Rückgabe 0)
//
// SCHRITTE
//   1. Argumente lesen. --scenario Pflicht und muss in BuiltinScenarios() stehen (FindScenario), sonst Meldung mit
//      den gültigen Namen und Rückgabe 2. --port Pflicht. --nodelay on (Vorgabe) oder off, alles andere Fehler.
//   2. SenderOptions füllen, SenderResult r = RunSender(*scenario, options).
//   3. !r.connected: Meldung auf stderr, Rückgabe 1.
//   4. stdout: {"scenario":"<name>","sent":N,"skipped_ticks":N,"duration_s":F,"nodelay":true|false}  (Fixed3 für F)
//   5. Rückgabe 0.
//
// FALLEN
//   * Der Empfänger muss VOR dem Sender laufen (das Skript tools/run_bench.sh sorgt dafür).
//   * skipped_ticks > 0 heißt: Der Sender selbst kam nicht hinterher. Dann sagt die Messung etwas über den Sender, nicht
//     über die Leitung; bench_summary.py markiert so eine Zeile.
#include <iostream>

int main() {
  std::cerr << "link_bench_tx: noch nicht implementiert (siehe TODO in link_bench_tx.cpp)\n";
  return 1;
}
