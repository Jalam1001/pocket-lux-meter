#!/usr/bin/env bash
# Runs the JVM test suite: plain unit tests plus Robolectric tests that run
# the app's code on real Android framework builds (API 26 to 35) on the JVM.
# Robolectric is not a device or an emulator; sensor readings are injected.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
B="$ROOT/build"
T="$ROOT/build/test"
LIB="${TESTLIB:-$HOME/tools/testlib}"
ANDROID_JAR="${ANDROID_JAR:-$HOME/tools/android-all-14-robolectric-10818077.jar}"
EXTRA="$HOME/tools/androidx-test-monitor-from-source.jar:$HOME/tools/androidx-stubs.jar"
test -f "$B/base.apk" || "$ROOT/tools/build.sh"
rm -rf "$T" && mkdir -p "$T/classes" "$T/res/com/android/tools" "$T/assets"
CP="$(ls "$LIB"/*.jar | tr '\n' ':')$EXTRA"
cat > "$T/res/com/android/tools/test_config.properties" <<P
android_merged_manifest=$ROOT/app/src/main/AndroidManifest.xml
android_resource_apk=$B/base.apk
android_merged_assets=$T/assets
android_custom_package=org.pocketlab.luxmeter
P
find "$ROOT/app/src/test/java" -name '*.java' > "$T/sources.txt"
javac -nowarn -encoding UTF-8 --release 17 -proc:none \
  -cp "$B/classes:$ANDROID_JAR:$CP" -d "$T/classes" @"$T/sources.txt" 2>&1 | grep -v '^Picked up' || true
CLASSES=$(cd "$T/classes" && find . -name '*Test.class' | sed 's#^\./##; s#\.class$##; s#/#.#g' | sort)
test -n "$CLASSES"
FILTER="${1:-}"
if [ -n "$FILTER" ]; then CLASSES=$(echo "$CLASSES" | grep -E "$FILTER"); fi
java -Xmx3g --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/sun.nio.fs=ALL-UNNAMED --add-opens=java.base/java.net=ALL-UNNAMED -Drobolectric.offline=false \
  -Dplm.out="$ROOT/build/test-out" -Dplm.root="$ROOT" \
  -cp "$T/classes:$T/res:$B/classes:$CP:$ANDROID_JAR" org.junit.runner.JUnitCore $CLASSES 2>&1 | grep -v '^Picked up'
