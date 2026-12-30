#!/usr/bin/env bash
# Builds the web app's WebAssembly core into web/app/lux_core.wasm and runs its unit tests.
# Needs Rust with the wasm32-unknown-unknown target (rustup target add wasm32-unknown-unknown).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT/core"
cargo test --quiet
cargo build --quiet --release --target wasm32-unknown-unknown
cp target/wasm32-unknown-unknown/release/lux_core.wasm "$ROOT/web/app/lux_core.wasm"
ls -l "$ROOT/web/app/lux_core.wasm"
