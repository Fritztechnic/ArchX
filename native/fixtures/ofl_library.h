// Reads a whole folder of Open Fixture Library files.

#pragma once

#include <filesystem>
#include <ostream>

#include "showfile.pb.h"

namespace archx {
    // Import every mode of every OFL fixture below a folder, sorted by path. Both the layout of the OFL repository and
    // that of its downloads work: <manufacturer>/<fixture>.json, optionally with a manufacturers.json for the names.
    //
    // The types are returned in Showfile.fixture_types, without IDs. Files and modes that cannot be imported are
    // skipped and named in remarks; one odd fixture must not cost the user all the others.
    Showfile ImportOflFolder(const std::filesystem::path &folder, std::ostream &remarks);
} // namespace archx
