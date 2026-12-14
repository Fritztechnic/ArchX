#pragma once
// Mess-Nachricht ("Probe"): trägt nur eine laufende Nummer und den Sendezeitpunkt, den Rest füllt Padding auf die
// gewünschte Größe (z. B. 520 Bytes wie ein DMX-Rahmen, 16 Bytes wie ein Fader-Ereignis).
//
// Aufbau (little-endian), Referenzwerte in schema/testdata/bench_probe_vectors.txt:
//   Byte  0..7   seq      uint64
//   Byte  8..15  send_ns  int64, Uhr siehe clock.h
//   Byte 16..    Füllbytes 0xA5
#include <cstddef>
#include <cstdint>
#include <optional>
#include <vector>

namespace archx::bench {

inline constexpr std::size_t kProbeHeaderSize = 16;
inline constexpr std::size_t kMaxProbeSize = 65536;   // = größte erlaubte Rahmen-Payload der Link-Leitung

struct Probe {
  std::uint64_t seq = 0;
  std::int64_t send_ns = 0;
};

// Baut eine Probe der Gesamtgröße `size`. Wirft std::invalid_argument, wenn size < 16 oder > 65536.
std::vector<std::uint8_t> MakeProbe(std::uint64_t seq, std::int64_t send_ns, std::size_t size);

// Liest seq und send_ns. nullopt, wenn size < 16 (alles darüber ist gültig, das Padding wird nicht geprüft).
std::optional<Probe> ParseProbe(const std::uint8_t* data, std::size_t size);

}  // namespace archx::bench
