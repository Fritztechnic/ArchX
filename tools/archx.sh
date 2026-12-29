#!/usr/bin/env bash
# Startet ArchX: baut, was sich geändert hat, und startet DMX-Submaster, Master und GUI. Ist die GUI zu, endet auch der Rest.
#
# Aufruf:
#   tools/archx.sh                                  # DMX wie in der GUI eingestellt, am Anfang nur an diesen Rechner
#   tools/archx.sh --target-ip 192.168.1.50         # diesmal an ein Art-Net-Gerät
#   tools/archx.sh --protocol sacn                  # sACN an die Multicast-Gruppen
#   tools/archx.sh --no-build --no-gui              # nichts bauen, ohne GUI bis Strg+C
# Alles außer --no-build, --no-gui und --help geht an den DMX-Submaster. Ein Ziel hier gilt vor dem aus der GUI
# (Menü hinter dem Logo, DMX-Ausgabe), bis man es dort ändert.
#
# Umgebungsvariablen:
#   ARCHX_DATA   Ordner mit shows/, autosave/ und libraries/ofl/   (Vorgabe: ~/.local/share/archx, siehe ADR 0006)
#   ARCHX_CONFIG Ordner für Einstellungen dieses Rechners          (Vorgabe: ~/.config/archx)
#   BUILD_DIR    Ordner für die C++-Programme                      (Vorgabe: build)
#
# Eigene Geräte: Dateien der Open Fixture Library nach libraries/ofl/<hersteller>/<gerät>.json legen. ArchX lädt nichts herunter.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
DATA="${ARCHX_DATA:-${XDG_DATA_HOME:-$HOME/.local/share}/archx}"
CONFIG="${ARCHX_CONFIG:-${XDG_CONFIG_HOME:-$HOME/.config}/archx}"
BUILD_DIR="${BUILD_DIR:-build}"
GUI_PORT=46100
BUILD=1
GUI=1
OUTPUT=()
for arg in "$@"; do
    case "$arg" in
        --no-build) BUILD=0 ;;
        --no-gui) GUI=0 ;;
        --help | -h) sed -n '2,/^set /{/^set /d;s/^# \{0,1\}//;p}' "${BASH_SOURCE[0]}"; exit 0 ;;
        *) OUTPUT+=("$arg") ;;
    esac
done

SUBMASTER="$BUILD_DIR/dmx_submaster"
FIXTURES="$BUILD_DIR/ofl_library"
INTERPRETER="interpreter/target/release/archx-interpreter"
MASTER="master/build/install/master/bin/master"

if [ "$BUILD" = 1 ]; then
    echo "Baue ArchX (beim ersten Mal dauert das ein paar Minuten) ..."
    [ -f "$BUILD_DIR/CMakeCache.txt" ] || cmake -S native -B "$BUILD_DIR" -DCMAKE_BUILD_TYPE=Release >/dev/null
    cmake --build "$BUILD_DIR" --target dmx_submaster ofl_library --parallel >/dev/null
    (cd interpreter && cargo build --release --quiet)
    (cd master && ./gradlew --quiet installDist)
fi
for program in "$SUBMASTER" "$FIXTURES" "$INTERPRETER" "$MASTER"; do
    [ -x "$program" ] || { echo "Nicht gefunden: $program (ohne --no-build starten)" >&2; exit 2; }
done

port_open() { (exec 3<>"/dev/tcp/127.0.0.1/$GUI_PORT") 2>/dev/null; }
if port_open; then
    echo "Auf Port $GUI_PORT läuft schon ein Master. Bitte zuerst beenden." >&2
    exit 1
fi

SUBMASTER_PID=""
MASTER_PID=""
stop() {
    trap - EXIT INT TERM
    # Der Master zuerst: er sichert noch die Show.
    for pid in $MASTER_PID $SUBMASTER_PID; do
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    done
}
trap stop EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir -p "$DATA/shows" "$DATA/autosave"
OPTIONS=(--gui-port "$GUI_PORT" --show-dir "$DATA/shows" --autosave-dir "$DATA/autosave" --interpreter "$INTERPRETER")
[ ! -d "$DATA/libraries/ofl" ] || OPTIONS+=(--fixture-dir "$DATA/libraries/ofl" --fixture-reader "$FIXTURES")

"$SUBMASTER" --settings "$CONFIG/dmx-output.txt" ${OUTPUT[@]+"${OUTPUT[@]}"} &
SUBMASTER_PID=$!
"$MASTER" "${OPTIONS[@]}" &
MASTER_PID=$!

for _ in $(seq 100); do
    kill -0 "$SUBMASTER_PID" 2>/dev/null || { echo "Der DMX-Submaster ist nicht gestartet, siehe oben." >&2; exit 1; }
    kill -0 "$MASTER_PID" 2>/dev/null || { echo "Der Master ist nicht gestartet, siehe oben." >&2; exit 1; }
    ! port_open || break
    sleep 0.2
done

echo "Shows liegen in $DATA/shows"
if [ "$GUI" = 1 ]; then
    (cd gui && ./gradlew --quiet run --args="$GUI_PORT")
else
    echo "Läuft. Beenden mit Strg+C."
    wait -n "$SUBMASTER_PID" "$MASTER_PID" || true
fi
