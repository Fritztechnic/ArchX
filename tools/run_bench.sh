#!/usr/bin/env bash
# Führt die Leitungsmessung (Schritt 3.1) aus: Empfänger starten, Sender laufen lassen, Ergebnis einsammeln, auswerten.
#
# Aufruf (aus dem Repo-Hauptordner):
#   tools/run_bench.sh                                   # alle Szenarien, C++-Sender, 10 s je Lauf, nodelay an
#   SECONDS_PER_RUN=3 SCENARIOS="dmx_1u_44hz events_1khz" tools/run_bench.sh
#   NODELAY_VARIANTS="on off" tools/run_bench.sh         # jedes Szenario mit und ohne TCP_NODELAY (zeigt den Nagle-Effekt)
#   TX=kotlin tools/run_bench.sh                         # JVM-Sender (nur Szenarien mit EINEM Strom)
#
# Umgebungsvariablen:
#   BUILD_DIR         Ordner mit link_bench_rx und link_bench_tx   (Vorgabe: native/build-wsl)
#   TX                cpp | kotlin                                 (Vorgabe: cpp)
#   SECONDS_PER_RUN   Dauer je Lauf in Sekunden                    (Vorgabe: 10)
#   PORT              TCP-Port der Messung                         (Vorgabe: 46200)
#   SCENARIOS         durch Leerzeichen getrennte Namen            (Vorgabe: alle aus `link_bench_tx --list`)
#   NODELAY_VARIANTS  "on", "off" oder "on off"                    (Vorgabe: on)
#   OUT_DIR           Ergebnisordner                               (Vorgabe: bench-results, steht in .gitignore)
set -u

BUILD_DIR="${BUILD_DIR:-native/build-wsl}"
TX="${TX:-cpp}"
SECONDS_PER_RUN="${SECONDS_PER_RUN:-10}"
PORT="${PORT:-46200}"
NODELAY_VARIANTS="${NODELAY_VARIANTS:-on}"
OUT_DIR="${OUT_DIR:-bench-results}"
HERE="$(cd "$(dirname "$0")" && pwd)"

RX_BIN="$BUILD_DIR/link_bench_rx"
TX_BIN="$BUILD_DIR/link_bench_tx"
[ -x "$RX_BIN" ] || { echo "Nicht gefunden: $RX_BIN (BUILD_DIR setzen oder bauen)" >&2; exit 2; }
[ -x "$TX_BIN" ] || { echo "Nicht gefunden: $TX_BIN (BUILD_DIR setzen oder bauen)" >&2; exit 2; }
[ "$TX" = cpp ] || [ "$TX" = kotlin ] || { echo "TX muss cpp oder kotlin sein" >&2; exit 2; }

SCENARIOS="${SCENARIOS:-$("$TX_BIN" --list)}"
[ -n "$SCENARIOS" ] || { echo "Keine Szenarien gefunden ($TX_BIN --list lieferte nichts)" >&2; exit 2; }

mkdir -p "$OUT_DIR"
RESULT="$OUT_DIR/$(date +%Y%m%d-%H%M%S)-$TX.jsonl"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"; [ -n "${RX_PID:-}" ] && kill "$RX_PID" 2>/dev/null' EXIT

# Einstellungen der Einzelstrom-Szenarien für den Kotlin-Sender: size hz burst batched
kotlin_args() {
  case "$1" in
    dmx_1u_44hz)            echo "--size 520 --hz 44 --burst 1 --batched off" ;;
    dmx_64u_44hz_burst)     echo "--size 520 --hz 44 --burst 64 --batched off" ;;
    dmx_64u_44hz_batched)   echo "--size 520 --hz 44 --burst 64 --batched on" ;;
    events_1khz)            echo "--size 16 --hz 1000 --burst 1 --batched off" ;;
    events_10khz)           echo "--size 16 --hz 10000 --burst 1 --batched off" ;;
    *) return 1 ;;
  esac
}

