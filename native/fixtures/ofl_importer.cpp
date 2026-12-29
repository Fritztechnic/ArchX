// Implements conversion from Open Fixture Library JSON into the showfile FixtureType format.

#include "ofl_importer.h"

#include <cmath>
#include <cstdint>
#include <map>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#include <nlohmann/json.hpp>

namespace archx {
    namespace {
        const std::map<std::string, Attribute> &SimpleTypes() {
            static const std::map<std::string, Attribute> types = {
                {"Intensity", ATTRIBUTE_INTENSITY},
                {"ColorTemperature", ATTRIBUTE_COLOR_TEMPERATURE},
                {"Pan", ATTRIBUTE_PAN},
                {"PanContinuous", ATTRIBUTE_PAN},
                {"Tilt", ATTRIBUTE_TILT},
                {"TiltContinuous", ATTRIBUTE_TILT},
                {"PanTiltSpeed", ATTRIBUTE_PAN_TILT_SPEED},
                {"ShutterStrobe", ATTRIBUTE_STROBE},
                {"StrobeSpeed", ATTRIBUTE_STROBE},
                {"StrobeDuration", ATTRIBUTE_STROBE},
                {"Zoom", ATTRIBUTE_ZOOM},
                {"Focus", ATTRIBUTE_FOCUS},
                {"Iris", ATTRIBUTE_IRIS},
                {"IrisEffect", ATTRIBUTE_IRIS},
                {"Frost", ATTRIBUTE_FROST},
                {"FrostEffect", ATTRIBUTE_FROST},
                {"Prism", ATTRIBUTE_PRISM},
                {"PrismRotation", ATTRIBUTE_PRISM_ROTATION},
                {"BladeInsertion", ATTRIBUTE_FRAMING_BLADE},
                {"BladeRotation", ATTRIBUTE_FRAMING_ROTATION},
                {"BladeSystemRotation", ATTRIBUTE_FRAMING_ROTATION},
                {"Effect", ATTRIBUTE_EFFECT},
                {"EffectParameter", ATTRIBUTE_EFFECT},
                {"ColorPreset", ATTRIBUTE_EFFECT},
                {"EffectSpeed", ATTRIBUTE_SPEED},
                {"EffectDuration", ATTRIBUTE_SPEED},
                {"Speed", ATTRIBUTE_SPEED},
                {"SoundSensitivity", ATTRIBUTE_SOUND_SENSITIVITY},
                {"Maintenance", ATTRIBUTE_CONTROL},
            };
            return types;
        }

        const std::map<std::string, Attribute> &Colors() {
            static const std::map<std::string, Attribute> colors = {
                {"Red", ATTRIBUTE_RED}, {"Green", ATTRIBUTE_GREEN}, {"Blue", ATTRIBUTE_BLUE},
                {"White", ATTRIBUTE_WHITE}, {"Warm White", ATTRIBUTE_WHITE}, {"Cold White", ATTRIBUTE_WHITE},
                {"Amber", ATTRIBUTE_AMBER}, {"UV", ATTRIBUTE_UV},
                {"Cyan", ATTRIBUTE_CYAN}, {"Magenta", ATTRIBUTE_MAGENTA}, {"Yellow", ATTRIBUTE_YELLOW},
            };
            return colors;
        }

        // What a wheel does, decided by its first slot that is not just open or closed.
        Attribute WheelAttribute(const nlohmann::json &fixture, const std::string &wheel_name) {
            static const std::map<std::string, Attribute> slots = {
                {"Color", ATTRIBUTE_COLOR_WHEEL}, {"Gobo", ATTRIBUTE_GOBO}, {"AnimationGoboStart", ATTRIBUTE_GOBO},
                {"Prism", ATTRIBUTE_PRISM}, {"Iris", ATTRIBUTE_IRIS}, {"Frost", ATTRIBUTE_FROST},
            };
            const auto wheels = fixture.find("wheels");
            if (wheels == fixture.end() || !wheels->contains(wheel_name)) return ATTRIBUTE_OTHER;
            for (const auto &slot: wheels->at(wheel_name).at("slots")) {
                const auto found = slots.find(slot.at("type").get<std::string>());
                if (found != slots.end()) return found->second;
            }
            return ATTRIBUTE_OTHER;
        }

        // A wheel capability names its wheel; without a name, the wheel is called like the channel.
        std::string WheelName(const nlohmann::json &capability, const std::string &channel_name) {
            const auto wheel = capability.find("wheel");
            if (wheel == capability.end()) return channel_name;
            return (wheel->is_array() ? wheel->at(0) : *wheel).get<std::string>();
        }

