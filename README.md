# ArchX

> **🚧 Work in progress.** ArchX is an experimental, modular lighting-software framework. It is not production-ready, and APIs and file formats may change.

<img src="docs/img/ArchX_Logo_ohne_Hintergrund.png" width="200" height="200" alt="ArchX logo">

ArchX is being developed as a cross-platform foundation for lighting-control software. The long-term goal is to connect modern and legacy lighting consoles through extensible hardware, protocol, fixture, import/export, and UI components.

The repository contains a working chain from the GUI to the lamps: the Kotlin Master holds the show and its values, a C++ submaster sends them as Art-Net or sACN, and a Rust program reads and writes `.archx` show files.

## Current status

### Implemented

- Protocol Buffer schemas for fader events and show files in [`schema/`](schema/).
- Kotlin/JVM build using Gradle, Kotlin 2.3, Java 21, and generated Kotlin Protobuf bindings in [`master/`](master/).
- A Master process in [`master/`](master/) that
  - combines the values of several sources per channel (HTP/LTP), with 16-bit channels, virtual dimmers, inverted pan/tilt, pixel cells, grand master, and blackout;
  - records and plays cue lists with tracking, fades, delays, and automatic follow-ups;
  - talks to the GUI ([`schema/gui_link.proto`](schema/gui_link.proto)) and to the DMX submaster ([`schema/dmx_link.proto`](schema/dmx_link.proto)) over loopback TCP;
  - loads, saves, and automatically backs up its show through the interpreter;
  - opens, creates, and copies shows from its show folder while the output keeps running;
  - offers the fixtures of a local Open Fixture Library folder for the patch.
- Rust save-file tooling in [`interpreter/`](interpreter/) with:
  - `pack`, `unpack`, and `info` for working with `.archx` files by hand;
  - `load`, `save`, `create`, `list`, and `autosave` for the Master, including recovery from the newest readable backup.
- Native C++20 components in [`native/`](native/) for:
  - `dmx_submaster`, which receives universes from the Master and repeats them as Art-Net or sACN (E1.31);
  - importing Open Fixture Library modes, including 16-bit, switching, and pixel channels, one by one or as a whole folder (`ofl_library`);
  - Art-Net command-line tools and a benchmark for the link between Master and submaster.
- A modular Compose Desktop GUI in [`gui/`](gui/).
- An architecture decision record for process links and output in [`docs/adr/0008-verbindungen-und-ausgabe.md`](docs/adr/0008-verbindungen-und-ausgabe.md).
- Continuous integration for Kotlin, C++, and Rust through [GitHub Actions](.github/workflows/ci.yml).

### Not implemented yet

The following are architectural goals or remain under implementation:

- Timecode and schedules in the Master. Macros with a time of day only run while the GUI is open.
- Downloading fixture libraries. The files have to be placed in the library folder by hand, see [ADR 0004](docs/adr/0004-fremde-inhalte.md).
- USB console discovery, console drivers, and bidirectional console feedback.
- RDM support, pixel mapping, and DyLOS-compatible value generation.
- Extension loading and the planned importer/exporter, fixture-library, hardware, and UI extension ecosystem.
- Media management and a checksum inside show files.

See [`docs/architecture.md`](docs/architecture.md) and the [architecture decision records](docs/adr/) for the intended design. Those documents describe the target architecture and may include features that are still planned.

## Repository structure

| Path | Contents |
| --- | --- |
| [`master/`](master/) | Kotlin/JVM Master: value engine, cue playback, process links, and tests |
| [`interpreter/`](interpreter/) | Rust program that reads, writes, and backs up `.archx` files |
| [`native/`](native/) | C++20 DMX submaster (Art-Net, sACN), fixture import, tools, and tests |
| [`schema/`](schema/) | Protocol Buffer definitions and test data |
| [`extensions/`](extensions/) | Reserved extension directories; most are placeholders currently |
| [`gui/`](gui/) | Compose Desktop GUI (faders, programmer, command line, modular panels), see [`gui/README.md`](gui/README.md) |
| [`docs/`](docs/) | Architecture documentation, ADRs, and project images |

## Building and testing

### Kotlin

Requirements: JDK 21.

```bash
cd master
./gradlew build
```

The Gradle build generates Kotlin bindings from the `.proto` files in `schema/`.

### Rust interpreter

