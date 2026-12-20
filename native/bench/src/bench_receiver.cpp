#include "../include/bench/bench_receiver.h"

#include <netinet/in.h>
#include <sys/socket.h>
#include <poll.h>
#include <unistd.h>
#include <cerrno>
#include <vector>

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

    if (started_ ) {
      return false;
    }

    int listen_fd = -1;
    int wake_fds[2] = {-1, -1};

    auto cleanup = [&]() {
      if (listen_fd >= 0) {
        ::close(listen_fd);
      }

      if (wake_fds[0] >= 0) {
        ::close(wake_fds[0]);
      }

      if (wake_fds[1] >= 0) {
        ::close(wake_fds[1]);
      }
    };

    listen_fd = ::socket(AF_INET, SOCK_STREAM, 0);
    if (listen_fd < 0) {
      return false;
    }

  int opt = 1;
  if (::setsockopt(listen_fd, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt)) < 0) {
    cleanup();
    return false;
  }

  sockaddr_in addr{};
  addr.sin_family = AF_INET;
  addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
  addr.sin_port = htons(port);

  if (::bind(listen_fd, reinterpret_cast<const sockaddr*>(&addr), sizeof(addr)) < 0) {
    cleanup();
    return false;
  }

  if (::listen(listen_fd, 1) < 0) {
    cleanup();
    return false;
  }

  sockaddr_in bound_addr{};
  socklen_t addr_len = sizeof(bound_addr);
  if (::getsockname(listen_fd, reinterpret_cast<sockaddr*>(&bound_addr), &addr_len) < 0) {
    cleanup();
    return false;
  }

  if (::pipe(wake_fds) < 0) {
    cleanup();
    return false;
  }

  {
      std::lock_guard<std::mutex> lock(mutex_);
      recorder_ = LatencyRecorder{};
      first_ns_ = 0;
      last_ns_ = 0;
      received_count_ = 0;
  }

  listen_fd_ = listen_fd;
  wake_read_ = wake_fds[0];
  wake_write_ = wake_fds[1];
  port_ = ntohs(bound_addr.sin_port);
  finished_ = false;
  started_ = true;

  try {
    thread_ = std::thread([this] {Run();});
  }catch (...) {
    started_ = false;
    listen_fd_ = -1;
    wake_read_ = -1;
    wake_write_ = -1;
    port_ = 0;
    cleanup();
    return false;
  }

return true;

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

  int client_fd = -1;

  // Garantiert, dass am Ende von Run() (egal durch welchen Pfad) der Client-Socket
  // geschlossen und finished_ auf true gesetzt wird.
  struct ScopeGuard {
    int& fd;
    std::atomic<bool>& finished;
    ~ScopeGuard() {
      if (fd >= 0) {
        ::close(fd);
      }
      finished = true;
    }
  } guard{client_fd, finished_};

  // --- SCHRITT 1: Auf Wecker oder genau EINE eingehende Verbindung warten ---
  while (true) {
    pollfd pfds[2]{};
    pfds[0].fd = wake_read_;
    pfds[0].events = POLLIN;
    pfds[1].fd = listen_fd_;
    pfds[1].events = POLLIN;

    int ret = ::poll(pfds, 2, -1);
    if (ret < 0) {
      if (errno == EINTR) continue;
      return;
    }

    // Wecker ausgelöst -> Stop() wurde gerufen
    if (pfds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
      return;
    }

    // Eingehende Verbindung auf dem Listen-Socket
    if (pfds[1].revents & (POLLIN | POLLERR)) {
      client_fd = ::accept4(listen_fd_, nullptr, nullptr, SOCK_CLOEXEC);
      if (client_fd < 0) {
        if (errno == EINTR) continue;
        return;
      }
      break;  // Verbindung steht -> Listen-Socket wird ab hier ignoriert
    }
  }

  // --- SCHRITT 2: Daten empfangen, dekodieren und messen ---
  dmx::link::FrameDecoder decoder;  // Ggf. Namespace anpassen (z. B. archx::dmx::FrameDecoder)
  std::vector<std::uint8_t> buf(64 * 1024);  // 64 KiB Puffer

  while (true) {
    pollfd pfds[2]{};
    pfds[0].fd = wake_read_;
    pfds[0].events = POLLIN;
    pfds[1].fd = client_fd;
    pfds[1].events = POLLIN;

    int ret = ::poll(pfds, 2, -1);
    if (ret < 0) {
      if (errno == EINTR) continue;
      return;
    }

    // Wecker ausgelöst -> sofort abbrechen
    if (pfds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
      return;
    }

    // Daten oder Verbindungsabbruch auf dem Client-Socket
    if (pfds[1].revents & (POLLIN | POLLHUP | POLLERR)) {
      ssize_t n = ::recv(client_fd, buf.data(), buf.size(), 0);
      if (n < 0) {
        if (errno == EINTR) continue;
        return;
      }
      if (n == 0) {
        // Sender hat die Verbindung regulär geschlossen -> fertig
        return;
      }

      // SCHRITT 3: Zeitstempel DIREKT nach recv() nehmen, vor jeder Verarbeitung!
      const std::int64_t recv_ns = NowNs();

      // Frames aus den gelesenen Bytes extrahieren
      // (Hinweis: Je nach Signatur deiner frame_codec.h heißt der Typ ggf. std::vector<std::vector<std::uint8_t>>
      //  oder std::vector<Bytes>. Passe den Typ von 'frames' bei Bedarf an.)
      std::vector<std::vector<std::uint8_t>> frames;
      decoder.feed(buf.data(), static_cast<std::size_t>(n), frames);

      // SCHRITT 4 & 5: Unter Mutex im Recorder verbuchen
      std::lock_guard<std::mutex> lock(mutex_);

      for (const auto& payload : frames) {
        auto probe = ParseProbe(payload.data(), payload.size());
        if (!probe.has_value()) {
          recorder_.OnBadProbe();
        } else {
          // Hinweis: Passe probe->seq und probe->send_ns an die exakten Feldnamen aus probe.h an
          recorder_.OnReceive(probe->seq, probe->send_ns, recv_ns);
          ++received_count_;
          if (first_ns_ == 0) {
            first_ns_ = recv_ns;
          }
          last_ns_ = recv_ns;
        }
      }

      if (decoder.failed()) {
        recorder_.OnFramingError();
        return;
      }
    }
  }
}

