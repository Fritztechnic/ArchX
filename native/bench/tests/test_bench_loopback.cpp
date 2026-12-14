// Integrationstests: BenchSender und BenchReceiver über eine echte TCP-Verbindung auf 127.0.0.1 (im selben Prozess).
// Geprüft wird die Mechanik (Zählung, Reihenfolge, Takt, Fehlerfälle), keine Latenz-Grenzwerte.
#include <thread>

#include "../include/bench/bench_receiver.h"
#include "../include/bench/bench_sender.h"
#include "../include/bench/clock.h"
#include "../include/bench/probe.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

namespace {
Scenario custom(std::vector<StreamSpec> streams) { return Scenario{"test", 0.5, std::move(streams)}; }

struct Run {
  SenderResult tx;
  BenchReport rep;
};

// Startet den Empfänger, lässt den Sender laufen, wartet auf das Ende und liefert beides.
Run run(const Scenario& sc, double seconds, bool nodelay = true) {
  BenchReceiver rx;
  if (!rx.Start(0)) ARCHX_FAIL_AT("Empfänger startet nicht");
  SenderOptions o;
  o.port = rx.port();
  o.seconds = seconds;
  o.tcp_nodelay = nodelay;
  Run r;
  r.tx = RunSender(sc, o);
  if (!rx.WaitFinished(3000)) ARCHX_FAIL_AT("Empfänger wurde nicht fertig");
  r.rep = rx.Report(r.tx.sent, sc.name);
  return r;
}

void expectClean(const Run& r) {
  CHECK(r.tx.connected);
  CHECK(r.tx.error.empty());
  CHECK(r.tx.sent > 0);
  CHECK_EQ(r.rep.received, r.tx.sent);
  CHECK_EQ(r.rep.unique, r.tx.sent);
  CHECK_EQ(r.rep.lost, std::uint64_t{0});
  CHECK_EQ(r.rep.duplicates, std::uint64_t{0});
  CHECK_EQ(r.rep.reordered, std::uint64_t{0});
  CHECK_EQ(r.rep.negative_latency, std::uint64_t{0});
  CHECK_EQ(r.rep.framing_errors, std::uint64_t{0});
  CHECK_EQ(r.rep.bad_probes, std::uint64_t{0});
  CHECK_EQ(r.rep.latency_us.count, static_cast<std::size_t>(r.tx.sent));
}
}  // namespace

// ------------------------------------------------------------------ Empfänger
TEST(the_clock_is_monotonic) {
  std::int64_t a = NowNs();
  std::int64_t b = NowNs();
  CHECK(b >= a);
  CHECK(a > 0);
}
TEST(receiver_start_picks_a_port_and_stop_is_idempotent) {
  BenchReceiver rx;
  CHECK_EQ(rx.port(), std::uint16_t{0});
  CHECK(rx.Start(0));
  CHECK(rx.port() != 0);
  rx.Stop();
  rx.Stop();
}
TEST(receiver_start_twice_fails) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  CHECK(!rx.Start(0));
}
TEST(receiver_on_a_busy_port_fails) {
  BenchReceiver a, b;
  CHECK(a.Start(0));
  CHECK(!b.Start(a.port()));
  b.Stop();
}
TEST(receiver_stop_and_destructor_without_start_are_safe) {
  BenchReceiver a;
  a.Stop();
  { BenchReceiver b; }
  CHECK(true);
}
TEST(receiver_stop_returns_quickly_while_waiting_for_a_client) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  auto t0 = std::chrono::steady_clock::now();
  rx.Stop();
  CHECK(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count() < 1000);
}
TEST(receiver_stop_returns_quickly_with_a_connected_idle_client) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  RawClient c;
  CHECK(c.connect(rx.port()));
  sleepMs(50);
  auto t0 = std::chrono::steady_clock::now();
  rx.Stop();
  CHECK(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count() < 1000);
}
TEST(wait_finished_times_out_when_nobody_connects) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  CHECK(!rx.WaitFinished(100));
}
TEST(receiver_reads_a_probe_sent_byte_by_byte) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  {
    RawClient c;
    CHECK(c.connect(rx.port()));
    CHECK(c.sendBytewise(framed(MakeProbe(0, NowNs(), 40))));
  }
  CHECK(rx.WaitFinished(2000));
  BenchReport r = rx.Report(1, "x");
  CHECK_EQ(r.unique, std::uint64_t{1});
  CHECK_EQ(r.latency_us.count, std::size_t{1});
}
TEST(a_frame_that_is_not_a_probe_is_counted_and_the_stream_goes_on) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  {
    RawClient c;
    CHECK(c.connect(rx.port()));
    Bytes all = framed(Bytes(8, 0x11));                       // 8 Bytes: zu kurz für eine Probe
    Bytes p = framed(MakeProbe(0, NowNs(), 24));
    all.insert(all.end(), p.begin(), p.end());
    CHECK(c.sendAll(all));
  }
  CHECK(rx.WaitFinished(2000));
  BenchReport r = rx.Report(1, "x");
  CHECK_EQ(r.bad_probes, std::uint64_t{1});
  CHECK_EQ(r.unique, std::uint64_t{1});
}
TEST(a_framing_error_ends_the_connection_and_is_reported) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  RawClient c;
  CHECK(c.connect(rx.port()));
  CHECK(c.sendAll(Bytes{0, 0, 0, 0}));                        // Länge 0
  CHECK(rx.WaitFinished(2000));
  CHECK_EQ(rx.Report(0, "x").framing_errors, std::uint64_t{1});
}
TEST(report_with_expected_zero_uses_the_highest_number_seen) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  {
    RawClient c;
    CHECK(c.connect(rx.port()));
    Bytes all;
    for (std::uint64_t s : {0ull, 1ull, 4ull}) {              // 2 und 3 fehlen
      Bytes p = framed(MakeProbe(s, NowNs(), 16));
      all.insert(all.end(), p.begin(), p.end());
    }
    CHECK(c.sendAll(all));
  }
  CHECK(rx.WaitFinished(2000));
  BenchReport r = rx.Report(0, "x");
  CHECK_EQ(r.sent, std::uint64_t{5});
  CHECK_EQ(r.lost, std::uint64_t{2});
}