Requirements: Rust 1.85 or newer. `protoc` is supplied through the vendored build dependency.

```bash
cd interpreter
cargo build
cargo test
```

To use the interpreter after building:

```bash
cargo run -- pack ../schema/testdata/showfile_example.bin show.archx
cargo run -- info show.archx
cargo run -- unpack show.archx show.bin
```

The input to `pack` must contain a serialized `Showfile` Protobuf message. The resulting `.archx` file is the current binary show-file container; it should be considered experimental.

### Native C++

Requirements: CMake 3.20 or newer, a C++20 compiler, Protobuf development tools, `nlohmann-json`, and pthreads.

```bash
cmake -S native -B build -G Ninja
cmake --build build
ctest --test-dir build --output-on-failure
```

The Art-Net monitor and sender are development tools and are currently intended for Linux and WSL environments.

### Running the whole chain

```bash
tools/archx.sh                             # DMX goes where the GUI last sent it, at first to this computer only
tools/archx.sh --target-ip 192.168.1.50    # start with Art-Net to a node
```

The script (Linux, WSL, macOS with Bash 4.3 or newer) builds what has changed and starts the submaster, the Master, and the GUI. Closing the GUI stops the others. Shows are stored in `~/.local/share/archx/shows`; the Master opens the one saved last. Fixture files of the [Open Fixture Library](https://open-fixture-library.org) placed in `~/.local/share/archx/libraries/ofl/<manufacturer>/` appear in the GUI when adding fixtures. ArchX does not download them. `tools/archx.sh --help` lists all options.

Click the logo and open "DMX-Ausgabe" to choose the protocol (Art-Net or sACN) and the receivers while everything is running. The submaster remembers the choice for this computer in `~/.config/archx/dmx-output.txt`; it is not part of the show. A target on the command line takes precedence at the start.

To start the parts by hand, build them first (`./gradlew installDist` in `master/`, `cargo build --release` in `interpreter/`, and the native build above). Then start the submaster and the Master, each in its own terminal:

```bash
./build/dmx_submaster --target-ip 127.0.0.1
./master/build/install/master/bin/master --show show.archx --autosave-dir backups \
    --interpreter ./interpreter/target/release/archx-interpreter
```

The show file must exist; `pack` from above creates one. The GUI can open the other shows of its folder. With `--show-dir` instead of `--show`, the Master opens the show saved last in that folder. Without either, it uses a built-in example show that is not saved. `--fixture-dir` names a folder of OFL fixtures and `--fixture-reader` the `ofl_library` program from the native build. `dmx_submaster --protocol sacn` sends sACN to the multicast group of each universe instead of Art-Net, and `--settings FILE` lets it remember the output chosen in the GUI. Both programs explain their options with `--help`.

### CI

The CI workflow runs the Kotlin, C++, and Rust builds and tests on pushes and pull requests. See [`.github/workflows/ci.yml`](.github/workflows/ci.yml) for the exact commands and dependencies.

## Architecture direction

The intended architecture is a Kotlin Master that owns the in-memory show state and specialized native or language-specific Submasters that handle hardware, protocols, rendering, interfaces, and file formats:

```text
Console / input → hardware driver → native processing → Master → GUI / output
Master → DMX / Art-Net output
Master ↔ save-file interpreter → .archx show file
```

The path from the GUI through the Master to the network and the `.archx` files works. Input from consoles and hardware drivers is still a design goal.

## Documentation

- [Architecture overview](docs/architecture.md)
- [Programming languages ADR](docs/adr/0001-sprachen.md)
- [License ADR](docs/adr/0002-lizenz.md)
- [IPC and schema ADR](docs/adr/0003-ipc-format.md)
- [Third-party content ADR](docs/adr/0004-fremde-inhalte.md)
- [`.archx` file-format ADR](docs/adr/0005-archx-dateiformat.md)
- [Storage locations ADR](docs/adr/0006-speicherorte.md)
- [Autosave ADR](docs/adr/0007-autosave.md)
- [Process links and output ADR](docs/adr/0008-verbindungen-und-ausgabe.md)
- [Contributing guide](CONTRIBUTING.md)

## Contributing

Contributions are welcome, especially improvements to the native protocol components, schema compatibility, fixture importers, and tests. Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) before opening a pull request.

## License

ArchX is licensed under the [GNU General Public License v3.0](LICENSE.md).