        Attribute AttributeFor(const nlohmann::json &fixture, const std::string &channel_name,
                               const nlohmann::json &capability) {
            const std::string type = capability.at("type").get<std::string>();

            if (type == "ColorIntensity") {
                const auto color = Colors().find(capability.value("color", ""));
                return color != Colors().end() ? color->second : ATTRIBUTE_OTHER;
            }
            if (type == "WheelSlot" || type == "WheelShake") {
                return WheelAttribute(fixture, WheelName(capability, channel_name));
            }
            if (type == "WheelRotation" || type == "WheelSlotRotation") {
                switch (WheelAttribute(fixture, WheelName(capability, channel_name))) {
                    case ATTRIBUTE_COLOR_WHEEL: return ATTRIBUTE_COLOR_WHEEL; // the rainbow part of a color wheel
                    case ATTRIBUTE_PRISM: return ATTRIBUTE_PRISM_ROTATION;
                    default: return ATTRIBUTE_GOBO_ROTATION;
                }
            }

            const auto found = SimpleTypes().find(type);
            return found != SimpleTypes().end() ? found->second : ATTRIBUTE_OTHER;
        }

        // Many channels combine functions, for example shutter closed, dimmer, and strobe.
        // The function that covers most of the DMX range decides; the first one wins a tie.
        Attribute ChannelAttribute(const nlohmann::json &fixture, const std::string &channel_name,
                                   const nlohmann::json &info) {
            if (info.contains("capability")) return AttributeFor(fixture, channel_name, info.at("capability"));
            if (!info.contains("capabilities")) return ATTRIBUTE_OTHER;

            std::map<Attribute, int64_t> widths;
            Attribute best = ATTRIBUTE_OTHER;
            int64_t best_width = 0;
            std::vector<Attribute> order;
            for (const auto &capability: info.at("capabilities")) {
                if (capability.at("type").get<std::string>() == "NoFunction") continue;
                const Attribute attribute = AttributeFor(fixture, channel_name, capability);
                if (attribute == ATTRIBUTE_OTHER) continue; // only if there is nothing better
                const auto &range = capability.at("dmxRange");
                if (!widths.contains(attribute)) order.push_back(attribute);
                widths[attribute] += range.at(1).get<int64_t>() - range.at(0).get<int64_t>() + 1;
            }
            for (const Attribute attribute: order) {
                if (widths[attribute] > best_width) {
                    best = attribute;
                    best_width = widths[attribute];
                }
            }
            return best;
        }

        constexpr int kMaxBytes = 6; // far more than any fixture has, and safe to shift

        // Number of bytes in which the file states the DMX values of a channel.
        int ValueBytes(const nlohmann::json &info) {
            int bytes = 1 + static_cast<int>(info.value("fineChannelAliases", nlohmann::json::array()).size());
            const std::string resolution = info.value("dmxValueResolution", "");
            if (!resolution.empty()) bytes = std::stoi(resolution) / 8; // "8bit", "16bit", ...
            if (bytes < 1 || bytes > kMaxBytes) throw std::runtime_error("Unsupported DMX value resolution");
            return bytes;
        }

        int64_t MaxValue(int bytes) {
            return (int64_t{1} << (8 * bytes)) - 1;
        }

        // Reads a DMX value ("50%" or a number) in the resolution of the file.
        int64_t DmxValue(const nlohmann::json &value, int bytes) {
            const int64_t max = MaxValue(bytes);
            int64_t result = 0;
            if (value.is_string()) {
                const std::string text = value.get<std::string>();
                size_t used = 0;
                const double percent = std::stod(text, &used);
                if (text.substr(used) != "%") throw std::runtime_error("Invalid DMX value: " + text);
                if (!(percent >= 0 && percent <= 100)) throw std::runtime_error("DMX value out of range: " + text);
                result = std::llround(percent / 100 * static_cast<double>(max));
            } else {
                result = value.get<int64_t>();
            }
            if (result < 0 || result > max) throw std::runtime_error("DMX value out of range: " + value.dump());
            return result;
        }

        // Where a channel name of a mode leads: to a channel description, and there to the coarse value (0),
        // the first fine channel (1), and so on.
        struct Source {
            const nlohmann::json *info = nullptr; // null: known, but without a function
            std::string channel; // name of the coarse channel
            size_t fine = 0;
        };

        using Sources = std::map<std::string, Source>;

        void AddSources(Sources &sources, const std::string &name, const nlohmann::json &info) {
            sources.insert_or_assign(name, Source{&info, name, 0});
            size_t fine = 0;
            for (const auto &alias: info.value("fineChannelAliases", nlohmann::json::array())) {
                sources.insert_or_assign(alias.get<std::string>(), Source{&info, name, ++fine});
            }
        }

        // A switching channel changes its function with the value of another channel. The show format knows only one
        // function per channel, so it gets the one that is active while the other channel is at its default value.
        void AddSwitchingChannels(Sources &sources) {
            Sources aliases;
            for (const auto &[name, trigger]: sources) {
                if (trigger.fine != 0 || !trigger.info->contains("capabilities")) continue;
                const int bytes = ValueBytes(*trigger.info);
                const int64_t value = trigger.info->contains("defaultValue")
                                          ? DmxValue(trigger.info->at("defaultValue"), bytes)
                                          : 0;
                for (const auto &capability: trigger.info->at("capabilities")) {
                    if (!capability.contains("switchChannels")) continue;
                    const auto &range = capability.at("dmxRange");
                    const bool active = value >= range.at(0).get<int64_t>() && value <= range.at(1).get<int64_t>();
                    for (const auto &[alias, target]: capability.at("switchChannels").items()) {
                        if (!active) {
                            aliases.try_emplace(alias); // known, but maybe unused by default
                        } else if (!target.is_null()) {
                            const auto found = sources.find(target.get<std::string>());
                            if (found == sources.end()) throw std::runtime_error("Unknown channel: " + target.dump());
                            aliases.insert_or_assign(alias, found->second);
                        }
                    }
                }
            }
            for (const auto &[alias, source]: aliases) sources.try_emplace(alias, source);
        }