// ------------------------------------------------------------------ Sender
TEST(the_sender_reports_a_missing_receiver_without_throwing) {
  std::uint16_t port;
  {
    BenchReceiver tmp;
    CHECK(tmp.Start(0));
    port = tmp.port();
  }                                                           // Port wieder frei, aber niemand lauscht
  SenderOptions o;
  o.port = port;
  o.seconds = 0.2;
  o.connect_timeout_ms = 300;
  SenderResult r = RunSender(custom({{520, 50.0, 1, false}}), o);
  CHECK(!r.connected);
  CHECK(!r.error.empty());
  CHECK_EQ(r.sent, std::uint64_t{0});
}
TEST(one_stream_arrives_complete_in_order_and_with_positive_latency) {
  Run r = run(custom({{520, 50.0, 1, false}}), 0.5);
  expectClean(r);
  CHECK(r.tx.sent >= 22 && r.tx.sent <= 28);                  // 0.5 s bei 50 Hz = 25 Takte
  CHECK(r.rep.latency_us.p50 > 0);
  CHECK(r.rep.latency_us.max < 1'000'000.0);                  // unter einer Sekunde: Plausibilität, kein Grenzwert
  CHECK(r.rep.duration_s > 0.3 && r.rep.duration_s < 1.0);
}
TEST(the_seconds_override_is_honoured) {
  Run r = run(custom({{520, 100.0, 1, false}}), 0.3);
  CHECK(r.tx.duration_s >= 0.28 && r.tx.duration_s < 0.6);
}
TEST(the_scenario_duration_is_used_without_an_override) {
  Scenario sc{"kurz", 0.25, {{16, 100.0, 1, false}}};
  Run r = run(sc, 0.0);
  CHECK(r.tx.duration_s >= 0.23 && r.tx.duration_s < 0.6);
  expectClean(r);
}
TEST(the_rate_is_close_to_the_requested_one) {
  Run r = run(custom({{16, 100.0, 1, false}}), 1.0);
  expectClean(r);
  CHECK(r.tx.sent >= 92 && r.tx.sent <= 108);                 // 100 Hz, 1 s
}
TEST(a_burst_sends_the_whole_group_every_tick_unbatched) {
  Run r = run(custom({{520, 20.0, 8, false}}), 0.5);
  expectClean(r);
  CHECK_EQ(r.tx.sent % 8, std::uint64_t{0});
  CHECK(r.tx.sent >= 8 * 9);                                  // etwa 10 Takte
}
TEST(a_batched_burst_arrives_just_as_complete) {
  Run r = run(custom({{520, 20.0, 8, true}}), 0.5);
  expectClean(r);
  CHECK_EQ(r.tx.sent % 8, std::uint64_t{0});
  CHECK(r.tx.sent >= 8 * 9);
}
TEST(sequence_numbers_are_contiguous_across_streams) {
  Run r = run(custom({{520, 20.0, 4, true}, {16, 200.0, 1, false}}), 0.5);
  expectClean(r);
  CHECK_EQ(r.rep.sent, r.tx.sent);                            // höchste Nummer + 1 == gesendet: keine Lücke, kein Doppelt
  CHECK(r.tx.sent > 4 * 8 + 80);                              // beide Ströme haben gesendet
}
TEST(tcp_nodelay_off_still_delivers_everything) {
  Run r = run(custom({{520, 20.0, 8, false}}), 0.4, /*nodelay=*/false);
  expectClean(r);
}
TEST(the_receiver_sees_eof_right_after_the_sender_returns) {
  BenchReceiver rx;
  CHECK(rx.Start(0));
  SenderOptions o;
  o.port = rx.port();
  o.seconds = 0.2;
  SenderResult tx = RunSender(custom({{16, 100.0, 1, false}}), o);
  CHECK(tx.connected);
  CHECK(rx.WaitFinished(1000));
}
TEST(skipped_ticks_are_reported_when_the_sender_cannot_keep_up) {
  // 100 000 Takte pro Sekunde mit je 64 Nachrichten ist für einen Sender nicht zu schaffen: es muss übersprungen werden.
  Run r = run(custom({{520, 100000.0, 64, false}}), 0.3);
  CHECK(r.tx.connected);
  CHECK(r.tx.skipped_ticks > 0);
  CHECK_EQ(r.rep.reordered, std::uint64_t{0});                // trotzdem lückenlos und in Ordnung
  CHECK_EQ(r.rep.lost, std::uint64_t{0});
}

ARCHX_TEST_MAIN()
