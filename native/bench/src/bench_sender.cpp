#include "../include/bench/bench_sender.h"

#include "../include/bench/clock.h"
#include "../include/bench/pacer.h"
#include "../include/bench/probe.h"
#include "../include/bench/todo.h"
// Rahmenbildung der Link-Leitung wiederverwenden (4 Bytes Länge + Payload):
#include "../../dmx/include/link/frame_codec.h"

namespace archx::bench {

SenderResult RunSender(const Scenario& scenario, const SenderOptions& options) {
  // ZIEL
  //   Ein Szenario genau so auf die Leitung schicken, wie der Master später Rahmen schickt, und dabei jede Nachricht mit
  //   Nummer und Sendezeit versehen.
  //
  // EIN-/AUSGABE (Beispiele)
  //   Szenario dmx_1u_44hz, 1 s        -> sent ~ 44, skipped_ticks 0, connected true
  //   Szenario dmx_64u_44hz_burst, 1 s -> sent ~ 44 * 64 = 2816 (jede Nachricht ein eigenes send())
  //   Szenario dmx_64u_44hz_batched    -> dieselbe Anzahl, aber 44 send()-Aufrufe (je Takt einer mit 64 Rahmen)
  //   niemand lauscht auf dem Port     -> connected false, error "...", sent 0, KEINE Ausnahme
  //
  // SCHRITTE
  //   1. Verbinden: socket(AF_INET, SOCK_STREAM), connect an host:port. Mit Timeout (connect_timeout_ms): nicht blockierend
  //      verbinden und mit poll(POLLOUT) warten, danach SO_ERROR prüfen; oder einfach im Abstand von 10 ms bis zum Zeitlimit
  //      wiederholen. Scheitert alles: SenderResult mit connected = false und error zurückgeben.
  //   2. options.tcp_nodelay: setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &eins, sizeof eins) (nur wenn true; false lässt Nagle an).
  //   3. Pro Strom einen TickPlanner(hz) anlegen und die nächste Fälligkeit merken (Planner.Next liefert Takt + Sollzeit).
  //      Dauer = options.seconds > 0 ? options.seconds : scenario.seconds. Start = NowNs().
  //   4. Schleife, solange NowNs() - start < Dauer:
  //        a) Den Strom mit der frühesten Sollzeit wählen (bei einem Strom trivial).
  //        b) Bis dahin schlafen (sleep_until auf einen absoluten Zeitpunkt, wie in pacer.cpp).
  //        c) Wurde der Takt übersprungen: skipped_ticks += plan.skipped.
  //        d) Nachrichten dieses Takts senden:
  //             nicht batched: für jede der `burst` Nachrichten: seq++, MakeProbe(seq, NowNs(), size),
  //                            link::encodeFrame(...) und EIN send().
  //             batched:       ts = NowNs() EINMAL nehmen; alle `burst` Nachrichten mit diesem ts und fortlaufender seq in
  //                            einen Puffer hängen; EIN send() für den ganzen Puffer.
  //        e) send in einer Schleife bis alles geschrieben ist (send kann weniger schreiben); MSG_NOSIGNAL verwenden.
  //           Bei einem Fehler: error setzen, Schleife beenden.
  //   5. Ende: shutdown(fd, SHUT_WR) (damit der Empfänger EOF sieht), kurz warten oder direkt close(fd).
  //   6. SenderResult füllen: sent = Zahl der Nachrichten, duration_s = (NowNs() - start) / 1e9.
  //
  // FALLEN
  //   * Die Sequenznummer zählt über ALLE Ströme gemeinsam (ein Zähler), sonst sieht der Empfänger "Duplikate".
  //   * Planner und Pacer nicht mischen: der Pacer schläft selbst, hier brauchst du die Planung mehrerer Ströme und schläfst
  //     einmal bis zur frühesten Fälligkeit.
  //   * Ohne MSG_NOSIGNAL beendet ein geschlossener Empfänger das ganze Programm (SIGPIPE).
  //   * Der Zeitstempel kommt UNMITTELBAR vor dem send(), nicht schon beim Planen: sonst misst du deine eigene Wartezeit.
  //
  // TEST
  //   test_bench_loopback.cpp
  (void)scenario;
  (void)options;
  ARCHX_TODO("RunSender");
}

}  // namespace archx::bench
