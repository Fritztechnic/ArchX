#include "ofl_library.h"

#include <algorithm>
#include <cctype>
#include <fstream>
#include <map>
#include <string>
#include <vector>

#include <nlohmann/json.hpp>

#include "ofl_importer.h"

namespace fs = std::filesystem;

namespace archx {
    namespace {
        using Json = nlohmann::json;

        std::string Utf8(const fs::path &path) {
            const auto text = path.u8string();
            return {text.begin(), text.end()};
        }

        // "clay-paky" -> "Clay Paky", for folders without a manufacturers.json.
        std::string ReadableName(std::string key) {
            bool start = true;
            for (char &c: key) {
                if (c == '-') c = ' ';
                else if (start) c = static_cast<char>(std::toupper(static_cast<unsigned char>(c)));
                start = c == ' ';
            }
            return key;
        }

        void ReadManufacturers(const Json &file, std::map<std::string, std::string> &names) {
            for (const auto &[key, info]: file.items()) {
                if (info.is_object() && info.contains("name") && info["name"].is_string()) names[key] = info["name"];
            }
        }
    } // namespace

    Showfile ImportOflFolder(const fs::path &folder, std::ostream &remarks) {
        std::vector<fs::path> files;
        const auto options = fs::directory_options::skip_permission_denied;
        for (const auto &entry: fs::recursive_directory_iterator(folder, options)) {
            std::error_code ignored;
            if (entry.path().extension() == ".json" && entry.is_regular_file(ignored)) files.push_back(entry.path());
        }
        std::sort(files.begin(), files.end());

        std::map<std::string, std::string> manufacturers;
        std::vector<std::pair<fs::path, Json>> fixtures;
        for (const auto &path: files) {
            std::ifstream in(path, std::ios::binary);
            Json json = Json::parse(in, nullptr, false);
            if (json.is_discarded()) {
                remarks << Utf8(path) << ": this is not valid JSON\n";
            } else if (path.filename() == "manufacturers.json" && json.is_object()) {
                ReadManufacturers(json, manufacturers);
            } else if (json.is_object() && json.contains("modes") && json["modes"].is_array()) {
                fixtures.emplace_back(path, std::move(json));
            } // everything else, such as a redirect to a renamed fixture, is no fixture
        }

        Showfile library;
        for (auto &[path, fixture]: fixtures) {
            // Only downloads contain the keys. In the OFL repository they are the names of folder and file.
            if (!fixture.contains("manufacturerKey")) fixture["manufacturerKey"] = Utf8(path.parent_path().filename());
            if (!fixture.contains("fixtureKey")) fixture["fixtureKey"] = Utf8(path.stem());
            const std::string key = fixture["manufacturerKey"].is_string() ? fixture["manufacturerKey"].get<std::string>() : "";
            const auto known = manufacturers.find(key);
            const std::string manufacturer = known != manufacturers.end() ? known->second : ReadableName(key);

            const std::string text = fixture.dump(-1, ' ', false, Json::error_handler_t::replace);
            for (const auto &mode: fixture["modes"]) {
                const std::string name = mode.is_object() && mode.contains("name") && mode["name"].is_string() ? mode["name"].get<std::string>() : "";
                try {
                    FixtureType type = ImportOflMode(text, manufacturer, name);
                    *library.add_fixture_types() = std::move(type);
                } catch (const std::exception &e) {
                    remarks << Utf8(path) << ", mode \"" << name << "\": " << e.what() << "\n";
                }
            }
        }
        return library;
    }
} // namespace archx
