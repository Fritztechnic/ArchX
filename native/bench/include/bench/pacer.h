#pragma once
// Taktgeber für gleichmäßiges Senden (z. B. 44 Hz oder 1 kHz) ohne Drift.
#include <chrono>
#include <cstdint>

namespace archx::bench {

// Zeitpunkt des k-ten Takts in Nanosekunden seit dem Start: llround(k * 1e9 / hz).
// Aus k berechnet statt aufaddiert, damit sich Rundungsfehler nicht ansammeln.
// Wirft std::invalid_argument bei hz <= 0, NaN oder unendlich.
std::int64_t TickTimeNs(double hz, std::uint64_t k);

struct TickPlan {
  std::uint64_t index = 0;       // Nummer des Takts, der jetzt ausgeführt wird
  std::int64_t deadline_ns = 0;  // sein Sollzeitpunkt (Nanosekunden seit Start); liegt er in der Vergangenheit: sofort ausführen
  std::uint64_t skipped = 0;     // Takte, die übersprungen wurden, weil wir zu spät waren
};

// Reine Planungslogik ohne Uhr und ohne Schlafen (dadurch exakt testbar).
//   Next(now_ns) liefert den nächsten auszuführenden Takt:
//   - Ist now <= Sollzeit(next) + Periode: genau dieser Takt, skipped = 0 (leicht verspätet wird er nachgeholt).
//   - Sonst (mindestens eine ganze Periode zu spät): auf den Takt springen, dessen Zeitfenster `now` enthält,
//     also index = floor(now / Periode); skipped = index - next. Es gibt KEINEN Nachhol-Stoß mit vielen Takten.
//   Danach ist next = index + 1.
class TickPlanner {
 public:
  explicit TickPlanner(double hz);   // wirft std::invalid_argument wie TickTimeNs
  TickPlan Next(std::int64_t now_ns);
  double hz() const { return hz_; }

 private:
  double hz_;
  std::uint64_t next_ = 0;
};

// Taktgeber mit echter Uhr und Schlafen. Der Start ist der Zeitpunkt der Konstruktion.
class Pacer {
 public:
  explicit Pacer(double hz);
  // Wartet bis zum nächsten Takt (steady_clock, sleep_until) und liefert den Plan. Kehrt sofort zurück, wenn der Takt
  // schon fällig ist.
  TickPlan WaitNext();
  std::int64_t start_ns() const { return start_ns_; }   // NowNs() bei der Konstruktion

 private:
  TickPlanner planner_;
  std::int64_t start_ns_;
};

}  // namespace archx::bench
