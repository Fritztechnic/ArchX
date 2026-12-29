// Tests OFL mode import, channel mapping, and library metadata handling.

// Tests for the OFL importer.
// The example JSON texts below are small, hand-written fixtures modeled after the Open Fixture Library structure.
// They do not contain copied files and may therefore live in the repository.

#include <iostream>
#include <stdexcept>
#include <string>

#include "../ofl_importer.h"

using namespace archx;

// ---------- Small test helpers ----------

static int failures = 0;

#define CHECK(cond)                                                                  \
    do {                                                                             \
        if (!(cond)) {                                                               \
            std::cerr << "ERROR " << __FILE__ << ":" << __LINE__ << ": " #cond "\n"; \
            ++failures;                                                              \
        }                                                                            \
    } while (0)

#define CHECK_EQ(a, b)                                                               \
    do {                                                                             \
        auto va = (a);                                                               \
        auto vb = (b);                                                               \
        if (!(va == vb)) {                                                           \
            std::cerr << "ERROR " << __FILE__ << ":" << __LINE__ << ": " #a " == " #b \
                      << "  (" << va << " != " << vb << ")\n";                       \
            ++failures;                                                              \
        }                                                                            \
    } while (0)

// ---------- Sample data ----------

// A simple fixture: intensity, RGB, macro, strobe.
static const std::string kMiniTriPar = R"json({
  "name": "Platinum Mini TRI-PAR",
  "meta": { "lastModifyDate": "2018-09-22" },
  "availableChannels": {
    "Intensity": { "highlightValue": 255, "precedence": "HTP", "capability": { "type": "Intensity" } },
    "Red":   { "highlightValue": 255, "precedence": "HTP", "capability": { "type": "ColorIntensity", "color": "Red" } },
    "Green": { "highlightValue": 255, "precedence": "HTP", "capability": { "type": "ColorIntensity", "color": "Green" } },
    "Blue":  { "highlightValue": 255, "precedence": "HTP", "capability": { "type": "ColorIntensity", "color": "Blue" } },
    "Macro": {
      "capabilities": [
        { "dmxRange": [0, 4],   "type": "NoFunction" },
        { "dmxRange": [5, 9],   "type": "ColorPreset", "colors": ["#ffffff"] },
        { "dmxRange": [85, 169], "type": "Effect", "effectPreset": "ColorJump" }
      ]
    },
    "Strobe": {
      "highlightValue": 200,
      "capabilities": [
        { "dmxRange": [0, 4],   "type": "ShutterStrobe", "shutterEffect": "Open" },
        { "dmxRange": [5, 255], "type": "ShutterStrobe", "shutterEffect": "Strobe" }
      ]
    }
  },
  "modes": [
    { "name": "6-channel", "shortName": "6ch", "channels": ["Intensity", "Red", "Green", "Blue", "Macro", "Strobe"] }
  ],
  "fixtureKey": "platinum-mini-tri-par",
  "manufacturerKey": "lightmaxx"
})json";

// A small moving head with fine channels (16-bit) that do not have to be adjacent to their main channel.
static const std::string kMover = R"json({
  "name": "Test Mover",
  "meta": { "lastModifyDate": "2020-01-01" },
  "availableChannels": {
    "Pan":    { "fineChannelAliases": ["Pan fine"],  "capability": { "type": "Pan",  "angleStart": "0deg", "angleEnd": "540deg" } },
    "Tilt":   { "fineChannelAliases": ["Tilt fine"], "capability": { "type": "Tilt", "angleStart": "0deg", "angleEnd": "270deg" } },
    "Dimmer": { "capability": { "type": "Intensity" } }
  },
  "modes": [
    { "name": "5-channel", "channels": ["Pan", "Pan fine", "Tilt", "Tilt fine", "Dimmer"] }
  ],
  "fixtureKey": "test-mover",
  "manufacturerKey": "test"
})json";

