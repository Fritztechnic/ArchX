#pragma once
// Sender der Messung: verbindet sich mit dem Empfänger und schickt ein Szenario als Rahmen (4 Bytes Länge + Probe).
#include <cstdint>
#include <string>

#include "scenario.h"

namespace archx::bench {

struct SenderOptions {
  std::string host = "127.0.0.1";
  std::uint16_t port = 0;
  bool tcp_nodelay = true;      // setsockopt(TCP_NODELAY): kein Nagle-Algorithmus
  double seconds = 0;           // > 0 überschreibt die Dauer des Szenarios
  int connect_timeout_ms = 2000;
};

struct SenderResult {
  bool connected = false;
  std::string error;                  // leer bei Erfolg
  std::uint64_t sent = 0;             // gesendete Proben (jede Nachricht zählt, nicht jeder Takt)
  std::uint64_t skipped_ticks = 0;    // Takte, die zu spät waren und übersprungen wurden (Summe über alle Ströme)
  double duration_s = 0;              // tatsächliche Laufzeit
};

// Läuft synchron, bis die Dauer um ist, schließt dann die Sendeseite (shutdown(SHUT_WR), danach close).
//
// Regeln (test_bench_loopback.cpp):
//  - Die Sequenznummern zählen über ALLE Ströme gemeinsam von 0 aufwärts ohne Lücken.
//  - Jede Probe trägt NowNs() unmittelbar vor ihrem send(); bei batched teilen sich alle Proben eines Takts denselben
//    Zeitstempel (genommen vor dem Aufbau des Puffers).
//  - Mehrere Ströme: immer der Strom mit dem frühesten Sollzeitpunkt kommt als Nächster dran (ein Takt-Planer je Strom).
//  - Kein Verbinden möglich: connected = false, error gefüllt, nichts gesendet; wirft nicht.
SenderResult RunSender(const Scenario& scenario, const SenderOptions& options);

}  // namespace archx::bench
