#!/usr/bin/env bash
# Baut und startet die Mess-Tests direkt mit g++ (ohne CMake). Aufruf aus beliebigem Ordner.
#
#   ./run_bench_tests.sh                    alle Tests
#   ./run_bench_tests.sh stats recorder     nur diese (probe | stats | pacer | recorder | report | scenario | loopback)
#
# pacer und loopback messen echte Zeit; auf stark ausgelasteten Rechnern können sie ausnahmsweise wackeln.
set -u
cd "$(dirname "$0")"
VEC="$(cd ../../schema/testdata && pwd)/bench_probe_vectors.txt"
OUT="${TMPDIR:-/tmp}/archx_bench_tests"
mkdir -p "$OUT"
TESTS=("$@")
[ ${#TESTS[@]} -eq 0 ] && TESTS=(probe stats pacer recorder report scenario loopback)
status=0
for t in "${TESTS[@]}"; do
  echo "=== test_bench_$t"
  if ! g++ -std=c++20 -Wall -Wextra -pedantic -g -O1 -pthread -I.. \
        -DARCHX_BENCH_VECTORS_PATH="\"$VEC\"" \
        "tests/test_bench_$t.cpp" src/*.cpp ../dmx/link/frame_codec.cpp -o "$OUT/test_bench_$t"; then
    echo "  BUILD-FEHLER"; status=1; continue
  fi
  timeout 120 "$OUT/test_bench_$t" || status=1
done
exit $status
