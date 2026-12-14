// Programm "dmx_submaster": nimmt Rahmen vom Master entgegen und sendet sie als Art-Net.
//
// TODO (kleiner Rest ohne eigenen Test; wird beim Handtest geprüft):
//
// ZIEL
//   Kommandozeile lesen, DmxSubmaster starten, auf Strg+C / SIGTERM warten, sauber beenden.
//
// SCHRITTE
//   1. ParseSubmasterArgs(argc, argv). !ok -> Fehlermeldung + SubmasterUsage() auf std::cerr, return 2.
//      help -> SubmasterUsage() auf std::cout, return 0.
//   2. Signale: std::atomic<bool> g_stop (Datei-static, ODER volatile sig_atomic_t) und mit sigaction
//      für SIGINT und SIGTERM einen Handler setzen, der nur g_stop = true schreibt.
//      (Im Handler sonst NICHTS tun: kein cout, kein join, keine Locks.)
//   3. DmxSubmaster submaster(result.config); try { submaster.Start(); } catch (const std::exception& e)
//      -> Meldung auf std::cerr, return 1.
//   4. Eine Zeile ausgeben: "dmx_submaster läuft: Link 127.0.0.1:<link_port>, Art-Net -> <ip>:<port>".
//   5. while (!g_stop) std::this_thread::sleep_for(100ms);
//   6. submaster.Stop(); return 0.
//
// FALLEN
//   * Ohne sigaction-Handler beendet Strg+C das Programm ohne Destruktoren: Rahmen bleiben unausgesendet
//     und der Master sieht einen harten Abbruch statt eines Schließens.
//   * SIGPIPE: Schreibt der Server in einen toten Socket, kann SIGPIPE das Programm töten.
//     LinkServer schreibt nur mit send(..., MSG_NOSIGNAL)? Der Server in 2.4 sendet nichts zurück,
//     trotzdem zur Sicherheit signal(SIGPIPE, SIG_IGN) setzen.
//
// CMake: siehe docs/step-2-6.md (Ziel "dmx_submaster").
#include <atomic>
#include <iostream>
#include <chrono>
#include <csignal>

#include "include/link/dmx_submaster.h"
#include "include/link/submaster_config.h"

namespace archx::dmx::link {
    class DmxSubmaster;
}

namespace  {
    std::atomic<bool> g_stop{false};

    void handleSignal(int) {
        g_stop.store(true, std::memory_order_relaxed);
    }
}//namespace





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

    std::cout << "dmx_submaster running: Link 127.0.0.1:" << result.config.link_port
          << ", Art-Net -> " << result.config.target_ip << ":"
          << result.config.artnet_port << "\n";

    while (!g_stop.load(std::memory_order_relaxed)) {
        std::this_thread::sleep_for(100ms);
    }

    submaster.Stop();
    return 0;
}