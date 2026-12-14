// Tests für Fixed3, ToJson und ToText.
#include "../include/bench/report.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

namespace {
BenchReport sample() {
  BenchReport r;
  r.scenario = "x";
  r.sent = 4; r.received = 3; r.unique = 2; r.duplicates = 1; r.lost = 2;
  r.duration_s = 1.5;
  r.jitter_us = 50;
  r.latency_us = Summary{2, 100, 200, 150, 50, 100, 200, 200, 200};
  return r;
}
}  // namespace

TEST(fixed3_always_has_three_decimals_and_a_dot) {
  CHECK_EQ(Fixed3(0.0), std::string("0.000"));
  CHECK_EQ(Fixed3(1.0), std::string("1.000"));
  CHECK_EQ(Fixed3(1234.5678), std::string("1234.568"));
  CHECK_EQ(Fixed3(-2.5), std::string("-2.500"));
}
TEST(to_json_matches_the_exact_expected_string) {
  const std::string expected =
      "{\"scenario\":\"x\",\"sent\":4,\"received\":3,\"unique\":2,\"duplicates\":1,\"reordered\":0,\"lost\":2,"
      "\"negative_latency\":0,\"framing_errors\":0,\"bad_probes\":0,\"duration_s\":1.500,\"jitter_us\":50.000,"
      "\"latency_us\":{\"count\":2,\"min\":100.000,\"max\":200.000,\"mean\":150.000,\"stddev\":50.000,\"p50\":100.000,"
      "\"p90\":200.000,\"p99\":200.000,\"p999\":200.000},"
      "\"interarrival_us\":{\"count\":0,\"min\":0.000,\"max\":0.000,\"mean\":0.000,\"stddev\":0.000,\"p50\":0.000,"
      "\"p90\":0.000,\"p99\":0.000,\"p999\":0.000}}";
  CHECK_EQ(ToJson(sample()), expected);
}
TEST(to_json_is_a_single_line) {
  CHECK(ToJson(sample()).find('\n') == std::string::npos);
}
TEST(to_json_escapes_the_scenario_name) {
  BenchReport r = sample();
  r.scenario = std::string("a\"b\\c\nd\te\x01") + "f";
  std::string j = ToJson(r);
  CHECK(j.find("\"scenario\":\"a\\\"b\\\\c\\nd\\te\\u0001f\"") != std::string::npos);
  CHECK(j.find('\n') == std::string::npos);
}
TEST(large_counts_are_written_without_loss) {
  BenchReport r = sample();
  r.sent = 18446744073709551615ull;      // größter uint64: darf nicht über double laufen
  CHECK(ToJson(r).find("\"sent\":18446744073709551615") != std::string::npos);
}
TEST(to_text_names_the_scenario_and_the_key_figures) {
  BenchReport r = sample();
  r.scenario = "dmx_1u_44hz";
  std::string t = ToText(r);
  for (const char* w : {"dmx_1u_44hz", "lost", "jitter", "p50", "p99", "max"})
    if (t.find(w) == std::string::npos) ARCHX_FAIL_AT(std::string("ToText enthält '") + w + "' nicht");
}

ARCHX_TEST_MAIN()
