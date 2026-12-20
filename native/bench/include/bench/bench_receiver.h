#pragma once
// Empfänger der Messung: lauscht auf 127.0.0.1, nimmt EINE Verbindung an, liest Rahmen und füttert den LatencyRecorder.
#include <atomic>
#include <mutex>
#include <cstdint>
#include <string>
#include <thread>

#include "recorder.h"

namespace archx::bench {

class BenchReceiver {
 public:
  BenchReceiver() = default;
  ~BenchReceiver();   // ruft Stop()
  BenchReceiver(const BenchReceiver&) = delete;
  BenchReceiver& operator=(const BenchReceiver&) = delete;

  // port 0 = das System wählt. false, wenn der Port nicht gebunden werden kann oder schon gestartet wurde.
  bool Start(std::uint16_t port = 0);
  std::uint16_t port() const { return port_; }

  // Wartet, bis die Verbindung beendet ist (Sender hat geschlossen, Fehler oder Framing-Fehler). true, wenn das innerhalb
  // von timeout_ms geschah.
  bool WaitFinished(int timeout_ms);

  // Bericht über alles Empfangene. expected_sent == 0: LatencyRecorder::HighestSeqPlusOne() verwenden.
  // duration_s = Zeit zwischen erster und letzter Ankunft (0 bei weniger als zwei Ankünften).
  BenchReport Report(std::uint64_t expected_sent, const std::string& scenario) const;

  // Idempotent; beendet den Thread auch bei blockierendem accept/read (< 1 s).
  void Stop();

 private:
  void Run();   // Empfangs-Thread

  // TODO: eigene Member. Vorschlag: Listen-Socket, Wecker (Pipe) für Stop(), Thread, atomic<bool> finished_,
  //       LatencyRecorder, erste/letzte Ankunftszeit, ein Mutex für den Zugriff auf den Recorder aus Report().
  std::uint16_t port_ = 0;
  std::thread thread_;
  std::atomic<bool> finished_{false};
  std::atomic<bool> started_{false};
  int listen_fd_ = -1;
  int wake_read_ = -1, wake_write_ = -1;
  mutable std::mutex mutex_;
  LatencyRecorder recorder_;
  std::int64_t first_ns_ = 0, last_ns_ = 0;
  std::uint64_t received_count_ = 0;
};

}  // namespace archx::bench
