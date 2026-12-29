// Implements conversion from Open Fixture Library JSON into the showfile FixtureType format.

#include "ofl_importer.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <map>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#include <nlohmann/json.hpp>

namespace archx {
    namespace {
        // Keeps the order of the file, which matters for pixel groups.
        using Json = nlohmann::ordered_json;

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
        Attribute WheelAttribute(const Json &fixture, const std::string &wheel_name) {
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
        std::string WheelName(const Json &capability, const std::string &channel_name) {
            const auto wheel = capability.find("wheel");
            if (wheel == capability.end()) return channel_name;
            return (wheel->is_array() ? wheel->at(0) : *wheel).get<std::string>();
        }

        Attribute AttributeFor(const Json &fixture, const std::string &channel_name,
                               const Json &capability) {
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
        Attribute ChannelAttribute(const Json &fixture, const std::string &channel_name,
                                   const Json &info) {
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
        int ValueBytes(const Json &info) {
            int bytes = 1 + static_cast<int>(info.value("fineChannelAliases", Json::array()).size());
            const std::string resolution = info.value("dmxValueResolution", "");
            if (!resolution.empty()) bytes = std::stoi(resolution) / 8; // "8bit", "16bit", ...
            if (bytes < 1 || bytes > kMaxBytes) throw std::runtime_error("Unsupported DMX value resolution");
            return bytes;
        }

        int64_t MaxValue(int bytes) {
            return (int64_t{1} << (8 * bytes)) - 1;
        }

        // Reads a DMX value ("50%" or a number) in the resolution of the file.
        int64_t DmxValue(const Json &value, int bytes) {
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

        // A pixel, or a group of pixels, that can have channels of its own.
        struct Cell {
            std::string key;
            std::array<int, 3> position{}; // x, y, z, starting at zero
        };

        // All cells of a fixture: the pixels like reading a book (x, then y, then z), then the groups.
        struct Matrix {
            std::vector<Cell> cells;
            size_t pixels = 0; // The first cells are pixels, the rest are groups.
        };

        constexpr int64_t kMaxPixels = 512; // More cannot have a channel each.

        Matrix ReadMatrix(const Json &fixture) {
            Matrix matrix;
            if (!fixture.contains("matrix")) return matrix;
            const Json &description = fixture.at("matrix");

            if (description.contains("pixelKeys")) {
                int z = 0;
                for (const auto &layer: description.at("pixelKeys")) {
                    int y = 0;
                    for (const auto &row: layer) {
                        int x = 0;
                        for (const auto &key: row) {
                            if (!key.is_null()) matrix.cells.push_back({key.get<std::string>(), {x, y, z}});
                            ++x;
                        }
                        ++y;
                    }
                    ++z;
                }
            } else {
                const auto count = description.at("pixelCount").get<std::array<int64_t, 3>>();
                int64_t total = 1;
                for (const int64_t n: count) {
                    if (n < 1 || n > kMaxPixels) throw std::runtime_error("Unsupported matrix size");
                    total *= n;
                }
                if (total > kMaxPixels) throw std::runtime_error("Unsupported matrix size");
                // Default keys name only the axes in use: "3", "(3, 1)" or "(3, 1, 2)".
                for (int z = 0; z < count[2]; ++z) {
                    for (int y = 0; y < count[1]; ++y) {
                        for (int x = 0; x < count[0]; ++x) {
                            const std::array<int, 3> position = {x, y, z};
                            std::string key;
                            int axes = 0;
                            for (size_t axis = 0; axis < 3; ++axis) {
                                if (count[axis] == 1) continue;
                                key += (axes++ > 0 ? ", " : "") + std::to_string(position[axis] + 1);
                            }
                            if (axes == 0) key = "1";
                            if (axes > 1) key = "(" + key + ")";
                            matrix.cells.push_back({key, position});
                        }
                    }
                }
            }

            matrix.pixels = matrix.cells.size();
            if (description.contains("pixelGroups")) {
                for (const auto &group: description.at("pixelGroups").items()) matrix.cells.push_back({group.key(), {}});
            }
            return matrix;
        }

        // Like people sort: "Led 2" before "Led 10".
        bool NaturalLess(const std::string &a, const std::string &b) {
            const auto digit = [](char c) { return c >= '0' && c <= '9'; };
            size_t i = 0, j = 0;
            while (i < a.size() && j < b.size()) {
                if (digit(a[i]) && digit(b[j])) {
                    const auto number = [&](const std::string &text, size_t &at) {
                        while (at + 1 < text.size() && text[at] == '0' && digit(text[at + 1])) ++at;
                        const size_t start = at;
                        while (at < text.size() && digit(text[at])) ++at;
                        return text.substr(start, at - start);
                    };
                    const std::string x = number(a, i), y = number(b, j);
                    if (x.size() != y.size()) return x.size() < y.size();
                    if (x != y) return x < y;
                } else {
                    if (a[i] != b[j]) return a[i] < b[j];
                    ++i;
                    ++j;
                }
            }
            return a.size() - i < b.size() - j;
        }

        // The keys a "matrixChannels" entry repeats its channels for.
        std::vector<std::string> RepeatKeys(const Matrix &matrix, const Json &repeat_for) {
            if (repeat_for.is_array()) return repeat_for.get<std::vector<std::string>>();

            const std::string order = repeat_for.get<std::string>();
            const auto groups = matrix.cells.begin() + static_cast<std::ptrdiff_t>(matrix.pixels);
            std::vector<Cell> cells(matrix.cells.begin(), groups);
            if (order == "eachPixelGroup") {
                cells.assign(groups, matrix.cells.end());
            } else if (order == "eachPixelABC") {
                std::ranges::stable_sort(cells, NaturalLess, &Cell::key);
            } else {
                // "eachPixelXYZ" and its permutations; the first letter changes fastest.
                std::string axes = order.starts_with("eachPixel") ? order.substr(9) : "";
                std::string sorted = axes;
                std::ranges::sort(sorted);
                if (sorted != "XYZ") throw std::runtime_error("Unknown pixel order: " + order);
                std::ranges::stable_sort(cells, [&](const Cell &a, const Cell &b) {
                    for (size_t i = 3; i-- > 0;) {
                        const auto axis = static_cast<size_t>(axes[i] - 'X');
                        if (a.position[axis] != b.position[axis]) return a.position[axis] < b.position[axis];
                    }
                    return false;
                });
            }
            std::vector<std::string> keys;
            for (const Cell &cell: cells) keys.push_back(cell.key);
            return keys;
        }

        std::string WithPixelKey(std::string text, const std::string &key) {
            static const std::string placeholder = "$pixelKey";
            for (size_t at = text.find(placeholder); at != std::string::npos; at = text.find(placeholder, at + key.size())) {
                text.replace(at, placeholder.size(), key);
            }
            return text;
        }

        // The channel names of a mode in DMX order, with "matrixChannels" entries written out. Empty = unused.
        std::vector<std::string> ModeChannels(const Matrix &matrix, const Json &mode) {
            std::vector<std::string> names;
            const auto add = [&](const Json &name, const std::string &key) {
                names.push_back(name.is_null() ? "" : WithPixelKey(name.get<std::string>(), key));
            };
            for (const auto &entry: mode.at("channels")) {
                if (!entry.is_object()) {
                    names.push_back(entry.is_null() ? "" : entry.get<std::string>());
                    continue;
                }
                if (entry.at("insert") != "matrixChannels") throw std::runtime_error("Unknown channel entry: " + entry.dump());
                const auto keys = RepeatKeys(matrix, entry.at("repeatFor"));
                const Json &templates = entry.at("templateChannels");
                if (entry.at("channelOrder") == "perPixel") {
                    for (const auto &key: keys) for (const auto &name: templates) add(name, key);
                } else if (entry.at("channelOrder") == "perChannel") {
                    for (const auto &name: templates) for (const auto &key: keys) add(name, key);
                } else {
                    throw std::runtime_error("Unknown channel order: " + entry.at("channelOrder").dump());
                }
            }
            return names;
        }

        // Where a channel name of a mode leads: to a channel description, and there to the coarse value (0),
        // the first fine channel (1), and so on.
        struct Source {
            const Json *info = nullptr; // null: known, but without a function
            std::string channel; // name of the coarse channel
            std::string key; // pixel key of a template channel
            size_t fine = 0;
            size_t cell = 0; // position in Matrix::cells plus one; zero = shared by the whole fixture
        };

        using Sources = std::map<std::string, Source>;

        // For template channels, [key] replaces "$pixelKey" in all names.
        void AddSources(Sources &sources, const std::string &template_name, const Json &info,
                        const std::string &key = "", size_t cell = 0) {
            const std::string name = WithPixelKey(template_name, key);
            sources.insert_or_assign(name, Source{&info, name, key, 0, cell});
            size_t fine = 0;
            for (const auto &alias: info.value("fineChannelAliases", Json::array())) {
                sources.insert_or_assign(WithPixelKey(alias.get<std::string>(), key), Source{&info, name, key, ++fine, cell});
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
                    for (const auto &[alias_name, target]: capability.at("switchChannels").items()) {
                        const std::string alias = WithPixelKey(alias_name, trigger.key);
                        if (!active) {
                            aliases.try_emplace(alias); // known, but maybe unused by default
                        } else if (!target.is_null()) {
                            const auto found = sources.find(WithPixelKey(target.get<std::string>(), trigger.key));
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

        void FillChannel(const Json &fixture, const Placed &placed, ChannelDef *channel) {
            const Json &info = *placed.source.info;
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

    FixtureType ConvertMode(const Json &fixture,
                            const std::string &manufacturer_name,
                            const std::string &mode_name) {
        const Json *mode = nullptr;

        for (const auto &candidate: fixture.at("modes")) {
            if (candidate.at("name").get<std::string>() == mode_name) {
                mode = &candidate;
                break;
            }
        }
        if (mode == nullptr) {
            throw std::runtime_error(std::string("Invalid mode: ") + mode_name);
        }


        const Matrix matrix = ReadMatrix(fixture);
        Sources sources;
        if (fixture.contains("templateChannels")) {
            for (const auto &[name, info]: fixture.at("templateChannels").items()) {
                for (size_t i = 0; i < matrix.cells.size(); ++i) AddSources(sources, name, info, matrix.cells[i].key, i + 1);
            }
        }
        // These come last because an ordinary channel may replace a single channel of a template.
        if (fixture.contains("availableChannels")) {
            for (const auto &[name, info]: fixture.at("availableChannels").items()) AddSources(sources, name, info);
        }
        AddSwitchingChannels(sources);

        std::vector<Placed> placed;
        std::vector<std::pair<std::string, unsigned>> fine_positions; // coarse channel name -> DMX position
        unsigned pos = 0;
        for (const std::string &name: ModeChannels(matrix, *mode)) {
            pos++;
            if (name.empty()) continue;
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
        for (const Placed &p: placed) {
            if (p.source.cell == 0) FillChannel(fixture, p, type.add_channels());
        }
        for (size_t i = 0; i < matrix.cells.size(); ++i) {
            SubFixtureDef cell;
            for (const Placed &p: placed) {
                if (p.source.cell == i + 1) FillChannel(fixture, p, cell.add_channels());
            }
            if (cell.channels().empty()) continue; // This mode does not control the cell on its own.
            cell.set_index(static_cast<unsigned>(type.sub_fixtures_size()) + 1);
            cell.set_name(matrix.cells[i].key);
            cell.set_pos_x(static_cast<float>(matrix.cells[i].position[0]));
            cell.set_pos_y(static_cast<float>(matrix.cells[i].position[1]));
            *type.add_sub_fixtures() = std::move(cell);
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
            return ConvertMode(Json::parse(json_text), manufacturer_name, mode_name);
        } catch (const Json::exception &e) {
            // Broken JSON as well as missing or mistyped fields.
            throw std::runtime_error(std::string("Invalid fixture file: ") + e.what());
        } catch (const std::logic_error &e) {
            // Numbers inside of texts that std::stoi or std::stod cannot read.
            throw std::runtime_error(std::string("Invalid number in fixture file: ") + e.what());
        }
    }
} // namespace archx