// A mode with an unused channel (null).
static const std::string kUnused = R"json({
  "name": "Test Unused",
  "meta": { "lastModifyDate": "2021-02-02" },
  "availableChannels": {
    "Intensity": { "capability": { "type": "Intensity" } },
    "Red": { "capability": { "type": "ColorIntensity", "color": "Red" } }
  },
  "modes": [
    { "name": "3-channel", "channels": ["Intensity", null, "Red"] }
  ],
  "fixtureKey": "test-unused",
  "manufacturerKey": "test"
})json";

// ---------- Tests ----------

static void test_mini_tri_par_basics() {
    FixtureType type = ImportOflMode(kMiniTriPar, "lightmaXX", "6-channel");

    CHECK_EQ(type.name(), std::string("Platinum Mini TRI-PAR"));
    CHECK_EQ(type.manufacturer(), std::string("lightmaXX"));
    CHECK_EQ(type.mode_name(), std::string("6-channel"));
    CHECK_EQ(type.library_source(), std::string("ofl"));
    CHECK_EQ(type.library_key(), std::string("lightmaxx/platinum-mini-tri-par/6-channel"));
    CHECK_EQ(type.library_revision(), std::string("2018-09-22"));
    CHECK_EQ(type.channel_count(), 6u);
    CHECK_EQ(type.channels_size(), 6);
    CHECK_EQ(type.sub_fixtures_size(), 0);
}

static void test_mini_tri_par_channels() {
    FixtureType type = ImportOflMode(kMiniTriPar, "lightmaXX", "6-channel");
    if (type.channels_size() != 6) {
        std::cerr << "ERROR: expected 6 channels, got " << type.channels_size() << "\n";
        ++failures;
        return;
    }

    const ChannelDef &intensity = type.channels(0);
    CHECK_EQ(intensity.offset(), 1u);
    CHECK_EQ(intensity.attribute(), ATTRIBUTE_INTENSITY);
    CHECK_EQ(intensity.name(), std::string("Intensity"));
    CHECK_EQ(intensity.highlight_value(), 255u);
    CHECK_EQ(intensity.precedence(), PRECEDENCE_HTP);

    CHECK_EQ(type.channels(1).attribute(), ATTRIBUTE_RED);
    CHECK_EQ(type.channels(1).offset(), 2u);
    CHECK_EQ(type.channels(2).attribute(), ATTRIBUTE_GREEN);
    CHECK_EQ(type.channels(2).offset(), 3u);
    CHECK_EQ(type.channels(3).attribute(), ATTRIBUTE_BLUE);
    CHECK_EQ(type.channels(3).offset(), 4u);

    // The macro contains only presets and effects, so we treat it as EFFECT.
    CHECK_EQ(type.channels(4).attribute(), ATTRIBUTE_EFFECT);
    CHECK_EQ(type.channels(4).offset(), 5u);
    CHECK_EQ(type.channels(4).precedence(), PRECEDENCE_UNSPECIFIED);

    CHECK_EQ(type.channels(5).attribute(), ATTRIBUTE_STROBE);
    CHECK_EQ(type.channels(5).offset(), 6u);
    CHECK_EQ(type.channels(5).highlight_value(), 200u);
}

static void test_unknown_mode_throws() {
    bool thrown = false;
    try {
        ImportOflMode(kMiniTriPar, "lightmaXX", "does-not-exist");
    } catch (const std::runtime_error &) {
        thrown = true;
    }
    CHECK(thrown);
}

// Fine channels are not separate entries; their position becomes the fine_offset of the main channel.
static void test_pan_tilt_with_fine_channels() {
    FixtureType type = ImportOflMode(kMover, "Test", "5-channel");

    CHECK_EQ(type.channel_count(), 5u);
    CHECK_EQ(type.channels_size(), 3); // Pan, Tilt, Dimmer
    if (type.channels_size() != 3) return;

    CHECK_EQ(type.channels(0).attribute(), ATTRIBUTE_PAN);
    CHECK_EQ(type.channels(0).offset(), 1u);
    CHECK_EQ(type.channels(0).fine_offset(), 2u);

    CHECK_EQ(type.channels(1).attribute(), ATTRIBUTE_TILT);
    CHECK_EQ(type.channels(1).offset(), 3u);
    CHECK_EQ(type.channels(1).fine_offset(), 4u);

    CHECK_EQ(type.channels(2).attribute(), ATTRIBUTE_INTENSITY);
    CHECK_EQ(type.channels(2).offset(), 5u);
    CHECK_EQ(type.channels(2).fine_offset(), 0u);
}

