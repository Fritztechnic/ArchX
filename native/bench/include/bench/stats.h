#pragma once
// Statistik für Messreihen (Latenzen, Abstände). Alle Werte in der Einheit der Eingabe.
#include <cstddef>
#include <vector>

namespace archx::bench {

struct Summary {
  std::size_t count = 0;
  double min = 0, max = 0, mean = 0;
  double stddev = 0;                       // POPULATIONS-Standardabweichung (durch N, nicht N-1)
  double p50 = 0, p90 = 0, p99 = 0, p999 = 0;
};

// Perzentil nach der "Nearest-Rank"-Methode auf einer aufsteigend sortierten Liste:
//   p in (0, 100]: Rang = ceil(p / 100 * N), Ergebnis = sorted[Rang - 1]
//   p == 0       : sorted[0] (Minimum)
// Wirft std::invalid_argument bei leerer Liste, p < 0, p > 100 oder p == NaN.
double Percentile(const std::vector<double>& sorted_ascending, double p);

// Fasst Messwerte zusammen. Die Eingabe muss nicht sortiert sein (Kopie wird sortiert).
// Leere Eingabe: Summary mit count == 0 und allen Werten 0. NaN in der Eingabe: std::invalid_argument.
Summary Summarize(std::vector<double> samples);

}  // namespace archx::bench
