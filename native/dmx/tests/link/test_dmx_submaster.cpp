// Ende-zu-Ende-Tests für DmxSubmaster: TCP-Rahmen vom "Master" -> LinkServer -> DmxOutput -> UDP/Art-Net.
// Der Master wird durch einen TcpClient ersetzt, das Art-Net-Ziel durch einen UdpReceiver (beides auf 127.0.0.1).
#include <cstdlib>
#include <filesystem>
#include <memory>

#include "../../include/link/dmx_submaster.h"
#include "dmx_link.pb.h"
#include "test_udp.h"

using namespace archx::dmx::link;
using namespace archx::test;

namespace {
struct Rig {
  UdpReceiver rx;
  SubmasterConfig cfg;
  std::unique_ptr<DmxSubmaster> sm;

  // parser: Standard ist der echte Protobuf-Parser (parseDmxFrame); die meisten Tests nutzen testParse,
  // damit sie unabhängig vom generierten Code laufen.
  explicit Rig(PayloadParser parser = testParse, double fps = 50.0) {
    cfg.link_port = 0;
    cfg.target_ip = "127.0.0.1";
    cfg.artnet_port = rx.port();
    cfg.frames_per_second = fps;
    sm = std::make_unique<DmxSubmaster>(cfg, std::move(parser));
    sm->Start();
  }
  bool sees(std::uint16_t universe, std::uint8_t fill, int ms = 2000) {
    return rx.waitForPacket([&](const ArtDmx& a) { return a.universe == universe && allEqual(a.data, fill); }, ms);
  }
};
}  // namespace

TEST(start_and_stop_are_quick_and_idempotent) {
  Rig r;
  CHECK(r.sm->link_port() != 0);
  auto t0 = std::chrono::steady_clock::now();
  r.sm->Stop();
  r.sm->Stop();
  auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
  CHECK(ms < 1000);
}

TEST(start_twice_throws) {
  Rig r;
  CHECK_THROWS(r.sm->Start(), std::logic_error);
}

TEST(stop_and_destructor_without_start_are_safe) {
  SubmasterConfig cfg;
  cfg.link_port = 0;
  DmxSubmaster a(cfg, testParse);
  a.Stop();
  { DmxSubmaster b(cfg, testParse); }
  CHECK(true);
}

TEST(start_on_a_busy_link_port_throws_and_leaves_nothing_running) {
  Rig first;
  UdpReceiver rx2;
  SubmasterConfig cfg;
  cfg.link_port = first.sm->link_port();          // schon belegt
  cfg.artnet_port = rx2.port();
  DmxSubmaster second(cfg, testParse);
  CHECK_THROWS(second.Start(), std::runtime_error);
  second.Stop();                                   // trotzdem harmlos
  CHECK_EQ(second.PacketsSent(), std::uint64_t{0});
  CHECK_EQ(rx2.collect(150).size(), std::size_t{0});
  // Ein Start mit freiem Port ist danach möglich (started_ blieb false):
  // (hier nur geprüft, dass es nicht hängt oder wirft)
}

TEST(a_link_frame_becomes_an_artnet_packet) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(wireMessage(0, 0x42)));
  CHECK(r.sees(0, 0x42));
}

TEST(a_link_frame_becomes_an_sacn_packet) {
  UdpReceiver rx;
  SubmasterConfig cfg;
  cfg.link_port = 0;
  cfg.protocol = archx::DmxProtocol::kSacn;
  cfg.sacn_port = rx.port();
  DmxSubmaster submaster(cfg, testParse);
  submaster.Start();
  TcpClient c;
  CHECK(c.connect(submaster.link_port()));
  CHECK(c.sendAll(wireMessage(0, 0x42)));
  Bytes raw = rx.nextRaw(2000);
  auto packet = archx::ParseSacnData(raw.data(), raw.size());
  CHECK(packet.has_value());
  CHECK_EQ(packet->universe, std::uint16_t{1});   // Leitung 0 = Show-Universum 1 = sACN-Universum 1
  CHECK(allEqual(packet->data, 0x42));
}

