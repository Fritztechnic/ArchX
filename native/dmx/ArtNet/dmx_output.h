// Declares the threaded DMX output interface for sending repeated Art-Net or sACN frames.

#pragma once

#include <atomic>
#include <cstdint>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "ArtNet/artnet_packet.h"
#include "sACN/sacn_packet.h"

namespace archx {
    enum class DmxProtocol { kArtNet, kSacn };

    struct DmxOutputConfig {
        std::string target_ip = "127.0.0.1"; // Target: a unicast or broadcast address.
        // Empty with sACN: each universe goes to its own multicast group.
        uint16_t port = kArtNetPort;
        double frames_per_second = 44.0;
        DmxProtocol protocol = DmxProtocol::kArtNet;

        // Only for sACN.
        uint8_t priority = 100; // 0..200, the highest source wins.
        std::string source_name = "ArchX";
        std::string interface_ip; // Address of the network card for multicast; empty = the system decides.
    };

    // Sends the latest frame for each universe in a fixed loop.
    // Frames are repeated even when unchanged because devices expect a regular data stream.
    // SetFrame can be called from any thread and never waits for the network.
    class DmxOutput {
    public:
        explicit DmxOutput(DmxOutputConfig config = {});

        ~DmxOutput(); // Stops the loop if it is still running.

        DmxOutput(const DmxOutput &) = delete;

        DmxOutput &operator=(const DmxOutput &) = delete;

        // Stores the latest frame for a universe.
        // Universe starts at 1 (up to 32768) and is sent as Art-Net universe universe-1, or as the same sACN universe.
        // Data has 1 to 512 values. Throws std::invalid_argument for invalid arguments.
        void SetFrame(uint16_t universe, const std::vector<uint8_t> &data);

        // Starts the send thread. Throws std::runtime_error if the configuration is invalid or the
        // socket cannot be created; nothing is running then.
        void Start();

        // Stops the loop and waits for the thread. Multiple calls are harmless.
        // With sACN, receivers are told that the stream ends, so they need not wait for their timeout.
        void Stop();

        // Changes where and how frames are sent; the frames themselves are kept. While running, the new
        // configuration is checked first: if it is invalid, std::runtime_error is thrown and sending
        // continues as before. Call it only from the thread that also starts and stops.
        void Configure(DmxOutputConfig config);

        // Number of packets sent across all universes.
        uint64_t PacketsSent() const;

        // Number of packets the system refused to send, for example because the network is down.
        uint64_t SendErrors() const;

    private:
        // Checks the configuration and opens a socket for it. Throws std::runtime_error.
        static int OpenSocket(const DmxOutputConfig &config);

        void Launch(int socket); // Starts the send thread, which must not be running.

        void Run(); // Send-thread loop.

        void Send(uint16_t universe, uint8_t sequence, const std::vector<uint8_t> &data, bool last);

        DmxOutputConfig config_;
        const SacnCid cid_ = RandomSacnCid();
        std::mutex mutex_; // Protects frames.
        std::map<uint16_t, std::vector<uint8_t> > frames_; // Universe (starting at 1) -> latest frame.
        std::atomic<bool> running_{false};
        std::atomic<uint64_t> packets_sent_{0};
        std::atomic<uint64_t> send_errors_{0};
        std::thread thread_;
        int socket_ = -1;
    };
} // namespace archx
