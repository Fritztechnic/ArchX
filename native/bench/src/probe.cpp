#include "../include/bench/probe.h"

#include <stdexcept>

#include "../include/bench/todo.h"

namespace archx::bench {

std::vector<std::uint8_t> MakeProbe(std::uint64_t seq, std::int64_t send_ns, std::size_t size) {
  // ZIEL
  //   Eine Mess-Nachricht der Gesamtgröße `size` bauen, aus der der Empfänger Nummer und Sendezeit wieder lesen kann.
  //
  // EIN-/AUSGABE (Beispiele; die vollständigen Bytes stehen in schema/testdata/bench_probe_vectors.txt)
  //   MakeProbe(1, 1000000, 16)  -> 01 00 00 00 00 00 00 00 | 40 42 0f 00 00 00 00 00      (16 Bytes)
  //   MakeProbe(0, 0, 520)       -> 520 Bytes: 16 Nullbytes, danach 504 x 0xA5
  //   MakeProbe(0, 0, 15)        -> std::invalid_argument
  //
  // SCHRITTE
  //   1. size < kProbeHeaderSize oder size > kMaxProbeSize -> std::invalid_argument.
  //   2. std::vector<std::uint8_t> out(size, 0xA5);   // Füllbytes gleich überall, den Kopf überschreibst du gleich
  //   3. seq in Bytes 0..7 schreiben: out[i] = (seq >> (8 * i)) & 0xFF, i = 0..7 (niedrigstes Byte zuerst).
  //   4. send_ns in Bytes 8..15 genauso. send_ns ist vorzeichenbehaftet: erst in uint64_t umwandeln
  //      (static_cast<std::uint64_t>(send_ns)), dann schieben; Schieben negativer Zahlen ist unschön.
  //
  // FALLEN
  //   * Nicht memcpy(&seq, ...): hängt von der Byte-Reihenfolge des Rechners ab. Einzeln schieben ist überall gleich.
  //   * send_ns = -1 muss als 8 x 0xFF ankommen (Vektor "send_ns_negative").
  //
  // TEST
  //   test_bench_probe.cpp (Referenzwerte, Grenzen, Rundreise).
  (void)seq;
  (void)send_ns;
  (void)size;
  ARCHX_TODO("MakeProbe");
}

std::optional<Probe> ParseProbe(const std::uint8_t* data, std::size_t size) {
  // ZIEL
  //   Das Gegenstück zu MakeProbe: Nummer und Sendezeit aus den ersten 16 Bytes lesen.
  //
  // SCHRITTE
  //   1. data == nullptr oder size < kProbeHeaderSize -> std::nullopt.
  //   2. uint64_t seq = 0; für i = 0..7: seq |= static_cast<std::uint64_t>(data[i]) << (8 * i).
  //   3. Genauso uint64_t raw aus Bytes 8..15, dann send_ns = static_cast<std::int64_t>(raw).
  //   4. Probe{seq, send_ns} zurückgeben. Das Füllmaterial ab Byte 16 wird NICHT geprüft.
  //
  // FALLEN
  //   * static_cast<uint64_t>(data[i]) VOR dem Schieben: sonst wird mit 32 Bit gerechnet und das hohe Byte geht verloren.
  //
  // TEST
  //   test_bench_probe.cpp
  (void)data;
  (void)size;
  ARCHX_TODO("ParseProbe");
}

}  // namespace archx::bench
