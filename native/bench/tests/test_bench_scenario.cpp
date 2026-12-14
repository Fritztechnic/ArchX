// Prüft die Szenario-Tabelle auf Stimmigkeit (Daten, keine Logik).
#include <set>

#include "../include/bench/probe.h"
#include "../include/bench/scenario.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

TEST(scenario_names_are_unique_and_not_empty) {
  std::set<std::string> names;
  for (auto& s : BuiltinScenarios()) {
    CHECK(!s.name.empty());
    CHECK(names.insert(s.name).second);
  }
  CHECK(names.size() >= 6);
}
TEST(every_stream_has_sane_values) {
  for (auto& s : BuiltinScenarios()) {
    CHECK(s.seconds > 0);
    CHECK(!s.streams.empty());
    for (auto& st : s.streams) {
      CHECK(st.message_size >= kProbeHeaderSize && st.message_size <= kMaxProbeSize);
      CHECK(st.hz > 0 && st.hz <= 100000);
      CHECK(st.burst >= 1);
    }
  }
}
TEST(find_scenario_finds_all_and_rejects_unknown) {
  for (auto& s : BuiltinScenarios()) {
    const Scenario* f = FindScenario(s.name);
    CHECK(f != nullptr);
    CHECK(f->name == s.name);
  }
  CHECK(FindScenario("gibt_es_nicht") == nullptr);
  CHECK(FindScenario("") == nullptr);
}
TEST(the_documented_scenarios_exist) {
  for (const char* n : {"dmx_1u_44hz", "dmx_64u_44hz_burst", "dmx_64u_44hz_batched", "events_1khz", "events_10khz", "mixed_dmx64_events1khz"})
    CHECK(FindScenario(n) != nullptr);
  CHECK_EQ(FindScenario("mixed_dmx64_events1khz")->streams.size(), std::size_t{2});
  CHECK(FindScenario("dmx_64u_44hz_burst")->streams[0].batched == false);
  CHECK(FindScenario("dmx_64u_44hz_batched")->streams[0].batched == true);
}

ARCHX_TEST_MAIN()
