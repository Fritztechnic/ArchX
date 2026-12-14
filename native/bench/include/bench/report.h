#pragma once
#include <string>

#include "recorder.h"

namespace archx::bench {

// Hilfe (fertig): Zahl mit genau 3 Nachkommastellen und Punkt als Trenner, unabhängig von der Spracheinstellung.
std::string Fixed3(double v);

// Genau EIN Zeilen-JSON ohne Leerzeichen, Schlüssel in dieser festen Reihenfolge:
//   scenario, sent, received, unique, duplicates, reordered, lost, negative_latency, framing_errors, bad_probes,
//   duration_s, jitter_us, latency_us, interarrival_us
// Zahlen: Ganzzahlen ohne Nachkommastellen, Kommazahlen über Fixed3. Verschachtelte Objekte haben die Schlüssel
//   count, min, max, mean, stddev, p50, p90, p99, p999 (in dieser Reihenfolge).
// Texte werden mit \" , \\ und \n, \r, \t und \u00XX für übrige Steuerzeichen (< 0x20) maskiert.
std::string ToJson(const BenchReport& r);

// Lesbarer Text mit mehreren Zeilen für das Terminal (Format frei, aber: enthält den Szenarionamen und die Wörter
// "p50", "p99", "max", "lost" und "jitter").
std::string ToText(const BenchReport& r);

}  // namespace archx::bench
