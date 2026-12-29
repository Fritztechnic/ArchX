// Implements a threaded UDP sender that periodically sends the latest DMX frame per universe.

#include "dmx_output.h"

#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <chrono>
#include <cmath>
#include <stdexcept>
#include <utility>

namespace archx {
    DmxOutput::DmxOutput(DmxOutputConfig config) : config_(std::move(config)) {
    }

    DmxOutput::~DmxOutput() {
        Stop();
    }

    void DmxOutput::SetFrame(uint16_t universe, const std::vector<uint8_t> &data) {
        if (universe < 1 || universe > 32768) {
            throw std::invalid_argument("Invalid universe");
        }

        if (data.size() < 1 || data.size() > 512) {
            throw std::invalid_argument("Invalid data size");
        }

        std::lock_guard<std::mutex> lock(mutex_);
        frames_.insert_or_assign(universe, data);
    }

    void DmxOutput::Start() {
        if (!running_) {
            Launch(OpenSocket(config_));
        }
    }

    void DmxOutput::Configure(DmxOutputConfig config) {
        if (!running_) {
            config_ = std::move(config);
            return;
        }
        const int next = OpenSocket(config);
        Stop();
        config_ = std::move(config);
        Launch(next);
    }

    void DmxOutput::Launch(int socket) {
        socket_ = socket;
        running_ = true;
        thread_ = std::thread(&DmxOutput::Run, this);
    }

    int DmxOutput::OpenSocket(const DmxOutputConfig &config) {
        // Check here: an exception in the send thread would end the whole program.
        in_addr target{};
        const bool multicast = config.protocol == DmxProtocol::kSacn && config.target_ip.empty();
        if (!multicast && inet_pton(AF_INET, config.target_ip.c_str(), &target) != 1) {
            throw std::runtime_error("Invalid target IP address: " + config.target_ip);
        }
        if (!std::isfinite(config.frames_per_second) || config.frames_per_second <= 0) {
            throw std::runtime_error("The frame rate must be greater than zero");
        }
        if (config.priority > kMaxSacnPriority) {
            throw std::runtime_error("The sACN priority must be at most 200");
        }
        in_addr interface{};
        if (!config.interface_ip.empty() && inet_pton(AF_INET, config.interface_ip.c_str(), &interface) != 1) {
            throw std::runtime_error("Invalid interface address: " + config.interface_ip);
        }

        const int fd = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
        if (fd == -1) {
            throw std::runtime_error("Could not create socket");
        }

        int broadcast = 1;
        if (setsockopt(fd, SOL_SOCKET, SO_BROADCAST,
                       reinterpret_cast<const char *>(&broadcast), sizeof(broadcast)) == -1) {
            close(fd);
            throw std::runtime_error("Could not set socket to broadcast");
        }
        if (!config.interface_ip.empty() &&
            setsockopt(fd, IPPROTO_IP, IP_MULTICAST_IF, &interface, sizeof(interface)) == -1) {
            close(fd);
            throw std::runtime_error("No network card has the address " + config.interface_ip);
        }
        return fd;
    }

    void DmxOutput::Stop() {
        running_ = false;
        if (thread_.joinable()) {
            thread_.join();
        }

        if (socket_ != -1) {
            close(socket_);
            socket_ = -1;
        }
    }

    uint64_t DmxOutput::PacketsSent() const {
        return packets_sent_.load();
    }

    uint64_t DmxOutput::SendErrors() const {
        return send_errors_.load();
    }

    void DmxOutput::Send(uint16_t universe, uint8_t sequence, const std::vector<uint8_t> &data, bool last) {
        sockaddr_in addr{};
        addr.sin_family = AF_INET;
        addr.sin_port = htons(config_.port);

        std::vector<uint8_t> packet;
        if (config_.protocol == DmxProtocol::kSacn) {
            packet = BuildSacnData({cid_, config_.source_name, config_.priority, sequence, last, universe, data});
        } else {
            packet = BuildArtDmx(universe - 1, sequence, data);
        }
        if (config_.target_ip.empty()) {
            addr.sin_addr.s_addr = htonl(SacnMulticastAddress(universe));
        } else {
            inet_pton(AF_INET, config_.target_ip.c_str(), &addr.sin_addr); // checked in Start()
        }

        const ssize_t sent = sendto(socket_, packet.data(), packet.size(), 0,
                                    reinterpret_cast<const sockaddr *>(&addr), sizeof(addr));
        if (sent == static_cast<ssize_t>(packet.size())) {
            ++packets_sent_;
        } else {
            ++send_errors_; // For example an unplugged cable. The loop repeats the frame anyway.
        }
    }

    void DmxOutput::Run() {
        const auto tick = std::chrono::duration_cast<std::chrono::steady_clock::duration>(
            std::chrono::duration<double>(1.0 / config_.frames_per_second));

        auto next_tick = std::chrono::steady_clock::now();

        std::map<uint16_t, uint8_t> sequences;

        while (running_) {
            std::map<uint16_t, std::vector<uint8_t> > frames;

            {
                std::lock_guard<std::mutex> lock(mutex_);
                frames = frames_;
            }

            for (const auto &[universe, data]: frames) {
                uint8_t &sequence = sequences[universe];

                if (sequence == 0 || sequence == 255) {
                    sequence = 1;
                } else {
                    sequence++;
                }

                Send(universe, sequence, data, false);
            }

            next_tick += tick;

            auto now = std::chrono::steady_clock::now();

            if (next_tick < now - tick) {
                next_tick = now;
            }


            std::this_thread::sleep_until(next_tick);
        }

        // E1.31 asks for three final packets per universe because one may get lost.
        if (config_.protocol == DmxProtocol::kSacn) {
            std::lock_guard<std::mutex> lock(mutex_);
            for (int repeat = 0; repeat < 3; ++repeat) {
                for (auto &[universe, sequence]: sequences) {
                    sequence = sequence == 255 ? 1 : sequence + 1;
                    Send(universe, sequence, frames_.at(universe), true);
                }
            }
        }
    }
} // namespace archx
