// Tests für output_settings: Prüfung, Merken in einer Datei und die Nachrichten an den Master.
#include <unistd.h>

#include <filesystem>
#include <fstream>

#include "../../include/link/output_settings.h"
#include "dmx_link.pb.h"
#include "test_support.h"

using namespace archx::dmx::link;
using namespace archx::test;

namespace {
struct TempDir {
  std::filesystem::path path;
  TempDir() {
    std::string pattern = (std::filesystem::temp_directory_path() / "archx-output-XXXXXX").string();
    if (mkdtemp(pattern.data()) == nullptr) throw std::runtime_error("kein Ordner zum Testen");
    path = pattern;
  }
  ~TempDir() { std::filesystem::remove_all(path); }
};
const OutputSettings kSacn{archx::DmxProtocol::kSacn, "", "192.168.1.20", 150};
}  // namespace

TEST(only_usable_settings_pass) {
  CHECK_EQ(CheckOutput({}), std::string());
  CHECK_EQ(CheckOutput(kSacn), std::string());
  CHECK(!CheckOutput({archx::DmxProtocol::kArtNet, "", "", 100}).empty());
  CHECK(!CheckOutput({archx::DmxProtocol::kArtNet, "192.168.1", "", 100}).empty());
  CHECK(!CheckOutput({archx::DmxProtocol::kSacn, "", "eth0", 100}).empty());
  CHECK(!CheckOutput({archx::DmxProtocol::kSacn, "", "", 201}).empty());
}

TEST(hostile_addresses_are_refused_with_a_short_message) {
  for (const std::string& ip : {std::string("127.0.0.1\0x", 11), std::string(1, '\0'), std::string(60000, '1')}) {
    const std::string target = CheckOutput({archx::DmxProtocol::kArtNet, ip, "", 100});
    const std::string card = CheckOutput({archx::DmxProtocol::kSacn, "", ip, 100});
    CHECK(!target.empty() && target.size() < 200);
    CHECK(!card.empty() && card.size() < 200);
  }
}

TEST(settings_survive_in_a_file_and_the_folder_is_created) {
  TempDir dir;
  const std::string file = dir.path / "config" / "output.txt";
  std::string error;
  CHECK(!LoadOutput(file, error).has_value());
  CHECK(error.empty());  // noch nie etwas gemerkt ist kein Fehler
  for (const OutputSettings& s : {kSacn, OutputSettings{archx::DmxProtocol::kArtNet, "10.0.0.255", "", 0}}) {
    CHECK_EQ(SaveOutput(file, s), std::string());
    const auto loaded = LoadOutput(file, error);
    CHECK(loaded.has_value() && *loaded == s);
  }
  CHECK(error.empty());
  CHECK(!std::filesystem::exists(file + ".new"));
}

TEST(a_broken_file_is_reported_and_ignored) {
  TempDir dir;
  const std::string file = dir.path / "output.txt";
  for (const char* text : {"", "was ist das", "protocol: ART_NET target_ip: \"nirgends\"", "protocol: SACN priority: 900"}) {
    std::ofstream(file) << text;
    std::string error;
    CHECK(!LoadOutput(file, error).has_value());
    CHECK(!error.empty());
  }
}

TEST(a_file_that_cannot_be_written_is_reported) {
  TempDir dir;
  std::ofstream(dir.path / "file") << "x";
  CHECK(!SaveOutput(dir.path / "file" / "output.txt", kSacn).empty());
}

TEST(the_status_carries_everything) {
  const auto bytes = SerializeStatus({kSacn, "geht nicht", true, {{"eth0", "192.168.1.20", "192.168.1.255"}}});
  archx::dmxlink::OutputStatus m;
  CHECK(m.ParseFromArray(bytes.data(), static_cast<int>(bytes.size())));
  CHECK(FromProto(m.settings()) == kSacn);
  CHECK_EQ(m.error(), std::string("geht nicht"));
  CHECK(m.failing());
  CHECK_EQ(m.cards_size(), 1);
  CHECK_EQ(m.cards(0).name() + m.cards(0).address() + m.cards(0).broadcast(), std::string("eth0192.168.1.20192.168.1.255"));
}

TEST(network_cards_leave_out_loopback) {
  for (const NetworkCard& card : NetworkCards()) {
    CHECK(!card.name.empty() && !card.broadcast.empty());
    CHECK(card.address.rfind("127.", 0) != 0);
  }
}

ARCHX_TEST_MAIN()
