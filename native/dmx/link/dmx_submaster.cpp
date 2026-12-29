#include "../include/link/dmx_submaster.h"

#include <stdexcept>
#include <utility>

#include "../include/link/todo.h"

namespace archx::dmx::link {

namespace {
OutputSettings OutputOf(const SubmasterConfig& c) { return {c.protocol, c.target_ip, c.sacn_interface, c.sacn_priority}; }
}  // namespace

DmxSubmaster::DmxSubmaster(SubmasterConfig config, PayloadParser parser)
    : config_(std::move(config)),
      status_{OutputOf(config_), "", false, NetworkCards()},   // config_ ist als erstes Member schon fertig initialisiert
      output_(ConfigFor(status_.settings)),
      sink_(output_, [this](const OutputSettings& wanted) { ChangeOutput(wanted); }),
      server_(sink_, std::move(parser), [this] { return SerializeStatus(status()); }) {}

archx::DmxOutputConfig DmxSubmaster::ConfigFor(const OutputSettings& s) const {
  archx::DmxOutputConfig out;
  out.target_ip = s.target_ip;
  out.protocol = s.protocol;
  out.port = s.protocol == archx::DmxProtocol::kSacn ? config_.sacn_port : config_.artnet_port;
  out.priority = static_cast<std::uint8_t>(s.priority);
  // Nur Multicast fragt nach der Karte, zu einer Adresse findet das System den Weg selbst.
  if (s.target_ip.empty()) out.interface_ip = s.interface_ip;
  out.frames_per_second = config_.frames_per_second;
  return out;
}

OutputStatus DmxSubmaster::status() const {
  std::lock_guard<std::mutex> lock(status_mutex_);
  return status_;
}

void DmxSubmaster::ChangeOutput(const OutputSettings& wanted) {
  std::string error = CheckOutput(wanted);
  bool applied = false;
  if (error.empty()) {
    try {
      output_.Configure(ConfigFor(wanted));
      applied = true;
    } catch (const std::exception& e) {
      error = wanted.target_ip.empty() && !wanted.interface_ip.empty() ? "Keine Netzwerkkarte hat die Adresse " + wanted.interface_ip : e.what();
    }
  }
  if (applied && !config_.settings_file.empty()) {
    error = SaveOutput(config_.settings_file, wanted);
  }
  {
    std::lock_guard<std::mutex> lock(status_mutex_);
    if (applied) {
      status_.settings = wanted;
      status_.failing = false;
    }
    status_.error = error;
  }
  server_.notify();
}

void DmxSubmaster::Observe() {
  const std::uint64_t sent = PacketsSent(), errors = SendErrors();
  auto cards = NetworkCards();
  bool changed = false;
  {
    std::lock_guard<std::mutex> lock(status_mutex_);
    const OutputStatus before = status_;
    if (errors > seen_errors_) {
      status_.failing = true;
    } else if (sent > seen_sent_) {
      status_.failing = false;
    }
    status_.cards = std::move(cards);
    changed = !(status_ == before);
  }
  seen_sent_ = sent;
  seen_errors_ = errors;
  if (changed) server_.notify();
}

DmxSubmaster::~DmxSubmaster() { Stop(); }

void DmxSubmaster::Start() {
  // ZIEL
  //   Alle Teile in der richtigen Reihenfolge starten und bei einem Fehler nichts laufen lassen.
  //
  // SCHRITTE
  //   1. started_ schon true -> throw std::logic_error("DmxSubmaster already started").
  //   2. output_.Start();                     (wirft std::runtime_error, wenn das UDP-Socket fehlt; dann ist nichts gestartet)
  //   3. if (!server_.start(config_.link_port)) {
  //        output_.Stop();                    // sonst bleibt die Sendeschleife als Leiche zurück
  //        throw std::runtime_error("Link-Port ... belegt oder nicht bindbar");
  //      }
  //   4. started_ = true;
  //
  // WARUM DIESE REIHENFOLGE
  //   Zuerst die Ausgabe: Sobald der Server Verbindungen annimmt, können Rahmen schon ankommen, und die
  //   Sendeschleife muss bereit sein, sie weiterzugeben.
  //
  // FALLEN
  //   * Nach einem fehlgeschlagenen Start muss Stop()/der Destruktor trotzdem sicher sein.
  //   * Ein zweiter Start nach einem fehlgeschlagenen ist erlaubt (started_ blieb false).
  //
  // TEST
  //   test_dmx_submaster.cpp: start_twice_throws, start_on_busy_link_port_throws_and_leaves_nothing_running.

  if (started_) {
    throw std::logic_error("DmxSubmaster already started");
  }

  if (!config_.settings_file.empty() && !config_.output_given) {
    std::string error;
    const auto saved = LoadOutput(config_.settings_file, error);
    std::lock_guard<std::mutex> lock(status_mutex_);
    status_.error = error;
    if (saved) status_.settings = *saved;
    output_.Configure(ConfigFor(status_.settings));
  }

  try {
    output_.Start();
  } catch (const std::runtime_error&) {
    std::lock_guard<std::mutex> lock(status_mutex_);
    if (config_.output_given || status_.settings.interface_ip.empty()) throw;
    status_.error = "Keine Netzwerkkarte hat mehr die Adresse " + status_.settings.interface_ip + ", das System wählt eine aus";
    status_.settings.interface_ip.clear();
    output_.Configure(ConfigFor(status_.settings));
    output_.Start();
  }

  if (!server_.start(config_.link_port)) {
    output_.Stop();
    throw std::runtime_error("Link Port allready taken or not bound");
  }

  started_ = true;
}

void DmxSubmaster::Stop() {
  // ZIEL
  //   Sauber herunterfahren, in umgekehrter Startreihenfolge, beliebig oft aufrufbar.
  //
  // SCHRITTE
  //   1. server_.stop();    (idempotent; trennt den Master, beendet den Netzwerk-Thread)
  //   2. output_.Stop();    (idempotent laut dmx_output.h; beendet die Sendeschleife)
  //   3. started_ = false;
  //
  // FALLEN
  //   * Darf nicht werfen (läuft im Destruktor).
  //   * Reihenfolge nicht vertauschen: stoppst du zuerst die Ausgabe, kann der Server noch Rahmen an
  //     einen toten DmxOutput geben.
  //
  // TEST
  //   test_dmx_submaster.cpp: stop_is_idempotent..., stop_returns_quickly_and_silences_the_output.

  server_.stop();
  output_.Stop();
  started_ = false;
}

}  // namespace archx::dmx::link
