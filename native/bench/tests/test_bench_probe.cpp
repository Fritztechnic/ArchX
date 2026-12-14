// Tests für MakeProbe / ParseProbe (Aufbau der Mess-Nachricht, gleiche Referenzwerte wie in Kotlin).
#include "../include/bench/probe.h"
#include "bench_test.h"

using namespace archx::bench;
using namespace archx::benchtest;

TEST(make_matches_the_golden_vectors) {
  for (auto& v : probeVectors()) {
    Bytes got = MakeProbe(v.seq, v.send_ns, v.size);
    if (!(got == v.bytes)) ARCHX_FAIL_AT("Vektor " + v.name + ": " + show(got) + " != " + show(v.bytes));
  }
}
TEST(parse_reads_the_golden_vectors) {
  for (auto& v : probeVectors()) {
    auto p = ParseProbe(v.bytes.data(), v.bytes.size());
    if (!p) ARCHX_FAIL_AT("Vektor " + v.name + " nicht lesbar");
    if (p->seq != v.seq || p->send_ns != v.send_ns) ARCHX_FAIL_AT("Vektor " + v.name + ": falsche Werte");
  }
}
TEST(make_rejects_sizes_outside_16_to_65536) {
  CHECK_THROWS(MakeProbe(1, 1, 15), std::invalid_argument);
  CHECK_THROWS(MakeProbe(1, 1, 0), std::invalid_argument);
  CHECK_THROWS(MakeProbe(1, 1, kMaxProbeSize + 1), std::invalid_argument);
  CHECK_EQ(MakeProbe(1, 1, 16).size(), std::size_t{16});
  CHECK_EQ(MakeProbe(1, 1, kMaxProbeSize).size(), kMaxProbeSize);
}
TEST(the_padding_is_0xA5) {
  Bytes p = MakeProbe(7, 9, 40);
  for (std::size_t i = 16; i < p.size(); ++i) CHECK_EQ(static_cast<int>(p[i]), 0xA5);
}
TEST(parse_rejects_too_short_input) {
  Bytes p = MakeProbe(1, 2, 16);
  for (std::size_t n = 0; n < 16; ++n) CHECK(!ParseProbe(p.data(), n).has_value());
  CHECK(!ParseProbe(nullptr, 0).has_value());
}
TEST(parse_ignores_whatever_is_after_the_header) {
  Bytes p = MakeProbe(5, 6, 64);
  for (std::size_t i = 16; i < p.size(); ++i) p[i] = static_cast<std::uint8_t>(i * 13);
  auto r = ParseProbe(p.data(), p.size());
  CHECK(r.has_value());
  CHECK_EQ(r->seq, std::uint64_t{5});
  CHECK_EQ(r->send_ns, std::int64_t{6});
}
TEST(extreme_values_survive_a_round_trip) {
  for (std::uint64_t seq : {std::uint64_t{0}, std::uint64_t{255}, std::uint64_t{256}, std::uint64_t{1} << 32, ~std::uint64_t{0}}) {
    for (std::int64_t ts : {std::int64_t{0}, std::int64_t{-1}, std::int64_t{1} << 40, INT64_MIN, INT64_MAX}) {
      Bytes p = MakeProbe(seq, ts, 16);
      auto r = ParseProbe(p.data(), p.size());
      CHECK(r.has_value());
      CHECK(r->seq == seq);
      CHECK(r->send_ns == ts);
    }
  }
}

ARCHX_TEST_MAIN()