// An unused channel counts toward channel_count and positions, but it does not get an entry.
static void test_unused_channel_counts_but_is_not_listed() {
    FixtureType type = ImportOflMode(kUnused, "Test", "3-channel");

    CHECK_EQ(type.channel_count(), 3u);
    CHECK_EQ(type.channels_size(), 2);
    if (type.channels_size() != 2) return;

    CHECK_EQ(type.channels(0).offset(), 1u);
    CHECK_EQ(type.channels(1).offset(), 3u);
    CHECK_EQ(type.channels(1).attribute(), ATTRIBUTE_RED);
}

static bool ImportThrows(const std::string &json, const std::string &mode) {
    try {
        ImportOflMode(json, "Test", mode);
    } catch (const std::runtime_error &) {
        return true;
    }
    return false;
}

static std::string Replaced(std::string text, const std::string &from, const std::string &to) {
    const size_t at = text.find(from);
    if (at == std::string::npos) throw std::logic_error("Test data does not contain " + from);
    return text.replace(at, from.size(), to);
}

static void test_invalid_files_throw_runtime_errors() {
    CHECK(ImportThrows("{ not json", "3-channel"));
    CHECK(ImportThrows("{}", "3-channel"));
    CHECK(ImportThrows(Replaced(kUnused, "\"Intensity\", null", "\"Missing\", null"), "3-channel"));
    CHECK(ImportThrows(Replaced(kUnused, "\"type\": \"Intensity\"", "\"type\": 5"), "3-channel"));
}

static const std::string kSpot = R"json({
  "name": "Test Spot",
  "meta": { "lastModifyDate": "2022-03-03" },
  "wheels": {
    "Color Wheel": { "slots": [ { "type": "Open" }, { "type": "Color", "name": "Red" } ] },
    "Gobo Wheel":  { "slots": [ { "type": "Open" }, { "type": "Gobo" } ] },
    "Prism Wheel": { "slots": [ { "type": "Open" }, { "type": "Prism" } ] }
  },
  "availableChannels": {
    "Color Wheel": { "capabilities": [
      { "dmxRange": [0, 127], "type": "WheelSlot", "slotNumber": 1 },
      { "dmxRange": [128, 255], "type": "WheelRotation", "speed": "fast CW" } ] },
    "Gobos": { "capabilities": [
      { "dmxRange": [0, 200], "type": "WheelSlot", "wheel": "Gobo Wheel", "slotNumber": 2 },
      { "dmxRange": [201, 255], "type": "WheelShake", "wheel": "Gobo Wheel" } ] },
    "Gobo Rotation": { "capability": { "type": "WheelSlotRotation", "wheel": "Gobo Wheel" } },
    "Prism": { "capability": { "type": "WheelSlot", "wheel": ["Prism Wheel"] } },
    "Prism Rotation": { "capability": { "type": "WheelSlotRotation", "wheel": "Prism Wheel" } },
    "Mystery": { "capability": { "type": "WheelSlot", "wheel": "Unknown" } },
    "Dimmer/Strobe": { "capabilities": [
      { "dmxRange": [0, 7], "type": "ShutterStrobe", "shutterEffect": "Closed" },
      { "dmxRange": [8, 134], "type": "Intensity" },
      { "dmxRange": [135, 239], "type": "ShutterStrobe", "shutterEffect": "Strobe" },
      { "dmxRange": [240, 255], "type": "Generic" } ] }
  },
  "modes": [
    { "name": "all", "channels": ["Color Wheel", "Gobos", "Gobo Rotation", "Prism", "Prism Rotation", "Mystery", "Dimmer/Strobe"] }
  ],
  "fixtureKey": "test-spot",
  "manufacturerKey": "test"
})json";