        // One channel of a mode together with its DMX positions.
        struct Placed {
            Source source;
            std::string name;
            unsigned offset = 0;
            unsigned fine_offset = 0;
        };

        // Converts between resolutions. Full stays full: 255 becomes 65535, not 65280.
        unsigned Rescale(int64_t value, int from_bytes, int to_bytes) {
            while (from_bytes > to_bytes) {
                value >>= 8;
                --from_bytes;
            }
            if (from_bytes < to_bytes) value = value * 257; // only 1 -> 2
            return static_cast<unsigned>(value);
        }

        void FillChannel(const nlohmann::json &fixture, const Placed &placed, ChannelDef *channel) {
            const nlohmann::json &info = *placed.source.info;
            channel->set_offset(placed.offset);
            channel->set_fine_offset(placed.fine_offset);
            channel->set_name(placed.name);
            channel->set_attribute(ChannelAttribute(fixture, placed.source.channel, info));

            const int from = ValueBytes(info), to = placed.fine_offset > 0 ? 2 : 1;
            if (info.contains("defaultValue")) {
                channel->set_default_value(Rescale(DmxValue(info.at("defaultValue"), from), from, to));
            }
            if (info.contains("highlightValue")) {
                channel->set_highlight_value(Rescale(DmxValue(info.at("highlightValue"), from), from, to));
            }
            if (info.contains("precedence")) {
                const std::string precedence = info.at("precedence").get<std::string>();
                if (precedence == "HTP") channel->set_precedence(PRECEDENCE_HTP);
                if (precedence == "LTP") channel->set_precedence(PRECEDENCE_LTP);
            }
        }

    FixtureType ConvertMode(const nlohmann::json &fixture,
                            const std::string &manufacturer_name,
                            const std::string &mode_name) {
        const nlohmann::json *mode = nullptr;

        for (const auto &candidate: fixture.at("modes")) {
            if (candidate.at("name").get<std::string>() == mode_name) {
                mode = &candidate;
                break;
            }
        }
        if (mode == nullptr) {
            throw std::runtime_error(std::string("Invalid mode: ") + mode_name);
        }


        Sources sources;
        for (const auto &[name, info]: fixture.at("availableChannels").items()) AddSources(sources, name, info);
        AddSwitchingChannels(sources);

        std::vector<Placed> placed;
        std::vector<std::pair<std::string, unsigned>> fine_positions; // coarse channel name -> DMX position
        unsigned pos = 0;
        for (const auto &entry: mode->at("channels")) {
            pos++;
            if (entry.is_null()) continue;
            if (entry.is_object()) throw std::runtime_error("Matrix-Channels are not supported yet");

            const std::string name = entry.get<std::string>();
            const auto source = sources.find(name);
            if (source == sources.end()) throw std::runtime_error("Unknown channel: " + name);
            if (source->second.info == nullptr) continue; // a switching channel without a default function
            if (source->second.fine == 0) placed.push_back({source->second, name, pos, 0});
            // The show format has 16 bits per channel. A third byte keeps its place but is not controlled.
            if (source->second.fine == 1) fine_positions.emplace_back(source->second.channel, pos);
        }
        // Fine channels need not follow their main channel, so they are joined once all positions are known.
        for (const auto &[channel, position]: fine_positions) {
            for (Placed &p: placed) {
                if (p.source.channel == channel) p.fine_offset = position;
            }
        }

        FixtureType type;
        for (const Placed &p: placed) FillChannel(fixture, p, type.add_channels());

        type.set_name(fixture.at("name").get<std::string>());
        type.set_manufacturer(manufacturer_name);
        type.set_mode_name(mode_name);
        type.set_library_source("ofl");
        type.set_library_key(fixture.at("manufacturerKey").get<std::string>() + "/" +
                             fixture.at("fixtureKey").get<std::string>() + "/" + mode_name);
        type.set_library_revision(fixture.at("meta").at("lastModifyDate").get<std::string>());
        type.set_channel_count(pos); // count all entries, including unused ones
        return type;
    }
    } // namespace

    FixtureType ImportOflMode(const std::string &json_text,
                              const std::string &manufacturer_name,
                              const std::string &mode_name) {
        try {
            return ConvertMode(nlohmann::json::parse(json_text), manufacturer_name, mode_name);
        } catch (const nlohmann::json::exception &e) {
            // Broken JSON as well as missing or mistyped fields.
            throw std::runtime_error(std::string("Invalid fixture file: ") + e.what());
        } catch (const std::logic_error &e) {
            // Numbers inside of texts that std::stoi or std::stod cannot read.
            throw std::runtime_error(std::string("Invalid number in fixture file: ") + e.what());
        }
    }
} // namespace archx
