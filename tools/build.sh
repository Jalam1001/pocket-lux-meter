#!/usr/bin/env bash
# Builds PocketLuxMeter-v<version>.apk without Gradle, using the Android
# build tools from Ubuntu (aapt2, dx, zipalign, apksigner), Android 13
# framework resources, and the Android 14 framework classes for compiling.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VERSION_NAME="${VERSION_NAME:-0.1}"
VERSION_CODE="${VERSION_CODE:-1}"
ANDROID_JAR="${ANDROID_JAR:-$HOME/tools/android-all-14-robolectric-10818077.jar}"
FRAMEWORK_RES="${FRAMEWORK_RES:-/usr/share/android-framework-res/framework-res.apk}"
B="$ROOT/build"
SRC="$ROOT/app/src/main"
rm -rf "$B" && mkdir -p "$B/gen" "$B/classes"

aapt2 compile --dir "$SRC/res" -o "$B/res.zip"
aapt2 link -I "$FRAMEWORK_RES" --manifest "$SRC/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$B/gen" -o "$B/base.apk" "$B/res.zip"

find "$SRC/java" "$B/gen" -name '*.java' > "$B/sources.txt"
javac -nowarn -encoding UTF-8 --release 8 \
  -classpath "$ANDROID_JAR" -d "$B/classes" @"$B/sources.txt" 2>&1 | grep -v '^Picked up' || true
test -f "$B/classes/org/pocketlab/luxmeter/MainActivity.class"

dalvik-exchange --dex --min-sdk-version=26 --output="$B/classes.dex" "$B/classes" 2>&1 | grep -v '^Picked up' || true
test -s "$B/classes.dex"

cp "$B/base.apk" "$B/unsigned.apk"
(cd "$B" && zip -q -X unsigned.apk classes.dex)
zipalign -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"
OUT="$B/PocketLuxMeter-v$VERSION_NAME.apk"
apksigner sign --ks "$ROOT/signing/debug.keystore" --ks-pass pass:android \
  --ks-key-alias androiddebugkey --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$B/aligned.apk" 2>&1 | grep -v '^Picked up' || true
apksigner verify --verbose "$OUT" 2>&1 | grep -v '^Picked up'
ls -l "$OUT"
