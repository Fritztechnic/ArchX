// Declares the sACN (ANSI E1.31) data packet and functions to build and parse it.

#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace archx {
    // UDP port used to send and receive sACN.
    constexpr uint16_t kSacnPort = 5568;
    constexpr uint16_t kMaxSacnUniverse = 63999;
    constexpr uint8_t kMaxSacnPriority = 200;

    // Identifies one sender. Receivers use it to tell several sources of the same universe apart.
    using SacnCid = std::array<uint8_t, 16>;

    struct SacnData {
        SacnCid cid{};
        std::string source_name; // At most 63 bytes are sent.
        uint8_t priority = 100; // 0..200, the highest source wins.
        uint8_t sequence = 0;
        bool terminated = false; // The source is about to stop sending this universe.
        uint16_t universe = 1; // 1..63999
        std::vector<uint8_t> data; // 1 to 512 DMX values, without the start code.
    };

    // Throws std::invalid_argument if universe, priority or data size is out of range.
    std::vector<uint8_t> BuildSacnData(const SacnData &packet);

    // Returns std::nullopt if the packet is no valid sACN data packet with DMX values (start code zero).
    std::optional<SacnData> ParseSacnData(const uint8_t *bytes, size_t length);

    // The multicast group of a universe, 239.255.<high byte>.<low byte>, in host byte order.
    uint32_t SacnMulticastAddress(uint16_t universe);

    // A random identifier (UUID version 4).
    SacnCid RandomSacnCid();
} // namespace archx
