// Builds and parses sACN (ANSI E1.31) data packets.

#include "sacn_packet.h"

#include <algorithm>
#include <cstring>
#include <random>
#include <stdexcept>

namespace archx {
    namespace {
        // Offsets of the three nested layers and of the fields used here.
        constexpr size_t kRootLayer = 16;
        constexpr size_t kCid = 22;
        constexpr size_t kFramingLayer = 38;
        constexpr size_t kSourceName = 44;
        constexpr size_t kSourceNameSize = 64; // including the terminating zero
        constexpr size_t kPriority = 108;
        constexpr size_t kSequence = 111;
        constexpr size_t kOptions = 112;
        constexpr size_t kUniverse = 113;
        constexpr size_t kDmpLayer = 115;
        constexpr size_t kValueCount = 123;
        constexpr size_t kStartCode = 125;
        constexpr size_t kValues = 126;

        constexpr uint8_t kStreamTerminated = 0x40;

        // Preamble size, postamble size, and the ACN packet identifier.
        constexpr std::array<uint8_t, 16> kPreamble = {
            0x00, 0x10, 0x00, 0x00, 'A', 'S', 'C', '-', 'E', '1', '.', '1', '7', 0x00, 0x00, 0x00
        };

        void WriteBE16(uint8_t *out, size_t value) {
            out[0] = static_cast<uint8_t>(value >> 8);
            out[1] = static_cast<uint8_t>(value);
        }

        uint16_t ReadBE16(const uint8_t *in) {
            return static_cast<uint16_t>((in[0] << 8) | in[1]);
        }

        // Each layer starts with four flag bits (always 0x7) and the length from there to the end of the packet.
        void WriteLayerLength(std::vector<uint8_t> &packet, size_t layer) {
            WriteBE16(packet.data() + layer, 0x7000 | (packet.size() - layer));
        }
    } // namespace

    std::vector<uint8_t> BuildSacnData(const SacnData &in) {
        if (in.universe < 1 || in.universe > kMaxSacnUniverse) throw std::invalid_argument("Invalid sACN universe");
        if (in.priority > kMaxSacnPriority) throw std::invalid_argument("Invalid sACN priority");
        if (in.data.empty() || in.data.size() > 512) throw std::invalid_argument("Invalid data size");

        std::vector<uint8_t> packet(kValues + in.data.size(), 0);
        uint8_t *p = packet.data();

        std::copy(kPreamble.begin(), kPreamble.end(), p);
        WriteLayerLength(packet, kRootLayer);
        p[kRootLayer + 5] = 0x04; // VECTOR_ROOT_E131_DATA
        std::copy(in.cid.begin(), in.cid.end(), p + kCid);

        WriteLayerLength(packet, kFramingLayer);
        p[kFramingLayer + 5] = 0x02; // VECTOR_E131_DATA_PACKET
        size_t name = std::min(in.source_name.size(), kSourceNameSize - 1);
        // Do not cut a UTF-8 character in half.
        while (name < in.source_name.size() && name > 0 && (in.source_name[name] & 0xC0) == 0x80) --name;
        std::memcpy(p + kSourceName, in.source_name.data(), name);
        p[kPriority] = in.priority;
        p[kSequence] = in.sequence;
        p[kOptions] = in.terminated ? kStreamTerminated : 0;
        WriteBE16(p + kUniverse, in.universe);

        WriteLayerLength(packet, kDmpLayer);
        p[kDmpLayer + 2] = 0x02; // VECTOR_DMP_SET_PROPERTY
        p[kDmpLayer + 3] = 0xA1; // address and data type
        WriteBE16(p + kDmpLayer + 6, 1); // address increment
        WriteBE16(p + kValueCount, 1 + in.data.size()); // start code (zero) and values
        std::copy(in.data.begin(), in.data.end(), p + kValues);
        return packet;
    }

    std::optional<SacnData> ParseSacnData(const uint8_t *bytes, size_t length) {
        if (bytes == nullptr || length <= kValues) return std::nullopt;
        if (!std::equal(kPreamble.begin(), kPreamble.end(), bytes)) return std::nullopt;
        const uint8_t root[] = {0, 0, 0, 4}, framing[] = {0, 0, 0, 2};
        if (std::memcmp(bytes + kRootLayer + 2, root, 4) != 0) return std::nullopt;
        if (std::memcmp(bytes + kFramingLayer + 2, framing, 4) != 0) return std::nullopt;
        if (bytes[kDmpLayer + 2] != 0x02 || bytes[kDmpLayer + 3] != 0xA1 || bytes[kStartCode] != 0) return std::nullopt;

        const size_t count = ReadBE16(bytes + kValueCount); // includes the start code
        if (count < 2 || count > 513 || kStartCode + count > length) return std::nullopt;

        SacnData out;
        out.universe = ReadBE16(bytes + kUniverse);
        out.priority = bytes[kPriority];
        if (out.universe < 1 || out.universe > kMaxSacnUniverse || out.priority > kMaxSacnPriority) return std::nullopt;
        std::copy_n(bytes + kCid, out.cid.size(), out.cid.begin());
        const auto *name = reinterpret_cast<const char *>(bytes + kSourceName);
        out.source_name.assign(name, strnlen(name, kSourceNameSize));
        out.sequence = bytes[kSequence];
        out.terminated = (bytes[kOptions] & kStreamTerminated) != 0;
        out.data.assign(bytes + kValues, bytes + kStartCode + count);
        return out;
    }

    uint32_t SacnMulticastAddress(uint16_t universe) {
        return 0xEFFF0000u | universe;
    }

    SacnCid RandomSacnCid() {
        std::random_device random;
        SacnCid cid;
        for (auto &byte: cid) byte = static_cast<uint8_t>(random());
        cid[6] = static_cast<uint8_t>((cid[6] & 0x0F) | 0x40); // version 4
        cid[8] = static_cast<uint8_t>((cid[8] & 0x3F) | 0x80); // RFC 4122 variant
        return cid;
    }
} // namespace archx