TEST(frames_are_repeated_at_the_configured_rate) {
  Rig r(testParse, 44.0);
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(wireMessage(0, 0x42)));
  CHECK(r.sees(0, 0x42));
  r.rx.flush();
  auto n = r.rx.collect(500).size();
  if (n < 10 || n > 40) ARCHX_FAIL_AT("in 500 ms kamen " + std::to_string(n) + " Pakete (erwartet etwa 22 bei 44 Hz)");
}

TEST(output_continues_after_the_master_disconnects) {
  Rig r;
  {
    TcpClient c;
    CHECK(c.connect(r.sm->link_port()));
    CHECK(c.sendAll(wireMessage(0, 0x42)));
    CHECK(r.sees(0, 0x42));
  }                                                // Master weg
  sleepMs(50);
  r.rx.flush();
  auto packets = r.rx.collect(300);
  CHECK(packets.size() >= 5);                      // die Lampen bleiben an
  for (auto& a : packets) CHECK(allEqual(a.data, 0x42));
}

TEST(a_newer_frame_replaces_the_older_one) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(wireMessage(0, 0x11)));
  CHECK(r.sees(0, 0x11));
  CHECK(c.sendAll(wireMessage(0, 0x22)));
  CHECK(r.sees(0, 0x22));
  sleepMs(50);
  r.rx.flush();
  for (auto& a : r.rx.collect(150)) CHECK(allEqual(a.data, 0x22));
}

TEST(two_universes_each_keep_their_own_data) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(concat({wireMessage(0, 0xA0), wireMessage(1, 0xA1)})));
  CHECK(r.sees(0, 0xA0));
  CHECK(r.sees(1, 0xA1));
}

TEST(the_maximum_link_universe_reaches_artnet) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(wireMessage(32767, 0x7E)));
  CHECK(r.sees(32767, 0x7E));
}

TEST(invalid_content_is_skipped_and_valid_frames_still_work) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(concat({wireMessage(0, 1, 100),            // falsche Größe
                          framed(Bytes{0xFF}),               // kein gültiger Inhalt
                          wireMessage(32768, 2),             // Universum zu groß (Session lehnt ab)
                          wireMessage(5, 0x55)})));
  CHECK(r.sees(5, 0x55));
  for (auto& a : r.rx.collect(150)) CHECK(a.universe == 5);   // nichts anderes wurde je ausgegeben
  CHECK(!c.waitForClose(200));                                // Verbindung ist noch offen
}

TEST(a_protocol_error_closes_only_that_connection_and_the_output_continues) {
  Rig r;
  TcpClient bad;
  CHECK(bad.connect(r.sm->link_port()));
  CHECK(bad.sendAll(wireMessage(0, 0x42)));
  CHECK(r.sees(0, 0x42));
  CHECK(bad.sendAll(Bytes{0, 0, 0, 0}));                      // Länge 0
  CHECK(bad.waitForClose());
  r.rx.flush();
  CHECK(r.rx.collect(200).size() >= 3);                       // Ausgabe läuft weiter
  TcpClient good;
  CHECK(good.connect(r.sm->link_port()));
  CHECK(good.sendAll(wireMessage(1, 0x66)));
  CHECK(r.sees(1, 0x66));
}

TEST(a_new_master_connection_takes_over) {
  Rig r;
  TcpClient a, b;
  CHECK(a.connect(r.sm->link_port()));
  CHECK(a.sendAll(wireMessage(0, 0x01)));
  CHECK(r.sees(0, 0x01));
  CHECK(b.connect(r.sm->link_port()));
  CHECK(a.waitForClose());
  CHECK(b.sendAll(wireMessage(0, 0x02)));
  CHECK(r.sees(0, 0x02));
}

