// Tests für LatencyRecorder (Zeiten werden vorgegeben, keine echte Uhr).
#include "../include/bench/recorder.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

namespace {
constexpr std::int64_t kUs = 1000;
constexpr std::int64_t kMs = 1'000'000;
}

TEST(a_perfect_stream_has_no_anomalies_and_exact_latencies) {
  LatencyRecorder r;
  for (std::uint64_t i = 0; i < 100; ++i) r.OnReceive(i, static_cast<std::int64_t>(i) * kMs, static_cast<std::int64_t>(i) * kMs + 100 * kUs);
  BenchReport b = r.Finish(100, 1.0, "s");
  CHECK_EQ(b.sent, std::uint64_t{100});
  CHECK_EQ(b.received, std::uint64_t{100});
  CHECK_EQ(b.unique, std::uint64_t{100});
  CHECK_EQ(b.duplicates, std::uint64_t{0});
  CHECK_EQ(b.reordered, std::uint64_t{0});
  CHECK_EQ(b.lost, std::uint64_t{0});
  CHECK_EQ(b.negative_latency, std::uint64_t{0});
  CHECK_EQ(b.latency_us.count, std::size_t{100});
  CHECK_NEAR(b.latency_us.p50, 100.0, 1e-9);
  CHECK_NEAR(b.latency_us.p99, 100.0, 1e-9);
  CHECK_NEAR(b.latency_us.max, 100.0, 1e-9);
  CHECK_NEAR(b.jitter_us, 0.0, 1e-9);
  CHECK_EQ(b.interarrival_us.count, std::size_t{99});      // 100 Ankünfte = 99 Abstände
  CHECK_NEAR(b.interarrival_us.p50, 1000.0, 1e-9);         // 1 ms in Mikrosekunden
  CHECK_EQ(b.scenario, std::string("s"));
  CHECK_NEAR(b.duration_s, 1.0, 1e-12);
}
TEST(units_are_microseconds) {
  LatencyRecorder r;
  r.OnReceive(0, 1'000'000, 1'250'000);
  CHECK_NEAR(r.Finish(1, 0, "").latency_us.p50, 250.0, 1e-9);
}
TEST(a_duplicate_counts_but_adds_no_latency_sample) {
  LatencyRecorder r;
  r.OnReceive(0, 0, 100 * kUs);
  r.OnReceive(0, 0, 900 * kUs);                            // dieselbe Nummer noch einmal
  BenchReport b = r.Finish(1, 0, "");
  CHECK_EQ(b.received, std::uint64_t{2});
  CHECK_EQ(b.unique, std::uint64_t{1});
  CHECK_EQ(b.duplicates, std::uint64_t{1});
  CHECK_EQ(b.latency_us.count, std::size_t{1});
  CHECK_NEAR(b.latency_us.max, 100.0, 1e-9);
  CHECK_EQ(b.lost, std::uint64_t{0});
}
TEST(a_late_lower_number_is_reordered) {
  LatencyRecorder r;
  for (std::uint64_t s : {0ull, 2ull, 1ull, 3ull}) r.OnReceive(s, 0, 10 * kUs);
  BenchReport b = r.Finish(4, 0, "");
  CHECK_EQ(b.unique, std::uint64_t{4});
  CHECK_EQ(b.reordered, std::uint64_t{1});                 // nur die 1
  CHECK_EQ(b.lost, std::uint64_t{0});
}
TEST(reordered_is_relative_to_the_highest_number_seen_so_far) {
  LatencyRecorder r;
  for (std::uint64_t s : {0ull, 5ull, 3ull, 4ull}) r.OnReceive(s, 0, kUs);   // 3 und 4 kamen nach der 5
  CHECK_EQ(r.Finish(6, 0, "").reordered, std::uint64_t{2});
  LatencyRecorder q;
  for (std::uint64_t s : {5ull, 3ull}) q.OnReceive(s, 0, kUs);               // schon die zweite Probe kann umsortiert sein
  CHECK_EQ(q.Finish(6, 0, "").reordered, std::uint64_t{1});
}
TEST(the_first_probe_is_never_reordered) {
  LatencyRecorder r;
  r.OnReceive(5, 0, kUs);                                  // Nummer klein gegenüber dem Startwert ist egal
  CHECK_EQ(r.Finish(6, 0, "").reordered, std::uint64_t{0});
  LatencyRecorder q;
  q.OnReceive(0, 0, kUs);
  CHECK_EQ(q.Finish(1, 0, "").reordered, std::uint64_t{0});
}
TEST(a_duplicate_is_not_also_reordered) {
  LatencyRecorder r;
  for (std::uint64_t s : {0ull, 1ull, 2ull, 1ull}) r.OnReceive(s, 0, kUs);
  BenchReport b = r.Finish(3, 0, "");
  CHECK_EQ(b.duplicates, std::uint64_t{1});
  CHECK_EQ(b.reordered, std::uint64_t{0});
}
TEST(loss_is_expected_minus_unique_and_never_negative) {
  LatencyRecorder r;
  for (std::uint64_t s : {0ull, 1ull, 3ull}) r.OnReceive(s, 0, kUs);
  CHECK_EQ(r.Finish(5, 0, "").lost, std::uint64_t{2});
  CHECK_EQ(r.Finish(3, 0, "").lost, std::uint64_t{0});
  CHECK_EQ(r.Finish(2, 0, "").lost, std::uint64_t{0});     // mehr angekommen als erwartet: kein Verlust
  CHECK_EQ(r.Finish(0, 0, "").lost, std::uint64_t{0});
}
TEST(negative_latency_is_counted_and_left_out_of_the_summary) {
  LatencyRecorder r;
  r.OnReceive(0, 2000, 1900);                              // empfangen vor dem Senden: Uhren passen nicht
  r.OnReceive(1, 0, 100 * kUs);
  BenchReport b = r.Finish(2, 0, "");
  CHECK_EQ(b.negative_latency, std::uint64_t{1});
  CHECK_EQ(b.latency_us.count, std::size_t{1});
  CHECK_EQ(b.unique, std::uint64_t{2});                    // die Probe zählt trotzdem als angekommen
}
TEST(jitter_is_the_population_standard_deviation_of_the_latencies) {
  LatencyRecorder r;
  r.OnReceive(0, 0, 100 * kUs);
  r.OnReceive(1, 0, 300 * kUs);
  BenchReport b = r.Finish(2, 0, "");
  CHECK_NEAR(b.jitter_us, 100.0, 1e-9);
  CHECK_NEAR(b.jitter_us, b.latency_us.stddev, 1e-12);
}
TEST(interarrival_gaps_use_arrival_order_and_ignore_negative_gaps) {
  LatencyRecorder r;
  r.OnReceive(0, 0, 100 * kUs);
  r.OnReceive(1, 0, 400 * kUs);                            // Abstand 300 µs
  r.OnReceive(2, 0, 350 * kUs);                            // Zeit ging zurück: Abstand -50 µs wird nicht verbucht
  r.OnReceive(3, 0, 650 * kUs);                            // Abstand 300 µs zur letzten Ankunft (350)
  BenchReport b = r.Finish(4, 0, "");
  CHECK_EQ(b.interarrival_us.count, std::size_t{2});
  CHECK_NEAR(b.interarrival_us.min, 300.0, 1e-9);
  CHECK_NEAR(b.interarrival_us.max, 300.0, 1e-9);
}
TEST(duplicates_also_produce_arrival_gaps) {
  LatencyRecorder r;
  r.OnReceive(0, 0, 0);
  r.OnReceive(0, 0, 50 * kUs);
  CHECK_EQ(r.Finish(1, 0, "").interarrival_us.count, std::size_t{1});
}
TEST(counters_for_bad_probes_and_framing_errors) {
  LatencyRecorder r;
  r.OnBadProbe(); r.OnBadProbe();
  r.OnFramingError();
  BenchReport b = r.Finish(0, 0, "");
  CHECK_EQ(b.bad_probes, std::uint64_t{2});
  CHECK_EQ(b.framing_errors, std::uint64_t{1});
  CHECK_EQ(b.received, std::uint64_t{0});
}
TEST(an_empty_recorder_gives_an_empty_report) {
  LatencyRecorder r;
  BenchReport b = r.Finish(0, 0, "x");
  CHECK_EQ(b.received, std::uint64_t{0});
  CHECK_EQ(b.latency_us.count, std::size_t{0});
  CHECK_EQ(b.interarrival_us.count, std::size_t{0});
  CHECK_EQ(r.HighestSeqPlusOne(), std::uint64_t{0});
}
TEST(highest_seq_plus_one_follows_the_largest_number_seen) {
  LatencyRecorder r;
  r.OnReceive(3, 0, kUs);
  r.OnReceive(9, 0, 2 * kUs);
  r.OnReceive(4, 0, 3 * kUs);
  CHECK_EQ(r.HighestSeqPlusOne(), std::uint64_t{10});
}
TEST(finish_does_not_change_the_state) {
  LatencyRecorder r;
  r.OnReceive(0, 0, 10 * kUs);
  BenchReport a = r.Finish(1, 1.0, "a");
  r.OnReceive(1, 0, 30 * kUs);
  BenchReport b = r.Finish(2, 1.0, "a");
  CHECK_EQ(a.unique, std::uint64_t{1});
  CHECK_EQ(b.unique, std::uint64_t{2});
  CHECK_NEAR(a.latency_us.max, 10.0, 1e-9);
  CHECK_NEAR(b.latency_us.max, 30.0, 1e-9);
}
TEST(one_million_probes_are_processed_quickly) {
  LatencyRecorder r;
  auto t0 = std::chrono::steady_clock::now();
  for (std::uint64_t i = 0; i < 1'000'000; ++i)
    r.OnReceive(i, static_cast<std::int64_t>(i) * 1000, static_cast<std::int64_t>(i) * 1000 + 50'000 + static_cast<std::int64_t>(i % 7) * 1000);
  BenchReport b = r.Finish(1'000'000, 1.0, "big");
  auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
  CHECK_EQ(b.unique, std::uint64_t{1'000'000});
  CHECK_EQ(b.lost, std::uint64_t{0});
  CHECK(ms < 3000);
}

ARCHX_TEST_MAIN()