static void test_wheels_are_recognized_by_their_slots() {
    const FixtureType type = ImportOflMode(kSpot, "Test", "all");
    CHECK_EQ(type.channels(0).attribute(), ATTRIBUTE_COLOR_WHEEL);
    CHECK_EQ(type.channels(1).attribute(), ATTRIBUTE_GOBO);
    CHECK_EQ(type.channels(2).attribute(), ATTRIBUTE_GOBO_ROTATION);
    CHECK_EQ(type.channels(3).attribute(), ATTRIBUTE_PRISM);
    CHECK_EQ(type.channels(4).attribute(), ATTRIBUTE_PRISM_ROTATION);
    CHECK_EQ(type.channels(5).attribute(), ATTRIBUTE_OTHER);
}

static void test_the_widest_function_names_a_combined_channel() {
    CHECK_EQ(ImportOflMode(kSpot, "Test", "all").channels(6).attribute(), ATTRIBUTE_INTENSITY);
}

static void test_fine_channels_may_come_first_and_a_third_byte_is_only_counted() {
    std::string json = Replaced(kMover, "[\"Pan fine\"]", "[\"Pan fine\", \"Pan ultra\"]");
    json = Replaced(json, "\"Pan\", \"Pan fine\", \"Tilt\"", "\"Pan ultra\", \"Pan fine\", \"Pan\", \"Tilt\"");
    const FixtureType type = ImportOflMode(json, "Test", "5-channel");
    CHECK_EQ(type.channel_count(), 6u);
    CHECK_EQ(type.channels_size(), 3);
    CHECK_EQ(type.channels(0).offset(), 3u);
    CHECK_EQ(type.channels(0).fine_offset(), 2u);
}

static void test_default_and_highlight_values_use_the_resolution_of_the_mode() {
    const auto pan = [](const std::string &values, bool with_fine) {
        std::string json = Replaced(kMover, "\"fineChannelAliases\": [\"Pan fine\"],", "\"fineChannelAliases\": [\"Pan fine\"], " + values + ",");
        if (!with_fine) json = Replaced(json, "\"Pan\", \"Pan fine\"", "\"Pan\", null");
        return ImportOflMode(json, "Test", "5-channel").channels(0);
    };
    // Without a stated resolution, values use all bytes the channel can have.
    CHECK_EQ(pan("\"defaultValue\": 32768", true).default_value(), 32768u);
    CHECK_EQ(pan("\"defaultValue\": 32768", false).default_value(), 128u);
    CHECK_EQ(pan("\"defaultValue\": 255, \"dmxValueResolution\": \"8bit\"", true).default_value(), 65535u);
    CHECK_EQ(pan("\"defaultValue\": \"50%\"", true).default_value(), 32768u);
    CHECK_EQ(pan("\"highlightValue\": \"100%\"", false).highlight_value(), 255u);

    for (const std::string bad: {"65536", "-1", "\"101%\"", "\"half\"", "\"50\"", "\"nan%\""}) {
        CHECK(ImportThrows(Replaced(kMover, "\"fineChannelAliases\": [\"Pan fine\"],",
                                    "\"fineChannelAliases\": [\"Pan fine\"], \"defaultValue\": " + bad + ","), "5-channel"));
    }
}

static void test_switching_channels_use_their_default_function() {
    const std::string json = R"json({
      "name": "Test Switch",
      "meta": { "lastModifyDate": "2022-03-03" },
      "availableChannels": {
        "Program": { "defaultValue": 100, "capabilities": [
          { "dmxRange": [0, 99], "type": "NoFunction", "switchChannels": { "Extra": "Sound", "Spare": "Sound" } },
          { "dmxRange": [100, 255], "type": "Effect", "switchChannels": { "Extra": "Speed", "Spare": null } } ] },
        "Sound": { "capability": { "type": "SoundSensitivity" } },
        "Speed": { "capability": { "type": "EffectSpeed" } }
      },
      "modes": [ { "name": "3ch", "channels": ["Program", "Extra", "Spare"] } ],
      "fixtureKey": "test-switch",
      "manufacturerKey": "test"
    })json";
    const FixtureType type = ImportOflMode(json, "Test", "3ch");
    CHECK_EQ(type.channel_count(), 3u);
    CHECK_EQ(type.channels_size(), 2);
    CHECK_EQ(type.channels(1).name(), std::string("Extra"));
    CHECK_EQ(type.channels(1).attribute(), ATTRIBUTE_SPEED);
    CHECK(ImportThrows(Replaced(json, "\"Extra\": \"Speed\"", "\"Extra\": \"Missing\""), "3ch"));
}

