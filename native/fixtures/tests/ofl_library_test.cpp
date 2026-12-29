// Tests importing a whole folder of OFL files. The files are small, hand-written examples.

#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>

#include "../ofl_library.h"

namespace fs = std::filesystem;

static int failures = 0;

#define CHECK(cond)                                                                  \
    do {                                                                             \
        if (!(cond)) {                                                               \
            std::cerr << "ERROR " << __FILE__ << ":" << __LINE__ << ": " #cond "\n"; \
            ++failures;                                                              \
        }                                                                            \
    } while (0)

static void Write(const fs::path &path, const std::string &text) {
    fs::create_directories(path.parent_path());
    std::ofstream(path) << text;
}

static std::string Dimmer(const std::string &name, const std::string &extra = "") {
    return R"({"name": ")" + name + R"(", "meta": {"lastModifyDate": "2026-01-01"}, )" + extra +
           R"("availableChannels": {"Dimmer": {"capability": {"type": "Intensity"}}},
              "modes": [{"name": "1ch", "channels": ["Dimmer"]}, {"name": "broken", "channels": ["Nothing"]}]})";
}

int main() {
    const fs::path dir = fs::temp_directory_path() / ("archx_ofl_" + std::to_string(std::hash<std::string>{}(__TIME__ __FILE__)));
    fs::remove_all(dir);
    Write(dir / "manufacturers.json", R"({"$schema": "x", "acme": {"name": "ACME Lighting"}})");
    Write(dir / "acme/one.json", Dimmer("One"));
    Write(dir / "old-brand/two.json", Dimmer("Two", R"("manufacturerKey": "old-brand", "fixtureKey": "zwei", )"));
    Write(dir / "acme/renamed.json", R"({"redirectTo": "acme/one", "reason": "FixtureRenamed"})");
    Write(dir / "acme/damaged.json", "{");
    Write(dir / "readme.txt", "no fixture");

    std::ostringstream remarks;
    const archx::Showfile library = archx::ImportOflFolder(dir, remarks);
    CHECK(library.fixture_types_size() == 2);
    if (library.fixture_types_size() == 2) {
        CHECK(library.fixture_types(0).manufacturer() == "ACME Lighting");
        CHECK(library.fixture_types(0).library_key() == "acme/one/1ch");
        CHECK(library.fixture_types(0).channel_count() == 1);
        CHECK(library.fixture_types(1).manufacturer() == "Old Brand");
        CHECK(library.fixture_types(1).library_key() == "old-brand/zwei/1ch");
    }
    CHECK(remarks.str().find("damaged.json") != std::string::npos);
    CHECK(remarks.str().find("one.json, mode \"broken\"") != std::string::npos);
    CHECK(remarks.str().find("renamed") == std::string::npos);

    bool thrown = false;
    try {
        archx::ImportOflFolder(dir / "missing", remarks);
    } catch (const std::exception &) {
        thrown = true;
    }
    CHECK(thrown);

    fs::remove_all(dir);
    if (failures == 0) std::cout << "All tests passed\n";
    return failures == 0 ? 0 : 1;
}
