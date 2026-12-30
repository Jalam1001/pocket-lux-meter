#!/usr/bin/env bash
# Runs the web tests: Java vectors check, WebAssembly core against the Android
# app's Java classes, then the browser tests (headless Chromium).
# Set CHROMIUM to a Chromium binary if Playwright's own browser is not installed.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
"$ROOT/tools/build-web.sh"
if command -v javac >/dev/null; then
  "$ROOT/tools/gen-vectors.sh" /tmp/plm-vectors.json
  cmp /tmp/plm-vectors.json "$ROOT/tests/vectors/java-vectors.json" && echo "vectors: the committed vectors match the Android app's Java code"
fi
node "$ROOT/tests/web/core.test.mjs"
node "$ROOT/tests/web/ui.test.mjs"
