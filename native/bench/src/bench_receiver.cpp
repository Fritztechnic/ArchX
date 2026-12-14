#include "../include/bench/bench_receiver.h"

#include "../include/bench/clock.h"
#include "../include/bench/probe.h"
#include "../include/bench/todo.h"
#include "../../dmx/include/link/frame_codec.h"

namespace archx::bench {

BenchReceiver::~BenchReceiver() { Stop(); }

bool BenchReceiver::Start(std::uint16_t port) {
  // ZIEL
  //   Auf 127.0.0.1 lauschen und den Empfangs-Thread starten.
  //
  // SCHRITTE
  //   1. started_ schon true -> false.
  //   2. socket, SO_REUSEADDR, bind an INADDR_LOOPBACK:port, listen(1); getsockname -> port_ (wichtig bei port == 0).
  //   3. Wecker für Stop(): pipe(), damit poll() auch während accept()/recv() aufwachen kann.
  //   4. started_ = true; thread_ = std::thread([this] { Run(); }); return true.
  //   5. Bei jedem Fehler: alles schließen, false zurückgeben (kein Leck).
  //
  // FALLEN
  //   * Nur Loopback. Eine Messung über 0.0.0.0 würde fremde Rechner mitlauschen lassen.
  //
  // TEST
  //   test_bench_loopback.cpp (start_*)
  (void)port;
  ARCHX_TODO("BenchReceiver::Start");
}

void BenchReceiver::Run() {
  // ZIEL
  //   EINE Verbindung annehmen und lesen, bis sie endet. Jede Probe mit der Empfangszeit im Recorder verbuchen.
  //
  // SCHRITTE
  //   1. poll() auf [Wecker, Listen-Socket]; Wecker -> Ende; Listen-Socket -> accept4. Danach den Listen-Socket nicht
  //      mehr beachten (nur EINE Verbindung).
  //   2. FrameDecoder decoder (aus link/frame_codec.h). Schleife: poll([Wecker, Verbindung]); recv(buf 64 KiB).
  //   3. recv == 0 oder Fehler (außer EINTR) -> fertig. Sonst: recv_ns = NowNs() DIREKT nach dem recv nehmen (vor dem
  //      Zerlegen!), dann decoder.feed(buf, n, frames).
  //   4. Für jede fertige Payload: ParseProbe; nullopt -> recorder_.OnBadProbe(); sonst recorder_.OnReceive(seq, send_ns, recv_ns).
  //      Alles unter mutex_ (Report() liest aus einem anderen Thread). first_ns_ beim ersten Treffer, last_ns_ bei jedem.
  //   5. Hat der Decoder einen Protokollfehler (decoder.failed()): recorder_.OnFramingError() und fertig.
  //   6. Am Ende: finished_ = true.
  //
  // FALLEN
  //   * Alle Rahmen eines recv() bekommen dieselbe Empfangszeit (sie kamen ja gleichzeitig an). Das ist Absicht und ehrlich:
  //     gemessen wird, wann die Bytes beim Prozess ankamen.
  //   * Report() und Run() greifen gleichzeitig auf den Recorder zu: ohne mutex_ ist das ein Datenrennen.
  //   * Die Zeit für die Auswertung (ParseProbe usw.) gehört NICHT in die Latenz: recv_ns vor dem Zerlegen nehmen.
  //
  // TEST
  //   test_bench_loopback.cpp
  ARCHX_TODO("BenchReceiver::Run");
}

bool BenchReceiver::WaitFinished(int timeout_ms) {
  // ZIEL: Auf das Ende der Verbindung warten.
  // SCHRITTE: Schleife bis timeout_ms mit kurzem Schlafen (1 ms); true, sobald finished_ gesetzt ist, sonst false.
  //           (Einfach und ausreichend; keine Bedingungsvariable nötig.)
  (void)timeout_ms;
  ARCHX_TODO("BenchReceiver::WaitFinished");
}

BenchReport BenchReceiver::Report(std::uint64_t expected_sent, const std::string& scenario) const {
  // ZIEL: Bericht über das bisher Empfangene.
  // SCHRITTE: unter mutex_: duration_s = (last_ns_ - first_ns_) / 1e9 (0, wenn weniger als zwei Ankünfte);
  //           expected = expected_sent != 0 ? expected_sent : recorder_.HighestSeqPlusOne();
  //           return recorder_.Finish(expected, duration_s, scenario);
  (void)expected_sent;
  (void)scenario;
  ARCHX_TODO("BenchReceiver::Report");
}

void BenchReceiver::Stop() {
  // ZIEL: Idempotent beenden, auch wenn der Thread gerade in poll/recv hängt. Darf nicht werfen.
  // SCHRITTE: Wenn nicht gestartet: nichts tun. Sonst Byte in wake_write_ schreiben (write() hat warn_unused_result: `if (::write(fd, &b, 1) < 0) { /* egal */ }`), thread_.join(), alle fds schließen
  //           (wake_*, listen_fd_), started_ = false.
}

}  // namespace archx::bench