# Startet den Empfänger und wartet, bis er "wartet auf" meldet. Setzt RX_PID.
start_rx() {
  "$RX_BIN" --port "$PORT" --scenario "$1" --timeout-s $((SECONDS_PER_RUN + 30)) >"$TMP/rx.json" 2>"$TMP/rx.err" &
  RX_PID=$!
  for _ in $(seq 1 100); do
    grep -q "wartet auf" "$TMP/rx.err" 2>/dev/null && return 0
    kill -0 "$RX_PID" 2>/dev/null || { echo "Empfänger beendet sich sofort:"; cat "$TMP/rx.err"; return 1; }
    sleep 0.05
  done
  echo "Empfänger meldet sich nicht"; return 1
}

# Läuft der Sender? Ergebnis (eine JSON-Zeile) nach $TMP/tx.json
run_tx() {  # scenario nodelay seconds
  if [ "$TX" = cpp ]; then
    "$TX_BIN" --scenario "$1" --port "$PORT" --seconds "$3" --nodelay "$2" >"$TMP/tx.json"
  else
    local a
    a="$(kotlin_args "$1")" || { echo "Szenario $1 gibt es für den Kotlin-Sender nicht (mehrere Ströme)"; return 3; }
    (cd master && ./gradlew -q benchTx --args="--port $PORT $a --seconds $3 --nodelay $2") >"$TMP/tx.raw"
    local rc=$?
    # nur die letzte Zeile, die wie JSON aussieht (Gradle kann Meldungen davorsetzen)
    grep '^{' "$TMP/tx.raw" | tail -1 | sed "s/\"scenario\":\"kotlin\"/\"scenario\":\"$1\"/" >"$TMP/tx.json"
    return $rc
  fi
}

merge() {  # Empfängerbericht + Senderergebnis + Beschriftung -> eine Zeile
  python3 - "$TMP/rx.json" "$TMP/tx.json" "$TX" >>"$RESULT" <<'PY'
import json, sys
rx = json.loads(open(sys.argv[1]).read().strip().splitlines()[-1])
tx = json.loads(open(sys.argv[2]).read().strip().splitlines()[-1])
rx["label"] = sys.argv[3]
rx["tx"] = {k: v for k, v in tx.items() if k != "scenario"}
print(json.dumps(rx, separators=(",", ":")))
PY
}

failures=0
for sc in $SCENARIOS; do
  for nd in $NODELAY_VARIANTS; do
    echo "== $sc (nodelay $nd, $SECONDS_PER_RUN s, Sender $TX)"
    if [ "$TX" = kotlin ]; then   # Aufwärmen der JVM: kurzer Lauf, Ergebnis verwerfen
      start_rx "warmup" && run_tx "$sc" "$nd" 2 >/dev/null 2>&1; wait "$RX_PID" 2>/dev/null; RX_PID=""
    fi
    start_rx "$sc" || { failures=$((failures + 1)); continue; }
    if ! run_tx "$sc" "$nd" "$SECONDS_PER_RUN"; then
      echo "Sender fehlgeschlagen"; kill "$RX_PID" 2>/dev/null; wait "$RX_PID" 2>/dev/null; RX_PID=""; failures=$((failures + 1)); continue
    fi
    wait "$RX_PID"; RX_PID=""
    merge || { echo "Zusammenführen fehlgeschlagen"; failures=$((failures + 1)); }
  done
done

echo
echo "Ergebnisse: $RESULT"
[ -s "$RESULT" ] || { echo "keine Messung erfolgreich"; exit 1; }
python3 "$HERE/bench_summary.py" "$RESULT"
summary_rc=$?
[ "$failures" -eq 0 ] || echo "Hinweis: $failures Lauf/Läufe sind fehlgeschlagen."
[ "$failures" -eq 0 ] && exit "$summary_rc" || exit 1
