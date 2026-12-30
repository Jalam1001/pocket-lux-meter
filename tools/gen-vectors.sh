#!/usr/bin/env bash
# Regenerates tests/vectors/java-vectors.json from the Android app's own
# Java classes (needs only a JDK). The web tests compare the WebAssembly core
# and the JavaScript ports against this file.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
T="$(mktemp -d)"
S="$ROOT/app/src/main/java/org/pocketlab"
javac -nowarn --release 17 -d "$T" "$S/measure/ExposureStats.java" "$S/measure/SampleBuffer.java" "$S/record/CsvFormat.java" "$ROOT/tests/vectors/GenVectors.java"
java -cp "$T" org.pocketlab.record.GenVectors > "${1:-$ROOT/tests/vectors/java-vectors.json}"
rm -rf "$T"
