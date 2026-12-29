#pragma once
// Der komplette DMX-Submaster als Klasse (testbar ohne eigenen Prozess):
//   Master --TCP--> LinkServer --> DmxOutputSink --> DmxOutput --UDP--> Art-Net-Ziel
#include <cstdint>
#include <mutex>

#include "../../ArtNet/dmx_output.h"
#include "dmx_frame_proto.h"
#include "dmx_output_sink.h"
#include "link_server.h"
#include "output_settings.h"
#include "submaster_config.h"

namespace archx::dmx::link {

class DmxSubmaster {
 public:
  // parser: nur für Tests austauschbar; Standard ist der Protobuf-Parser.
  explicit DmxSubmaster(SubmasterConfig config, PayloadParser parser = parseDmxFrame);
  ~DmxSubmaster();  // ruft Stop(); darf nicht werfen
  DmxSubmaster(const DmxSubmaster&) = delete;
  DmxSubmaster& operator=(const DmxSubmaster&) = delete;

  // Startet zuerst die Sendeschleife, dann den LinkServer. Steht in der Kommandozeile keine Ausgabe, gilt die gemerkte.
  // Gibt es deren Netzwerkkarte nicht mehr, sucht das System eine aus: lieber Licht über die falsche Karte als gar keins.
  //  - zweiter Aufruf: std::logic_error
  //  - Link-Port belegt/nicht bindbar: std::runtime_error, und es läuft danach NICHTS mehr
  //    (die schon gestartete Sendeschleife wird wieder gestoppt)
  //  - Sendesocket nicht anlegbar: std::runtime_error von DmxOutput::Start (ebenfalls nichts übrig)
  void Start();

  // Stoppt zuerst den LinkServer (keine neuen Rahmen), dann die Sendeschleife. Idempotent, wirft nicht.
  void Stop();

  // Der tatsächlich gebundene Link-Port (nach Start; bei link_port == 0 der vom System gewählte).
  std::uint16_t link_port() const { return server_.port(); }

  // Was gerade gilt, so wie es auch der Master erfährt.
  OutputStatus status() const;

  // Regelmäßig aus dem Thread aufrufen, der startet und stoppt: merkt, ob Pakete hinausgehen und welche Netzwerkkarten
  // es gibt, und sagt es dem Master, wenn sich etwas ändert.
  void Observe();

  std::uint64_t PacketsSent() const { return output_.PacketsSent(); }
  std::uint64_t SendErrors() const { return output_.SendErrors(); }
  std::uint64_t RejectedFrames() const { return sink_.rejectedFrames(); }

 private:
  archx::DmxOutputConfig ConfigFor(const OutputSettings& settings) const;
  void ChangeOutput(const OutputSettings& wanted);  // im Netzwerk-Thread, wirft nicht

  SubmasterConfig config_;
  mutable std::mutex status_mutex_;
  OutputStatus status_;
  std::uint64_t seen_sent_ = 0, seen_errors_ = 0;  // nur für Observe
  // REIHENFOLGE ist Absicht: Member werden in umgekehrter Reihenfolge zerstört. Der Server (liest
  // und ruft den Sink) muss vor Sink und Ausgabe weg sein, der Sink vor der Ausgabe, auf die er zeigt.
  archx::DmxOutput output_;
  DmxOutputSink sink_;
  LinkServer server_;
  bool started_ = false;
};

}  // namespace archx::dmx::link
