// Programm "dmx_submaster": nimmt Rahmen vom Master entgegen und sendet sie als Art-Net oder sACN.
#include <atomic>
#include <chrono>
#include <csignal>
#include <exception>
#include <iostream>
#include <thread>

#include "include/link/dmx_submaster.h"
#include "include/link/submaster_config.h"

namespace  {
    std::atomic<bool> g_stop{false};

    void handleSignal(int) {
        g_stop.store(true, std::memory_order_relaxed);
    }
} // namespace

int main(int argc, char* argv[]) {
    using namespace std::chrono_literals;
    using archx::dmx::link::DmxSubmaster;
    using archx::dmx::link::ParseSubmasterArgs;
    using archx::dmx::link::SubmasterUsage;

    const auto result = ParseSubmasterArgs(argc, argv);
    if (!result.ok) {
        std::cerr << result.error << "\n" << SubmasterUsage() << "\n";
        return 2;
    }

    if (result.help) {
        std::cout << SubmasterUsage() << "\n";
        return 0;
    }

    std::signal(SIGPIPE, SIG_IGN);

    struct sigaction sa {};
    sa.sa_handler = handleSignal;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = 0;
    sigaction(SIGINT, &sa, nullptr);
    sigaction(SIGTERM, &sa, nullptr);

    DmxSubmaster submaster(result.config);

    try {
        submaster.Start();
    }catch (const std::exception& e) {
        std::cerr << "Error while starting dmx_submaster: " << e.what() << "\n";
        return 1;
    }

    std::cout << "dmx_submaster running: Link 127.0.0.1:" << submaster.link_port() << ", ";
    const auto started = submaster.status();
    const auto& output = started.settings;
    if (output.protocol == archx::DmxProtocol::kSacn) {
        std::cout << "sACN -> " << (output.target_ip.empty() ? "multicast" : output.target_ip) << ":" << result.config.sacn_port;
    } else {
        std::cout << "Art-Net -> " << output.target_ip << ":" << result.config.artnet_port;
    }
    std::cout << std::endl; // flush: another program may wait for this line
    if (!started.error.empty()) {
        std::cerr << started.error << "\n";
    }

    // Say once when sending starts to fail and once when it works again, not for every packet.
    bool failing = false;
    while (!g_stop.load(std::memory_order_relaxed)) {
        std::this_thread::sleep_for(100ms);
        submaster.Observe();
        if (submaster.status().failing != failing) {
            failing = !failing;
            std::cerr << (failing ? "DMX packets cannot be sent, still trying\n" : "DMX packets are sent again\n");
        }
    }

    submaster.Stop();
    return 0;
}
