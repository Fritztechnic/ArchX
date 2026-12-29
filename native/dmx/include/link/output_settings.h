#pragma once
// Wohin und wie die DMX-Ausgabe sendet: was der Master ändern kann, was er darüber erfährt und wie es einen Neustart übersteht.
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

#include "../../ArtNet/dmx_output.h"

namespace archx::dmxlink {
class OutputSettings;
}

namespace archx::dmx::link {

struct OutputSettings {
  archx::DmxProtocol protocol = archx::DmxProtocol::kArtNet;
  std::string target_ip = "127.0.0.1";  // Unicast- oder Broadcast-Adresse; leer = sACN-Multicast
  std::string interface_ip;             // Adresse der Netzwerkkarte für Multicast; leer = das System wählt
  std::uint32_t priority = 100;         // nur sACN, 0..200

  bool operator==(const OutputSettings&) const = default;
};

struct NetworkCard {
  std::string name;
  std::string address;
  std::string broadcast;  // erreicht alle Geräte in diesem Netz

  bool operator==(const NetworkCard&) const = default;
};

struct OutputStatus {
  OutputSettings settings;  // was gerade gilt
  std::string error;        // leer = die letzte Änderung hat geklappt
  bool failing = false;     // das System nimmt gerade keine Pakete an
  std::vector<NetworkCard> cards;

  bool operator==(const OutputStatus&) const = default;
};

// Leer = brauchbar, sonst eine Meldung für den Benutzer.
std::string CheckOutput(const OutputSettings& settings);

// Eingeschaltete Netzwerkkarten mit IPv4 und Broadcast, ohne Loopback, nach Namen geordnet.
std::vector<NetworkCard> NetworkCards();

OutputSettings FromProto(const archx::dmxlink::OutputSettings& message);
void ToProto(const OutputSettings& settings, archx::dmxlink::OutputSettings& message);

// Inhalt einer Nachricht OutputStatus (schema/dmx_link.proto), ohne Rahmen.
std::vector<std::uint8_t> SerializeStatus(const OutputStatus& status);

// Liest gemerkte Einstellungen. nullopt, wenn es keine gibt oder sie nicht zu gebrauchen sind; dann steht der Grund in `error`,
// solange die Datei überhaupt existiert.
std::optional<OutputSettings> LoadOutput(const std::string& path, std::string& error);

// Merkt sich die Einstellungen, legt den Ordner bei Bedarf an. Leer = gelungen, sonst eine Meldung.
// Die alte Datei bleibt ganz, falls dabei etwas schiefgeht.
std::string SaveOutput(const std::string& path, const OutputSettings& settings);

}  // namespace archx::dmx::link