// Two by two pixels with one gap, a group, and a shared dimmer.
static const std::string kMatrix = R"json({
  "name": "Test Matrix",
  "meta": { "lastModifyDate": "2022-04-04" },
  "matrix": {
    "pixelKeys": [ [ ["Led 10", "Led 2"], [null, "Led 1"] ] ],
    "pixelGroups": { "Top": ["Led 10", "Led 2"], "All": "all" }
  },
  "availableChannels": { "Dimmer": { "capability": { "type": "Intensity" } } },
  "templateChannels": {
    "Red $pixelKey":  { "fineChannelAliases": ["Red $pixelKey fine"], "capability": { "type": "ColorIntensity", "color": "Red" } },
    "Blue $pixelKey": { "capability": { "type": "ColorIntensity", "color": "Blue" } }
  },
  "modes": [
    { "name": "pixel", "channels": ["Dimmer", { "insert": "matrixChannels", "repeatFor": "eachPixelXYZ",
      "channelOrder": "perPixel", "templateChannels": ["Red $pixelKey", "Red $pixelKey fine", null, "Blue $pixelKey"] }] },
    { "name": "abc", "channels": [{ "insert": "matrixChannels", "repeatFor": "eachPixelABC",
      "channelOrder": "perChannel", "templateChannels": ["Red $pixelKey", "Blue $pixelKey"] }] },
    { "name": "yxz", "channels": [{ "insert": "matrixChannels", "repeatFor": "eachPixelYXZ",
      "channelOrder": "perPixel", "templateChannels": ["Red $pixelKey"] }] },
    { "name": "groups", "channels": [{ "insert": "matrixChannels", "repeatFor": "eachPixelGroup",
      "channelOrder": "perPixel", "templateChannels": ["Red $pixelKey"] }] },
    { "name": "list", "channels": ["Blue Led 1", { "insert": "matrixChannels", "repeatFor": ["All", "Led 2"],
      "channelOrder": "perPixel", "templateChannels": ["Red $pixelKey"] }] }
  ],
  "fixtureKey": "test-matrix",
  "manufacturerKey": "test"
})json";

static const SubFixtureDef *CellNamed(const FixtureType &type, const std::string &name) {
    for (const auto &cell: type.sub_fixtures()) if (cell.name() == name) return &cell;
    throw std::logic_error("No cell " + name);
}

static unsigned OffsetOf(const FixtureType &type, const std::string &cell) {
    return CellNamed(type, cell)->channels(0).offset();
}

static void test_matrix_channels_become_cells() {
    const FixtureType type = ImportOflMode(kMatrix, "Test", "pixel");
    CHECK_EQ(type.channel_count(), 13u);
    CHECK_EQ(type.channels_size(), 1);
    CHECK_EQ(type.sub_fixtures_size(), 3); // Groups without channels are left out.
    const SubFixtureDef &second = type.sub_fixtures(1);
    CHECK_EQ(second.index(), 2u);
    CHECK_EQ(second.name(), std::string("Led 2"));
    CHECK_EQ(second.pos_x(), 1.0f);
    CHECK_EQ(second.pos_y(), 0.0f);
    CHECK_EQ(second.channels_size(), 2);
    CHECK_EQ(second.channels(0).attribute(), ATTRIBUTE_RED);
    CHECK_EQ(second.channels(0).offset(), 6u);
    CHECK_EQ(second.channels(0).fine_offset(), 7u);
    CHECK_EQ(second.channels(1).attribute(), ATTRIBUTE_BLUE);
    CHECK_EQ(second.channels(1).offset(), 9u);
    CHECK_EQ(type.sub_fixtures(2).pos_y(), 1.0f);
}

