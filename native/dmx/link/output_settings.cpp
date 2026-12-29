#include "../include/link/output_settings.h"

#include <arpa/inet.h>
#include <google/protobuf/text_format.h>
#include <ifaddrs.h>
#include <net/if.h>

#include <algorithm>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <system_error>
#include <tuple>

#include "dmx_link.pb.h"

namespace archx::dmx::link {

namespace {

bool IsIpv4(const std::string& address) {
  // inet_pton hört beim ersten Nullbyte auf und sähe nicht, was dahinter noch steht.
  if (address.size() >= INET_ADDRSTRLEN || address.find('\0') != std::string::npos) {
    return false;
  }
  in_addr parsed{};
  return inet_pton(AF_INET, address.c_str(), &parsed) == 1;
}

std::string NotAnAddress(const std::string& text) {
  // Beliebig Langes von der Leitung gehört nicht in die Meldung, sie muss selbst wieder in einen Rahmen passen.
  return text.size() < 40 ? "„" + text + "“ ist keine IPv4-Adresse" : "Das ist keine IPv4-Adresse";
}

std::string TextOf(const sockaddr* address) {
  char text[INET_ADDRSTRLEN] = {};
  inet_ntop(AF_INET, &reinterpret_cast<const sockaddr_in*>(address)->sin_addr, text, sizeof text);
  return text;
}

}  // namespace

std::string CheckOutput(const OutputSettings& s) {
  if (s.target_ip.empty() ? s.protocol != archx::DmxProtocol::kSacn : !IsIpv4(s.target_ip)) {
    return s.target_ip.empty() ? "Art-Net braucht eine Zieladresse" : NotAnAddress(s.target_ip);
  }
  if (!s.interface_ip.empty() && !IsIpv4(s.interface_ip)) {
    return NotAnAddress(s.interface_ip);
  }
  if (s.priority > archx::kMaxSacnPriority) {
    return "Die sACN-Priorität geht nur bis 200";
  }
  return "";
}

std::vector<NetworkCard> NetworkCards() {
  std::vector<NetworkCard> cards;
  ifaddrs* list = nullptr;
  if (getifaddrs(&list) != 0) {
    return cards;
  }
  for (const ifaddrs* i = list; i != nullptr; i = i->ifa_next) {
    const unsigned wanted = IFF_UP | IFF_BROADCAST;
    if (i->ifa_addr == nullptr || i->ifa_addr->sa_family != AF_INET || (i->ifa_flags & wanted) != wanted ||
        (i->ifa_flags & IFF_LOOPBACK) != 0 || i->ifa_broadaddr == nullptr) {
      continue;
    }
    cards.push_back({i->ifa_name, TextOf(i->ifa_addr), TextOf(i->ifa_broadaddr)});
  }
  freeifaddrs(list);
  std::sort(cards.begin(), cards.end(),
            [](const auto& a, const auto& b) { return std::tie(a.name, a.address) < std::tie(b.name, b.address); });
  return cards;
}

OutputSettings FromProto(const archx::dmxlink::OutputSettings& message) {
  return {message.protocol() == archx::dmxlink::OutputSettings::SACN ? archx::DmxProtocol::kSacn : archx::DmxProtocol::kArtNet,
          message.target_ip(), message.interface_ip(), message.priority()};
}

void ToProto(const OutputSettings& settings, archx::dmxlink::OutputSettings& message) {
  message.set_protocol(settings.protocol == archx::DmxProtocol::kSacn ? archx::dmxlink::OutputSettings::SACN
                                                                      : archx::dmxlink::OutputSettings::ART_NET);
  message.set_target_ip(settings.target_ip);
  message.set_interface_ip(settings.interface_ip);
  message.set_priority(settings.priority);
}

std::vector<std::uint8_t> SerializeStatus(const OutputStatus& status) {
  archx::dmxlink::OutputStatus message;
  ToProto(status.settings, *message.mutable_settings());
  message.set_error(status.error);
  message.set_failing(status.failing);
  for (const NetworkCard& card : status.cards) {
    auto* entry = message.add_cards();
    entry->set_name(card.name);
    entry->set_address(card.address);
    entry->set_broadcast(card.broadcast);
  }
  const std::string bytes = message.SerializeAsString();
  return {bytes.begin(), bytes.end()};
}

std::optional<OutputSettings> LoadOutput(const std::string& path, std::string& error) {
  std::error_code ignored;
  if (!std::filesystem::exists(path, ignored)) {
    return std::nullopt;
  }
  std::ifstream file(path);
  const std::string text{std::istreambuf_iterator<char>(file), {}};
  archx::dmxlink::OutputSettings message;
  // Eine leere Datei wäre lesbar und hieße Art-Net ohne Ziel, das fängt CheckOutput ab.
  if (!file || !google::protobuf::TextFormat::ParseFromString(text, &message)) {
    error = "Die gemerkte Ausgabe ist nicht lesbar: " + path;
    return std::nullopt;
  }
  const OutputSettings settings = FromProto(message);
  if (const std::string reason = CheckOutput(settings); !reason.empty()) {
    error = "Die gemerkte Ausgabe ist nicht brauchbar: " + reason;
    return std::nullopt;
  }
  return settings;
}

std::string SaveOutput(const std::string& path, const OutputSettings& settings) {
  namespace fs = std::filesystem;
  archx::dmxlink::OutputSettings message;
  ToProto(settings, message);
  const std::string failed = "Die Ausgabe gilt, ließ sich aber nicht merken: " + path;
  std::string text;
  if (!google::protobuf::TextFormat::PrintToString(message, &text)) {
    return failed;
  }
  std::error_code error;
  if (const fs::path folder = fs::path(path).parent_path(); !folder.empty()) {
    fs::create_directories(folder, error);
  }
  const std::string next = path + ".new";
  {
    std::ofstream file(next, std::ios::trunc);
    file << text;
    file.close();
    if (!file) {
      fs::remove(next, error);
      return failed;
    }
  }
  fs::rename(next, path, error);
  return error ? failed : "";
}

}  // namespace archx::dmx::link
