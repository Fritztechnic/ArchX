#pragma once
// Hilfe (fertig): Die Messszenarien. Die Tabelle ist Daten, keine Logik; ScenarioTest prüft sie auf Stimmigkeit.
#include <cstddef>
#include <string>
#include <vector>

namespace archx::bench {

// Ein Strom von Nachrichten innerhalb eines Szenarios.
struct StreamSpec {
  std::size_t message_size;   // Größe der Probe (Payload) in Bytes, 16 .. 65536
  double hz;                  // Takte pro Sekunde
  int burst;                  // Nachrichten pro Takt
  bool batched;               // true: alle Nachrichten eines Takts in EINEM send(); false: je Nachricht ein send()
};

struct Scenario {
  std::string name;
  double seconds;             // Standarddauer
  std::vector<StreamSpec> streams;   // mehrere Ströme laufen über DIESELBE Verbindung
};

inline const std::vector<Scenario>& BuiltinScenarios() {
  static const std::vector<Scenario> kScenarios = {
      // Ein Universum mit der DMX-Rate.
      {"dmx_1u_44hz", 10.0, {{520, 44.0, 1, false}}},
      // 64 Universen je Takt, jedes in einem eigenen send() (Nagle-Falle: viele kleine Schreibvorgänge hintereinander).
      {"dmx_64u_44hz_burst", 10.0, {{520, 44.0, 64, false}}},
      // Dasselbe, aber alle 64 Rahmen in einem send() (so schreibt der DmxLinkClient heute).
      {"dmx_64u_44hz_batched", 10.0, {{520, 44.0, 64, true}}},
      // Kleine Ereignisse wie Fader-Bewegungen oder Tasten.
      {"events_1khz", 10.0, {{16, 1000.0, 1, false}}},
      // Lastgrenze.
      {"events_10khz", 10.0, {{16, 10000.0, 1, false}}},
      // Ereignisse und DMX-Stoß auf derselben Leitung (Kopf-der-Schlange-Effekt).
      {"mixed_dmx64_events1khz", 10.0, {{520, 44.0, 64, true}, {16, 1000.0, 1, false}}},
  };
  return kScenarios;
}

inline const Scenario* FindScenario(const std::string& name) {
  for (const auto& s : BuiltinScenarios()) {
    if (s.name == name) return &s;
  }
  return nullptr;
}

}  // namespace archx::bench
