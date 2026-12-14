#include "../include/bench/report.h"

#include <cstdio>

#include "../include/bench/todo.h"

namespace archx::bench {

// Hilfe (fertig).
std::string Fixed3(double v) {
  char buf[64];
  std::snprintf(buf, sizeof buf, "%.3f", v);
  std::string s(buf);
  for (char& c : s) {
    if (c == ',') c = '.';   // auch bei deutscher Spracheinstellung des Prozesses
  }
  return s;
}

std::string ToJson(const BenchReport& r) {
  // ZIEL
  //   Den Bericht als EINE JSON-Zeile ausgeben, die tools/bench_summary.py lesen kann.
  //
  // EIN-/AUSGABE (Beispiel, hier mit Zeilenumbrüchen nur zur Lesbarkeit; die echte Ausgabe ist EINE Zeile ohne Leerzeichen)
  //   {"scenario":"x","sent":4,"received":3,"unique":2,"duplicates":1,"reordered":0,"lost":2,"negative_latency":0,
  //    "framing_errors":0,"bad_probes":0,"duration_s":1.500,"jitter_us":50.000,
  //    "latency_us":{"count":2,"min":100.000,"max":200.000,"mean":150.000,"stddev":50.000,"p50":100.000,"p90":200.000,"p99":200.000,"p999":200.000},
  //    "interarrival_us":{ ...gleiche Schlüssel... }}
  //
  // SCHRITTE
  //   1. Hilfsfunktion für Texte: maskiert " -> \", \ -> \\, \n -> \n, \r -> \r, \t -> \t und andere Zeichen < 0x20 als \u00XX
  //      (vier Hexziffern, klein geschrieben).
  //   2. Hilfsfunktion für eine Summary: {"count":N,"min":F,"max":F,"mean":F,"stddev":F,"p50":F,"p90":F,"p99":F,"p999":F}
  //      mit F = Fixed3(...), count als Ganzzahl.
  //   3. Alles in der festen Schlüsselreihenfolge aus report.h aneinanderhängen (std::string, kein Streamen mit Locale).
  //
  // FALLEN
  //   * Ganzzahlen (uint64_t) mit std::to_string, nicht über double (ab 2^53 geht sonst Genauigkeit verloren).
  //   * NaN/unendlich kommt bei sauberen Messwerten nicht vor; wenn doch, Fixed3 würde "nan" schreiben und das JSON
  //     ungültig machen. Behandle es mit "null" oder lass es bewusst so und schreibe das als Kommentar.
  //
  // TEST
  //   test_bench_report.cpp (Gold-String).
  (void)r;
  ARCHX_TODO("ToJson");
}

std::string ToText(const BenchReport& r) {
  // ZIEL
  //   Eine lesbare Zusammenfassung für das Terminal.
  //
  // MUSS ENTHALTEN: r.scenario, "lost", "jitter", "p50", "p99", "max" (die Tests suchen danach; der Rest ist frei).
  //
  // SCHRITTE (Vorschlag)
  //   Zeile 1: Szenario und Dauer; Zeile 2: gesendet/empfangen/verloren/Duplikate/umsortiert;
  //   Zeile 3: Latenz in µs mit p50, p90, p99, p999, max; Zeile 4: Jitter und Ankunftsabstand p99.
  //   Mit Fixed3 formatieren.
  //
  // TEST
  //   test_bench_report.cpp
  (void)r;
  ARCHX_TODO("ToText");
}

}  // namespace archx::bench
