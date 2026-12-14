#pragma once
// Hilfe (fertig): Eine gemeinsame Zeitquelle für Messungen.
//
// Verwendet die MONOTONE Uhr (std::chrono::steady_clock = CLOCK_MONOTONIC unter Linux) in Nanosekunden.
// Sender (C++ oder Kotlin: System.nanoTime) und Empfänger laufen in verschiedenen Prozessen, haben aber unter Linux
// auf demselben Rechner dieselbe Uhr; deshalb sind Zeitstempel zwischen ihnen vergleichbar. Auf anderen Systemen
// (Windows, macOS) gilt das nicht. Negative Latenzen im Bericht (`negative_latency`) zeigen so ein Problem an.
#include <chrono>
#include <cstdint>

namespace archx::bench {

inline std::int64_t NowNs() {
  return std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

}  // namespace archx::bench