static void test_matrix_orders_and_groups() {
    const FixtureType abc = ImportOflMode(kMatrix, "Test", "abc");
    CHECK_EQ(OffsetOf(abc, "Led 1"), 1u);
    CHECK_EQ(OffsetOf(abc, "Led 2"), 2u);
    CHECK_EQ(OffsetOf(abc, "Led 10"), 3u);
    CHECK_EQ(CellNamed(abc, "Led 1")->channels(1).offset(), 4u); // Blue follows after all reds.

    const FixtureType yxz = ImportOflMode(kMatrix, "Test", "yxz"); // column by column
    CHECK_EQ(OffsetOf(yxz, "Led 10"), 1u);
    CHECK_EQ(OffsetOf(yxz, "Led 2"), 2u);
    CHECK_EQ(OffsetOf(yxz, "Led 1"), 3u);

    const FixtureType groups = ImportOflMode(kMatrix, "Test", "groups"); // in the order of the file
    CHECK_EQ(OffsetOf(groups, "Top"), 1u);
    CHECK_EQ(OffsetOf(groups, "All"), 2u);

    const FixtureType list = ImportOflMode(kMatrix, "Test", "list");
    CHECK_EQ(OffsetOf(list, "Led 1"), 1u);
    CHECK_EQ(OffsetOf(list, "All"), 2u);
    CHECK_EQ(OffsetOf(list, "Led 2"), 3u);
}

static void test_default_pixel_keys_and_single_template_channels() {
    const auto first_cell = [](const std::string &count, const std::string &channel) {
        std::string json = Replaced(kMatrix, R"("pixelKeys": [ [ ["Led 10", "Led 2"], [null, "Led 1"] ] ])", "\"pixelCount\": " + count);
        json = Replaced(json, "\"Blue Led 1\", { \"insert\": \"matrixChannels\", \"repeatFor\": [\"All\", \"Led 2\"]",
                        "\"" + channel + "\", { \"insert\": \"matrixChannels\", \"repeatFor\": [\"All\"]");
        return ImportOflMode(json, "Test", "list").sub_fixtures(0).name();
    };
    CHECK_EQ(first_cell("[8, 1, 1]", "Red 3"), std::string("3"));
    CHECK_EQ(first_cell("[1, 1, 1]", "Red 1"), std::string("1"));
    CHECK_EQ(first_cell("[4, 2, 1]", "Red (3, 2)"), std::string("(3, 2)"));
    CHECK_EQ(first_cell("[4, 2, 2]", "Red (3, 2, 1)"), std::string("(3, 2, 1)"));
}

static void test_broken_matrices_are_rejected() {
    CHECK(ImportThrows(Replaced(kMatrix, "eachPixelXYZ", "eachPixelXXZ"), "pixel"));
    CHECK(ImportThrows(Replaced(kMatrix, "\"perPixel\"", "\"random\""), "pixel"));
    CHECK(ImportThrows(Replaced(kMatrix, "[\"All\", \"Led 2\"]", "[\"Led 99\"]"), "list"));
    CHECK(ImportThrows(Replaced(kMatrix, R"("pixelKeys": [ [ ["Led 10", "Led 2"], [null, "Led 1"] ] ])",
                                "\"pixelCount\": [500, 500, 500]"), "pixel"));
}

int main() {
    try {
        test_mini_tri_par_basics();
        test_mini_tri_par_channels();
        test_unknown_mode_throws();
        test_pan_tilt_with_fine_channels();
        test_unused_channel_counts_but_is_not_listed();
        test_invalid_files_throw_runtime_errors();
        test_wheels_are_recognized_by_their_slots();
        test_the_widest_function_names_a_combined_channel();
        test_fine_channels_may_come_first_and_a_third_byte_is_only_counted();
        test_default_and_highlight_values_use_the_resolution_of_the_mode();
        test_switching_channels_use_their_default_function();
        test_matrix_channels_become_cells();
        test_matrix_orders_and_groups();
        test_default_pixel_keys_and_single_template_channels();
        test_broken_matrices_are_rejected();
    } catch (const std::exception &e) {
        // A test threw an unexpected exception (for example, because the importer is not implemented yet).
        std::cerr << "Unexpected exception: " << e.what() << "\n";
        return 1;
    }

    if (failures == 0) {
        std::cout << "All tests passed\n";
        return 0;
    }
    std::cerr << failures << " check(s) failed\n";
    return 1;
}
