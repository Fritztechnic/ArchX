// Tests für TickTimeNs, TickPlanner (reine Logik, exakt) und Pacer (echte Zeit, großzügige Grenzen).
#include <random>

#include "../include/bench/clock.h"
#include "../include/bench/pacer.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

namespace {
constexpr std::int64_t kMs = 1'000'000;

// Lässt einen Planer n pünktliche Takte durchlaufen, danach steht next_ auf n.
void advance(TickPlanner& p, double hz, std::uint64_t n) {
  for (std::uint64_t i = 0; i < n; ++i) p.Next(TickTimeNs(hz, i));
}
}  // namespace

TEST(tick_time_is_exact_for_whole_seconds) {
  CHECK_EQ(TickTimeNs(44.0, 0), std::int64_t{0});
  CHECK_EQ(TickTimeNs(44.0, 44), std::int64_t{1'000'000'000});
  CHECK_EQ(TickTimeNs(1000.0, 1), std::int64_t{1'000'000});
  CHECK_EQ(TickTimeNs(100.0, 3), std::int64_t{30'000'000});
  CHECK_EQ(TickTimeNs(10000.0, 7), std::int64_t{700'000});
}
TEST(tick_time_does_not_drift_over_a_day) {
  // Ein Tag bei 44 Hz: eine aufaddierte, gerundete Periode wäre um Sekunden daneben.
  CHECK_EQ(TickTimeNs(44.0, 44ull * 86400ull), std::int64_t{86'400'000'000'000});
}
TEST(tick_time_rejects_invalid_rates) {
  CHECK_THROWS(TickTimeNs(0.0, 1), std::invalid_argument);
  CHECK_THROWS(TickTimeNs(-5.0, 1), std::invalid_argument);
  CHECK_THROWS(TickTimeNs(std::nan(""), 1), std::invalid_argument);
  CHECK_THROWS(TickTimeNs(INFINITY, 1), std::invalid_argument);
}
TEST(planner_rejects_invalid_rates) {
  CHECK_THROWS(TickPlanner(0.0), std::invalid_argument);
  CHECK_THROWS(TickPlanner(-1.0), std::invalid_argument);
  CHECK_THROWS(TickPlanner(std::nan("")), std::invalid_argument);
}
TEST(planner_on_time_waits_for_the_deadline) {
  TickPlanner p(100.0);
  advance(p, 100.0, 5);
  TickPlan a = p.Next(48 * kMs);
  CHECK_EQ(a.index, std::uint64_t{5});
  CHECK_EQ(a.deadline_ns, 50 * kMs);
  CHECK_EQ(a.skipped, std::uint64_t{0});
}
TEST(planner_a_little_late_is_made_up_not_skipped) {
  for (std::int64_t now : {55 * kMs, 60 * kMs}) {      // 60 ms = genau eine Periode später: Grenze, noch nachholen
    TickPlanner p(100.0);
    advance(p, 100.0, 5);
    TickPlan a = p.Next(now);
    CHECK_EQ(a.index, std::uint64_t{5});
    CHECK_EQ(a.deadline_ns, 50 * kMs);
    CHECK_EQ(a.skipped, std::uint64_t{0});
  }
}
TEST(planner_more_than_one_period_late_skips_to_the_current_slot) {
  {
    TickPlanner p(100.0);
    advance(p, 100.0, 5);
    TickPlan a = p.Next(61 * kMs);
    CHECK_EQ(a.index, std::uint64_t{6});
    CHECK_EQ(a.deadline_ns, 60 * kMs);
    CHECK_EQ(a.skipped, std::uint64_t{1});
  }
  {
    TickPlanner p(100.0);
    advance(p, 100.0, 5);
    TickPlan a = p.Next(75 * kMs);
    CHECK_EQ(a.index, std::uint64_t{7});
    CHECK_EQ(a.deadline_ns, 70 * kMs);
    CHECK_EQ(a.skipped, std::uint64_t{2});
    TickPlan b = p.Next(80 * kMs);                      // danach geht es regulär weiter
    CHECK_EQ(b.index, std::uint64_t{8});
    CHECK_EQ(b.skipped, std::uint64_t{0});
  }
}
TEST(planner_never_makes_up_a_burst_of_ticks) {
  TickPlanner p(44.0);
  p.Next(0);
  TickPlan a = p.Next(1'000'000'000);                   // eine Sekunde Stillstand
  CHECK_EQ(a.index, std::uint64_t{44});
  CHECK_EQ(a.skipped, std::uint64_t{43});               // genau EIN Takt wird ausgeführt, nicht 44
  TickPlan b = p.Next(1'000'000'000 + 1'000'000);
  CHECK_EQ(b.index, std::uint64_t{45});
  CHECK_EQ(b.skipped, std::uint64_t{0});
}
TEST(planner_treats_a_negative_time_as_on_time) {
  TickPlanner p(100.0);
  TickPlan a = p.Next(-5 * kMs);
  CHECK_EQ(a.index, std::uint64_t{0});
  CHECK_EQ(a.skipped, std::uint64_t{0});
}
TEST(planner_invariants_hold_for_random_times) {
  std::mt19937_64 rng(99);
  for (double hz : {44.0, 100.0, 1000.0}) {
    TickPlanner p(hz);
    std::int64_t now = 0;
    std::uint64_t next = 0;
    for (int i = 0; i < 20000; ++i) {
      now += static_cast<std::int64_t>(rng() % (3 * 1'000'000'000ull / static_cast<std::uint64_t>(hz)));
      TickPlan t = p.Next(now);
      if (t.index < next) ARCHX_FAIL_AT("Takt-Index fiel zurück");
      if (t.skipped != t.index - next) ARCHX_FAIL_AT("skipped passt nicht zu index - erwartetem Index");
      if (t.deadline_ns != TickTimeNs(hz, t.index)) ARCHX_FAIL_AT("deadline passt nicht zum Index");
      next = t.index + 1;
    }
  }
}
TEST(pacer_runs_at_the_requested_rate_and_never_wakes_early) {
  Pacer pacer(100.0);
  std::int64_t start = pacer.start_ns();
  std::uint64_t last = 0;
  while (NowNs() - start < 300 * kMs) {
    TickPlan t = pacer.WaitNext();
    if (NowNs() < start + t.deadline_ns) ARCHX_FAIL_AT("zu früh aufgewacht");
    last = t.index;
  }
  CHECK(last >= 28 && last <= 32);                      // 300 ms bei 100 Hz = Takt 30
}
TEST(pacer_after_a_stall_skips_instead_of_bursting) {
  Pacer pacer(100.0);
  pacer.WaitNext();                                     // Takt 0, sofort
  sleepMs(55);                                          // ~5 Takte Stillstand
  auto t0 = NowNs();
  TickPlan t = pacer.WaitNext();
  CHECK((NowNs() - t0) < 5 * kMs);                      // kein Warten: der Takt ist längst fällig
  CHECK(t.skipped >= 3);
  CHECK(t.index >= 4);
}

ARCHX_TEST_MAIN()