TEST(stop_returns_quickly_closes_the_master_and_silences_the_output) {
  Rig r;
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(wireMessage(0, 0x42)));
  CHECK(r.sees(0, 0x42));
  auto t0 = std::chrono::steady_clock::now();
  r.sm->Stop();
  auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
  CHECK(ms < 1000);
  CHECK(c.waitForClose(500));
  sleepMs(50);
  r.rx.flush();
  CHECK_EQ(r.rx.collect(200).size(), std::size_t{0});         // nach dem Stoppen kommt nichts mehr
}

TEST(golden_proto_vectors_reach_artnet_with_the_real_parser) {
  Rig r(parseDmxFrame);                                       // echter Protobuf-Parser
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  Bytes all;
  for (auto& v : vectors().protos) {
    Bytes m = framed(v.wire);
    all.insert(all.end(), m.begin(), m.end());
  }
  CHECK(c.sendAll(all));
  for (auto& v : vectors().protos) {
    if (!r.sees(static_cast<std::uint16_t>(v.universe), v.fill))
      ARCHX_FAIL_AT("Vektor " + v.name + " kam nicht als Art-Net-Universum " + std::to_string(v.universe) + " an");
  }
}

namespace {
Bytes changeTo(const OutputSettings& settings) {
  DmxFrame change;
  change.output = settings;
  return framed(serializeDmxFrame(change));
}
OutputSettings artnet(const std::string& ip) { return {archx::DmxProtocol::kArtNet, ip, "", 100}; }

// Wartet auf einen Stand, der pred erfüllt. Netzwerkkarten können sich jederzeit dazwischen melden.
std::optional<archx::dmxlink::OutputStatus> statusWhere(TcpClient& c, const std::function<bool(const archx::dmxlink::OutputStatus&)>& pred) {
  for (int i = 0; i < 20; ++i) {
    const auto bytes = c.nextMessage();
    archx::dmxlink::OutputStatus status;
    if (!bytes || !status.ParseFromArray(bytes->data(), static_cast<int>(bytes->size()))) return std::nullopt;
    if (pred(status)) return status;
  }
  return std::nullopt;
}
auto targetIs(const std::string& ip) {
  return [ip](const archx::dmxlink::OutputStatus& s) { return s.settings().target_ip() == ip && s.error().empty(); };
}

struct SettingsFile {
  std::filesystem::path dir;
  SettingsFile() {
    std::string pattern = (std::filesystem::temp_directory_path() / "archx-submaster-XXXXXX").string();
    if (mkdtemp(pattern.data()) == nullptr) throw std::runtime_error("kein Ordner zum Testen");
    dir = pattern;
  }
  ~SettingsFile() { std::filesystem::remove_all(dir); }
  std::string path() const { return dir / "output.txt"; }
};
}  // namespace

TEST(the_master_moves_the_output_and_hears_about_it) {
  UdpReceiver rx;
  SubmasterConfig cfg;
  cfg.link_port = 0;
  cfg.target_ip = "127.0.0.2";                    // dort hört niemand zu
  cfg.artnet_port = rx.port();
  DmxSubmaster sm(cfg);
  sm.Start();
  TcpClient c;
  CHECK(c.connect(sm.link_port()));
  CHECK(statusWhere(c, targetIs("127.0.0.2")).has_value());   // gleich nach dem Verbinden
  CHECK(c.sendAll(wireMessage(0, 0x42)));
  CHECK(!rx.next(200).has_value());

  CHECK(c.sendAll(changeTo(artnet("127.0.0.1"))));
  CHECK(statusWhere(c, targetIs("127.0.0.1")).has_value());
  CHECK(rx.waitForPacket([](const ArtDmx& a) { return a.universe == 0 && allEqual(a.data, 0x42); }));  // ohne neuen Rahmen

  CHECK(c.sendAll(changeTo(artnet("nirgends"))));
  const auto refused = statusWhere(c, [](const auto& s) { return !s.error().empty(); });
  CHECK(refused.has_value());
  CHECK_EQ(refused->settings().target_ip(), std::string("127.0.0.1"));
  CHECK(c.sendAll(changeTo(artnet(std::string(60000, '1')))));  // die Meldung dazu muss noch in einen Rahmen passen
  CHECK(statusWhere(c, [](const auto& s) { return !s.error().empty(); }).has_value());
  rx.flush();
  CHECK(rx.next(500).has_value());                // die Lampen bleiben an
}

