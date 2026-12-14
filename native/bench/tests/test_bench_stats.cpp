// Tests für Percentile / Summarize.
#include <algorithm>
#include <cmath>
#include <numeric>
#include <random>

#include "../include/bench/stats.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

namespace {
std::vector<double> oneTo(int n) {
  std::vector<double> v(static_cast<std::size_t>(n));
  std::iota(v.begin(), v.end(), 1.0);
  return v;
}
}  // namespace

TEST(percentile_nearest_rank_on_1_to_100) {
  auto l = oneTo(100);
  CHECK_EQ(Percentile(l, 50), 50.0);
  CHECK_EQ(Percentile(l, 90), 90.0);
  CHECK_EQ(Percentile(l, 99), 99.0);
  CHECK_EQ(Percentile(l, 100), 100.0);
  CHECK_EQ(Percentile(l, 0), 1.0);
  CHECK_EQ(Percentile(l, 1), 1.0);
  CHECK_EQ(Percentile(l, 1.5), 2.0);    // Rang ceil(1.5) = 2
}
TEST(percentile_999_on_1000_and_10000_values) {
  // Fließkomma-Falle: 99.9 / 100 * 1000 ist 999.0000000000001, ceil davon wäre 1000.
  CHECK_EQ(Percentile(oneTo(1000), 99.9), 999.0);
  CHECK_EQ(Percentile(oneTo(10000), 99.9), 9990.0);
  CHECK_EQ(Percentile(oneTo(1000), 99.0), 990.0);
}
TEST(percentile_of_one_value_is_that_value) {
  for (double p : {0.0, 0.1, 50.0, 99.9, 100.0}) CHECK_EQ(Percentile({42.0}, p), 42.0);
}
TEST(percentile_of_two_values) {
  std::vector<double> l{10.0, 20.0};
  CHECK_EQ(Percentile(l, 50), 10.0);      // Rang ceil(1.0) = 1
  CHECK_EQ(Percentile(l, 51), 20.0);      // Rang ceil(1.02) = 2
  CHECK_EQ(Percentile(l, 100), 20.0);
}
TEST(percentile_rejects_invalid_input) {
  CHECK_THROWS(Percentile({}, 50), std::invalid_argument);
  CHECK_THROWS(Percentile({1.0}, -0.1), std::invalid_argument);
  CHECK_THROWS(Percentile({1.0}, 100.1), std::invalid_argument);
  CHECK_THROWS(Percentile({1.0}, std::nan("")), std::invalid_argument);
}
TEST(summarize_of_nothing_is_all_zero) {
  Summary s = Summarize({});
  CHECK_EQ(s.count, std::size_t{0});
  CHECK_EQ(s.min, 0.0); CHECK_EQ(s.max, 0.0); CHECK_EQ(s.mean, 0.0); CHECK_EQ(s.stddev, 0.0);
  CHECK_EQ(s.p50, 0.0); CHECK_EQ(s.p999, 0.0);
}
TEST(summarize_of_one_value) {
  Summary s = Summarize({5.0});
  CHECK_EQ(s.count, std::size_t{1});
  for (double v : {s.min, s.max, s.mean, s.p50, s.p90, s.p99, s.p999}) CHECK_EQ(v, 5.0);
  CHECK_EQ(s.stddev, 0.0);
}
TEST(summarize_uses_the_population_standard_deviation) {
  Summary s = Summarize({2, 4, 4, 4, 5, 5, 7, 9});
  CHECK_EQ(s.count, std::size_t{8});
  CHECK_NEAR(s.mean, 5.0, 1e-12);
  CHECK_NEAR(s.stddev, 2.0, 1e-12);       // durch N, nicht N-1 (das wären 2.138...)
  CHECK_EQ(s.min, 2.0);
  CHECK_EQ(s.max, 9.0);
}
TEST(summarize_does_not_need_sorted_input) {
  auto sorted = oneTo(1000);
  auto shuffled = sorted;
  std::mt19937 rng(7);
  std::shuffle(shuffled.begin(), shuffled.end(), rng);
  Summary a = Summarize(sorted), b = Summarize(shuffled);
  CHECK_EQ(a.p50, b.p50); CHECK_EQ(a.p99, b.p99); CHECK_EQ(a.min, b.min); CHECK_EQ(a.max, b.max);
  CHECK_NEAR(a.mean, b.mean, 1e-9);
}
TEST(summarize_percentiles_on_1_to_1000) {
  Summary s = Summarize(oneTo(1000));
  CHECK_EQ(s.p50, 500.0);
  CHECK_EQ(s.p90, 900.0);
  CHECK_EQ(s.p99, 990.0);
  CHECK_EQ(s.p999, 999.0);
  CHECK_EQ(s.max, 1000.0);
  CHECK_NEAR(s.mean, 500.5, 1e-9);
}
TEST(summarize_rejects_nan) {
  CHECK_THROWS(Summarize({1.0, std::nan(""), 3.0}), std::invalid_argument);
}
TEST(summarize_one_million_values_is_fast) {
  std::vector<double> v(1'000'000);
  std::mt19937 rng(1);
  for (auto& x : v) x = static_cast<double>(rng() % 100000) / 10.0;
  auto t0 = std::chrono::steady_clock::now();
  Summary s = Summarize(v);
  auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
  CHECK_EQ(s.count, std::size_t{1'000'000});
  CHECK(ms < 1500);
}

ARCHX_TEST_MAIN()
