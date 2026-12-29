// Tests building and parsing sACN data packets. The offsets follow ANSI E1.31, table 4-1.

#include <cstdint>
#include <iostream>
#include <stdexcept>
#include <string>
#include <vector>

#include "sACN/sacn_packet.h"

using namespace archx;

static int failures = 0;

#define CHECK(cond)                                                                  \
    do {                                                                             \
        if (!(cond)) {                                                               \
            std::cerr << "ERROR " << __FILE__ << ":" << __LINE__ << ": " #cond "\n"; \
            ++failures;                                                              \
        }                                                                            \
    } while (0)

using Bytes = std::vector<uint8_t>;

static Bytes Slice(const Bytes &packet, size_t from, size_t count) {
    return {packet.begin() + static_cast<long>(from), packet.begin() + static_cast<long>(from + count)};
}

static SacnData Sample() {
    SacnData d;
    for (size_t i = 0; i < d.cid.size(); ++i) d.cid[i] = static_cast<uint8_t>(i + 1);
    d.source_name = "ArchX";
    d.priority = 120;
    d.sequence = 7;
    d.universe = 0x0203;
    d.data = Bytes(512, 0x42);
    return d;
}

static void test_a_full_packet_has_the_standard_layout() {
    const Bytes p = BuildSacnData(Sample());
    CHECK(p.size() == 638);
    CHECK((Slice(p, 0, 4) == Bytes{0x00, 0x10, 0x00, 0x00}));
    CHECK(std::string(p.begin() + 4, p.begin() + 13) == "ASC-E1.17");
    CHECK((Slice(p, 16, 6) == Bytes{0x72, 0x6E, 0, 0, 0, 4})); // root layer
    CHECK(p[22] == 1 && p[37] == 16); // CID
    CHECK((Slice(p, 38, 6) == Bytes{0x72, 0x58, 0, 0, 0, 2})); // framing layer
    CHECK(std::string(reinterpret_cast<const char *>(&p[44])) == "ArchX");
    CHECK((Slice(p, 108, 7) == Bytes{120, 0, 0, 7, 0, 0x02, 0x03}));
    CHECK((Slice(p, 115, 11) == Bytes{0x72, 0x0B, 0x02, 0xA1, 0, 0, 0, 1, 0x02, 0x01, 0})); // DMP layer
    CHECK(p[126] == 0x42 && p[637] == 0x42);
}

static void test_parse_returns_what_was_built() {
    SacnData in = Sample();
    in.data = {1, 2, 3};
    in.terminated = true;
    const Bytes p = BuildSacnData(in);
    const auto out = ParseSacnData(p.data(), p.size());
    CHECK(out.has_value());
    if (!out) return;
    CHECK(out->cid == in.cid && out->source_name == in.source_name && out->priority == in.priority);
    CHECK(out->sequence == in.sequence && out->terminated && out->universe == in.universe && out->data == in.data);
}

static void test_long_names_are_cut_between_characters() {
    SacnData in = Sample();
    in.source_name = std::string(62, 'a') + "\xC3\xA4"; // the umlaut would need bytes 63 and 64
    const Bytes p = BuildSacnData(in);
    CHECK(p[107] == 0);
    CHECK(ParseSacnData(p.data(), p.size())->source_name == std::string(62, 'a'));
}

static void test_out_of_range_input_is_rejected() {
    const auto rejected = [](auto change) {
        SacnData d = Sample();
        change(d);
        try {
            BuildSacnData(d);
        } catch (const std::invalid_argument &) {
            return true;
        }
        return false;
    };
    CHECK(rejected([](SacnData &d) { d.universe = 0; }));
    CHECK(rejected([](SacnData &d) { d.universe = 64000; }));
    CHECK(rejected([](SacnData &d) { d.priority = 201; }));
    CHECK(rejected([](SacnData &d) { d.data.clear(); }));
    CHECK(rejected([](SacnData &d) { d.data.resize(513); }));
}

static void test_foreign_and_damaged_packets_are_ignored() {
    const Bytes good = BuildSacnData(Sample());
    CHECK(!ParseSacnData(nullptr, 0).has_value());
    CHECK(!ParseSacnData(good.data(), 637).has_value()); // truncated
    for (size_t at: {5, 21, 43, 117, 118, 125}) { // identifier, three vectors, address type, start code
        Bytes bad = good;
        bad[at] ^= 0xFF;
        CHECK(!ParseSacnData(bad.data(), bad.size()).has_value());
    }
}

static void test_multicast_group_and_cid() {
    CHECK(SacnMulticastAddress(1) == 0xEFFF0001u); // 239.255.0.1
    CHECK(SacnMulticastAddress(63999) == 0xEFFFF9FFu); // 239.255.249.255
    const SacnCid a = RandomSacnCid();
    CHECK((a[6] >> 4) == 4 && (a[8] >> 6) == 2);
    CHECK(a != RandomSacnCid());
}

int main() {
    try {
        test_a_full_packet_has_the_standard_layout();
        test_parse_returns_what_was_built();
        test_long_names_are_cut_between_characters();
        test_out_of_range_input_is_rejected();
        test_foreign_and_damaged_packets_are_ignored();
        test_multicast_group_and_cid();
    } catch (const std::exception &e) {
        std::cerr << "Unexpected exception: " << e.what() << "\n";
        return 1;
    }
    if (failures == 0) {
        std::cout << "All tests passed\n";
        return 0;
    }
    std::cerr << failures << " check(s) failed\n";
    return 1;
}
