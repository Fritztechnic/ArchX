#pragma once
// Sammelt beim Empfänger, was angekommen ist, und rechnet daraus den Bericht.
#include <cstdint>
#include <string>
#include <unordered_set>
#include <vector>

#include "stats.h"

namespace archx::bench {

struct BenchReport {
  std::string scenario;
  std::uint64_t sent = 0;              // erwartete Anzahl (vom Sender bzw. höchste Nummer + 1)
  std::uint64_t received = 0;          // alle OnReceive-Aufrufe, Duplikate eingerechnet
  std::uint64_t unique = 0;            // verschiedene Nummern
  std::uint64_t duplicates = 0;        // Nummer schon einmal gesehen
  std::uint64_t reordered = 0;         // neue Nummer, aber kleiner als eine schon gesehene
  std::uint64_t lost = 0;              // max(0, sent - unique)
  std::uint64_t negative_latency = 0;  // recv < send (Uhren nicht vergleichbar), nicht in latency_us enthalten
  std::uint64_t framing_errors = 0;
  std::uint64_t bad_probes = 0;        // Rahmen, die keine Probe waren (zu kurz)
  double duration_s = 0;
  Summary latency_us;                  // recv - send in Mikrosekunden, nur erste Ankunft jeder Nummer, nur >= 0
  Summary interarrival_us;             // Abstand zwischen zwei aufeinanderfolgenden Ankünften (Ankunftsreihenfolge), >= 0
  double jitter_us = 0;                // Standardabweichung der Latenzen (= latency_us.stddev)
};

class LatencyRecorder {
 public:
  // Eine angekommene Probe. recv_ns kommt vom Aufrufer (Uhr: clock.h), damit Tests die Zeit vorgeben können.
  void OnReceive(std::uint64_t seq, std::int64_t send_ns, std::int64_t recv_ns);
  void OnBadProbe() { ++bad_probes_; }
  void OnFramingError() { ++framing_errors_; }

  // Bericht über alles bisher Gesehene. expected_sent: wie viele der Sender geschickt hat.
  BenchReport Finish(std::uint64_t expected_sent, double duration_s, const std::string& scenario) const;

  // Höchste bisher gesehene Nummer + 1 (0, wenn nichts ankam). Brauchbar als expected_sent, wenn der Sender es nicht verrät.
  std::uint64_t HighestSeqPlusOne() const { return received_ == 0 ? 0 : highest_seq_ + 1; }

 private:
  // TODO: Zustand. Vorschlag: gesehene Nummern (unordered_set), höchste Nummer, Latenzliste (double, µs),
  //       Liste der Ankunftsabstände (double, µs), letzte Ankunftszeit.
  std::uint64_t received_ = 0;
  std::uint64_t highest_seq_ = 0;
  std::uint64_t duplicates_ = 0;
  std::uint64_t reordered_ = 0;
  std::uint64_t negative_latency_ = 0;
  std::uint64_t bad_probes_ = 0;
  std::uint64_t framing_errors_ = 0;
  std::unordered_set<std::uint64_t> seen_;
  std::vector<double> latencies_us_;
  std::vector<double> interarrival_us_;
  bool have_last_ = false;
  std::int64_t last_recv_ns_ = 0;
};

}  // namespace archx::bench
