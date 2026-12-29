// Prints all fixture types of an OFL folder as raw Showfile bytes on standard output, for the master.
// Standard output carries nothing else; remarks go to standard error.

#include <iostream>

#include "ofl_library.h"

int main(int argc, char **argv) {
    if (argc != 2) {
        std::cerr << "Usage: ofl_library <folder with OFL fixtures>\n";
        return 2;
    }
    try {
        const archx::Showfile library = archx::ImportOflFolder(argv[1], std::cerr);
        if (library.SerializeToOstream(&std::cout) && std::cout.flush()) return 0;
        std::cerr << "The fixtures cannot be passed on\n";
    } catch (const std::exception &e) {
        std::cerr << e.what() << "\n";
    }
    return 1;
}
