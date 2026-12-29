#include "../include/link/submaster_config.h"

#include <arpa/inet.h>

#include <charconv>
#include <cmath>
#include <cstring>
#include <string_view>

namespace archx::dmx::link {

ParseResult ParseSubmasterArgs(int argc, const char* const* argv) {
  // Ungültige Eingaben werden mit einer Meldung abgelehnt, die den Namen der Option enthält.
  // Zahlen: from_chars und danach prüfen, dass alles gelesen wurde, sonst wäre "12abc" ein gültiges 12.
  ParseResult r;
  auto fail = [&](std::string_view option, std::string_view reason) -> ParseResult {
    r.ok = false;
    r.error = std::string(option)+ ": "+std::string(reason);
    return r;
  };

  bool target_given = false;
  for (int i = 1; i < argc; ++i) {
    std::string_view arg = argv[i];
    if (arg == "-h" || arg == "--help") {
      r.ok = true;
      r.help = true;
      return r;
    }

    if (arg == "--link-port" || arg == "--artnet-port" || arg == "--fps" || arg == "--target-ip" ||
        arg == "--protocol" || arg == "--priority" || arg == "--interface-ip" || arg == "--settings") {
      if (i+1 >= argc) {
        return fail(arg, "Invalid Value Missing");
      }
      std::string_view val = argv[++i];
      if (arg == "--protocol" || arg == "--target-ip" || arg == "--priority" || arg == "--interface-ip") {
        r.config.output_given = true;
      }

      if (arg == "--link-port" || arg == "--artnet-port") {
        int port = 0;
        auto [ptr, ec] = std::from_chars(val.data(), val.data() + val.size(), port);
        if (ec != std::errc() || ptr != val.data() + val.size()) {
          return fail(arg, "Invalid Portnumber");
        }

        int min_port = (arg == "--link-port") ? 0 : 1;
        if (port < min_port || port > 65535) {
          return fail(arg, "Port number out of range");
        }

        if (arg == "--link-port") {
          r.config.link_port = static_cast<std::uint16_t>(port);
        }else {
          r.config.artnet_port = static_cast<std::uint16_t>(port);
        }
      }else if (arg == "--fps") {
        double fps = 0.0;
        auto [ptr, ec] = std::from_chars(val.data(), val.data() + val.size(), fps);
        if (ec != std::errc() || ptr != val.data() + val.size() || !std::isfinite(fps)) {
          return fail(arg, "Invalid FPS");
        }
        if (fps < 1.0 || fps > 100.0) {
          return fail(arg, "FPS out of range");
        }
        r.config.frames_per_second = fps;
      }else if (arg == "--protocol") {
        if (val == "artnet") {
          r.config.protocol = archx::DmxProtocol::kArtNet;
        }else if (val == "sacn") {
          r.config.protocol = archx::DmxProtocol::kSacn;
        }else {
          return fail(arg, "Must be artnet or sacn");
        }
      }else if (arg == "--priority") {
        int priority = 0;
        auto [ptr, ec] = std::from_chars(val.data(), val.data() + val.size(), priority);
        if (ec != std::errc() || ptr != val.data() + val.size() || priority < 0 || priority > archx::kMaxSacnPriority) {
          return fail(arg, "Must be within 0..200");
        }
        r.config.sacn_priority = static_cast<std::uint8_t>(priority);
      }else if (arg == "--settings") {
        if (val.empty()) {
          return fail(arg, "Must not be empty");
        }
        r.config.settings_file = std::string(val);
      }else {  // --target-ip, --interface-ip
        std::string ip_str(val);
        in_addr addr{};
        if (inet_pton(AF_INET, ip_str.c_str(), &addr) != 1) {
          return fail(arg, "Invalid IPv4 Address");
        }
        if (arg == "--target-ip") {
          r.config.target_ip = std::move(ip_str);
          target_given = true;
        }else {
          r.config.sacn_interface = std::move(ip_str);
        }
      }
    }else {
      return fail(arg, "Unknown Option");
    }
  }
  if (r.config.protocol == archx::DmxProtocol::kSacn && !target_given) {
    r.config.target_ip.clear();
  }
  r.ok = true;
  return r;
}

}  // namespace archx::dmx::link