bool BenchReceiver::WaitFinished(int timeout_ms) {
  // ZIEL: Auf das Ende der Verbindung warten.
  // SCHRITTE: Schleife bis timeout_ms mit kurzem Schlafen (1 ms); true, sobald finished_ gesetzt ist, sonst false.
  //           (Einfach und ausreichend; keine Bedingungsvariable nötig.)
  if (finished_) {
    return true;
  }

  const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeout_ms);
  while (std::chrono::steady_clock::now() < deadline) {
    if (finished_) {
      return true;
    }
    std::this_thread::sleep_for(std::chrono::milliseconds(1));
  }
  return finished_.load();

}

BenchReport BenchReceiver::Report(std::uint64_t expected_sent, const std::string& scenario) const {
  // ZIEL: Bericht über das bisher Empfangene.
  // SCHRITTE: unter mutex_: duration_s = (last_ns_ - first_ns_) / 1e9 (0, wenn weniger als zwei Ankünfte);
  //           expected = expected_sent != 0 ? expected_sent : recorder_.HighestSeqPlusOne();
  //           return recorder_.Finish(expected, duration_s, scenario)
  std::lock_guard<std::mutex> lock(mutex_);

  double duration_s = 0.0;
  if (received_count_ >= 2) {
    duration_s = static_cast<double>(last_ns_ - first_ns_) /1e9;
  }

  const std::uint64_t expected =
      (expected_sent != 0) ? expected_sent : recorder_.HighestSeqPlusOne();

  return recorder_.Finish(expected, duration_s, scenario);
}

void BenchReceiver::Stop() {
  // ZIEL: Idempotent beenden, auch wenn der Thread gerade in poll/recv hängt. Darf nicht werfen.
  // SCHRITTE: Wenn nicht gestartet: nichts tun. Sonst Byte in wake_write_ schreiben (write() hat warn_unused_result: `if (::write(fd, &b, 1) < 0) { /* egal */ }`), thread_.join(), alle fds schließen
  //           (wake_*, listen_fd_), started_ = false.
  if (!started_) {
    return;
  }

  // 1. Thread über die Pipe wecken
  if (wake_write_ >= 0) {
    const std::uint8_t b = 1;
    if (::write(wake_write_, &b, 1) < 0) {
      // Egal: Falls die Pipe schon voll oder geschlossen ist, endet Run() ohnehin
    }
  }

  // 2. Auf sauberes Ende des Threads warten
  if (thread_.joinable()) {
    thread_.join();
  }

  // 3. Alle File Descriptors schließen und auf -1 zurücksetzen
  if (wake_read_ >= 0) {
    ::close(wake_read_);
    wake_read_ = -1;
  }
  if (wake_write_ >= 0) {
    ::close(wake_write_);
    wake_write_ = -1;
  }
  if (listen_fd_ >= 0) {
    ::close(listen_fd_);
    listen_fd_ = -1;
  }

  started_ = false;
}

}  // namespace archx::bench
