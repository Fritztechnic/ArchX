#pragma once
// Kommandozeilen-Einstellungen des DMX-Submasters.
#include <cstdint>
#include <string>

#include "../../ArtNet/dmx_output.h"

namespace archx::dmx::link {

struct SubmasterConfig {
  std::uint16_t link_port = 46101;        // TCP-Port für die Verbindung vom Master (nur 127.0.0.1). 0 = frei wählen (Tests)
  archx::DmxProtocol protocol = archx::DmxProtocol::kArtNet;
  std::string target_ip = "127.0.0.1";    // Ziel: Unicast- oder Broadcast-Adresse; leer = sACN-Multicast
  std::uint16_t artnet_port = 6454;       // UDP-Port des Art-Net-Ziels
  std::uint16_t sacn_port = archx::kSacnPort;   // UDP-Port für sACN, vom Standard festgelegt (Tests ändern ihn)
  std::uint8_t sacn_priority = 100;       // 0..200, bei mehreren Sendern gewinnt der höchste Wert
  std::string sacn_interface;             // Adresse der Netzwerkkarte für Multicast; leer = das System wählt
  double frames_per_second = 44.0;        // Wiederholrate der Sendeschleife
  std::string settings_file;              // merkt sich, wohin der Master die Ausgabe schickt; leer = nur bis zum Ende
  bool output_given = false;              // die Ausgabe steht in der Kommandozeile, die gemerkte bleibt beim Start außen vor
};

struct ParseResult {
  bool ok = false;        // false: error enthält eine verständliche Meldung
  bool help = false;      // true bei --help / -h (dann ist ok auch true)
  SubmasterConfig config;
  std::string error;
};

// Parst argv (argv[0] ist der Programmname und wird übersprungen). Siehe submaster_config.cpp.
ParseResult ParseSubmasterArgs(int argc, const char* const* argv);

// Hilfe (fertig): Text für --help und für Fehlermeldungen.
inline std::string SubmasterUsage() {
  return "Aufruf: dmx_submaster [Optionen]\n"
         "  --link-port N     TCP-Port für den Master, 0..65535   (Vorgabe 46101, nur 127.0.0.1)\n"
         "  --protocol P      artnet oder sacn                    (Vorgabe artnet)\n"
         "  --target-ip A     Ziel, IPv4-Adresse                  (Vorgabe Art-Net: 127.0.0.1, sACN: Multicast)\n"
         "  --artnet-port N   Art-Net-UDP-Port, 1..65535          (Vorgabe 6454)\n"
         "  --priority N      sACN-Priorität, 0..200              (Vorgabe 100)\n"
         "  --interface-ip A  Netzwerkkarte für sACN-Multicast    (Vorgabe: das System wählt)\n"
         "  --settings DATEI  merkt sich, was in der GUI als Ausgabe eingestellt wird, und beginnt damit\n"
         "                    (nur ohne --protocol, --target-ip, --priority und --interface-ip)\n"
         "  --fps X           Wiederholrate, 1..100               (Vorgabe 44)\n"
         "  --help, -h        diese Hilfe\n";
}

}  // namespace archx::dmx::link
