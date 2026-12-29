// Implements conversion from Open Fixture Library JSON into the showfile FixtureType format.

#include "ofl_importer.h"

#include <cstdint>
#include <map>
#include <stdexcept>
#include <string>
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


        const nlohmann::json &available = fixture.at("availableChannels");
        FixtureType type;
        unsigned pos = 0;

        for (const auto &entry: mode->at("channels")) {
            pos++;
            if (entry.is_null()) continue;
            if (entry.is_object()) throw std::runtime_error("Matrix-Channels are not supported yet");

            const std::string channel_name = entry.get<std::string>();

            const nlohmann::json &info = available.at(channel_name); // description of this channel

            ChannelDef *channel = type.add_channels();
            channel->set_offset(pos);
            channel->set_name(channel_name);

            channel->set_attribute(ChannelAttribute(fixture, channel_name, info));

            if (info.contains("highlightValue") && info.at("highlightValue").is_number()) {
                channel->set_highlight_value(info.at("highlightValue").get<unsigned>());
            }
            if (info.contains("precedence")) {
                const std::string precedence = info.at("precedence").get<std::string>();
                if (precedence == "HTP") channel->set_precedence(PRECEDENCE_HTP);
                if (precedence == "LTP") channel->set_precedence(PRECEDENCE_LTP);
            }
        }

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
        }
    }
} // namespace archx