TEST(a_missing_network_card_is_named_and_changes_nothing) {
  Rig r(parseDmxFrame);
  TcpClient c;
  CHECK(c.connect(r.sm->link_port()));
  CHECK(c.sendAll(changeTo({archx::DmxProtocol::kSacn, "", "192.0.2.1", 100})));   // Adresse nur für Dokumentation
  const auto refused = statusWhere(c, [](const auto& s) { return !s.error().empty(); });
  CHECK(refused.has_value() && refused->error().find("192.0.2.1") != std::string::npos);
  CHECK(refused->settings().protocol() == archx::dmxlink::OutputSettings::ART_NET);
}

TEST(the_output_is_remembered_unless_the_command_line_names_one) {
  SettingsFile file;
  UdpReceiver rx;
  SubmasterConfig cfg;
  cfg.link_port = 0;
  cfg.target_ip = "127.0.0.2";
  cfg.artnet_port = rx.port();
  cfg.settings_file = file.path();
  {
    DmxSubmaster sm(cfg);
    sm.Start();
    CHECK_EQ(sm.status().settings.target_ip, std::string("127.0.0.2"));
    TcpClient c;
    CHECK(c.connect(sm.link_port()));
    CHECK(c.sendAll(changeTo(artnet("127.0.0.1"))));
    CHECK(statusWhere(c, targetIs("127.0.0.1")).has_value());
  }
  {
    DmxSubmaster sm(cfg);
    sm.Start();
    TcpClient c;
    CHECK(c.connect(sm.link_port()));
    CHECK(c.sendAll(wireMessage(0, 0x33)));
    CHECK(rx.waitForPacket([](const ArtDmx& a) { return allEqual(a.data, 0x33); }));
  }
  cfg.output_given = true;
  DmxSubmaster sm(cfg);
  sm.Start();
  CHECK_EQ(sm.status().settings.target_ip, std::string("127.0.0.2"));
}

TEST(a_remembered_card_that_is_gone_does_not_stop_the_start) {
  SettingsFile file;
  CHECK_EQ(SaveOutput(file.path(), {archx::DmxProtocol::kSacn, "", "192.0.2.1", 100}), std::string());
  UdpReceiver rx;
  SubmasterConfig cfg;
  cfg.link_port = 0;
  cfg.sacn_port = rx.port();
  cfg.settings_file = file.path();
  DmxSubmaster sm(cfg);
  sm.Start();
  CHECK(sm.status().settings.protocol == archx::DmxProtocol::kSacn);
  CHECK(sm.status().settings.interface_ip.empty());
  CHECK(sm.status().error.find("192.0.2.1") != std::string::npos);
}

TEST(the_master_hears_when_packets_do_not_go_out) {
  SubmasterConfig cfg;
  cfg.link_port = 0;
  cfg.target_ip = "127.0.0.1";
  cfg.artnet_port = 0;                            // dorthin kann nichts gesendet werden
  DmxSubmaster sm(cfg);
  sm.Start();
  TcpClient c;
  CHECK(c.connect(sm.link_port()));
  CHECK(c.sendAll(wireMessage(0, 1)));
  CHECK(waitFor([&] { return sm.SendErrors() > 0; }));
  sm.Observe();
  CHECK(sm.status().failing);
  CHECK(statusWhere(c, [](const auto& s) { return s.failing(); }).has_value());
}

ARCHX_TEST_MAIN()
