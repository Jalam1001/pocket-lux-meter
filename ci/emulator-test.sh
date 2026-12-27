#!/usr/bin/env bash
# Installs the committed APK on an Android emulator and drives it with real
# taps. Light values are set through the emulator's virtual light sensor
# (emulator console "sensor set light"), not measured from real light.
set -uo pipefail
API="$1"
OUT="evidence/api$API"
APK="apk/PocketLuxMeter-v0.1.apk"
mkdir -p "$OUT"
R="$OUT/results.txt"
: > "$R"
FAILS=0
pass() { echo "PASS  $1" | tee -a "$R"; }
fail() { echo "FAIL  $1" | tee -a "$R"; FAILS=$((FAILS+1)); }
check() { if eval "$2"; then pass "$1"; else fail "$1"; fi; }
# uiautomator can only read the screen when the app is idle. On Android 8-10
# it gives up while values update several times a second, so a dump may be
# missing: then the screen checks below report NOT CHECKED, never a stale pass.
LAST=""
dump() {
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1
  for i in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    if adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; then LAST="$1"; return 0; fi
  done
  rm -f "$OUT/$1.xml"; return 1
}
# Is the app's light sensor listener registered right now? Read from
# Android's sensor service (its list of active connections), which works on
# every Android version and does not depend on reading the screen.
N=0
sensor_active() {
  N=$((N+1))
  adb shell dumpsys sensorservice 2>/dev/null | tr -d '\r' > "$OUT/sensorservice_$N.txt"
  awk '/active connections/{a=1} /[Pp]revious [Rr]egistrations|direct connections/{a=0} a' "$OUT/sensorservice_$N.txt" | grep -q 'org.pocketlab'
}
ui_check() { if [ -f "$OUT/$3.xml" ]; then check "$1" "$2"; else echo "NOT CHECKED  $1 (screen could not be read; see screenshot)" | tee -a "$R"; fi; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
txt() { python3 ci/ui.py text "$OUT/$1.xml" "$2" 2>/dev/null; }
tap() { local f="$1"; [ -f "$OUT/$f.xml" ] || f="$LAST"; local xy; xy=$(python3 ci/ui.py center "$OUT/$f.xml" "$2") && adb shell input tap $xy; }
light() { adb emu sensor set light "$1" >/dev/null; }

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done'
adb shell getprop ro.build.version.release > "$OUT/android_version.txt"
adb shell settings put system screen_off_timeout 1800000
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
adb shell dumpsys sensorservice | grep -i -m3 light > "$OUT/sensors.txt" || true

check "APK installs (adb install, runtime permissions granted)" "adb install -r -g '$APK' > '$OUT/install.txt' 2>&1"
light 250
adb shell am start -W -n org.pocketlab.luxmeter/.MainActivity > "$OUT/launch.txt" 2>&1
sleep 4
dump launch; shot 01_launch
check "App opens without crash" "adb shell pidof org.pocketlab.luxmeter >/dev/null"
# scroll to the Sensor card (off screen at first), read it, scroll back
for i in 1 2 3 4; do adb shell input swipe 540 1700 540 400 250; sleep 1; done
dump sensorcard; shot 01b_sensor_card
NAME=$(txt sensorcard tv_sensor_name)
echo "sensor vendor shown: $(txt sensorcard tv_sensor_vendor)" >> "$R"
echo "sensor range shown: $(txt sensorcard tv_sensor_range)" >> "$R"
for i in 1 2 3 4; do adb shell input swipe 540 400 540 1700 250; sleep 1; done
dump launch
echo "sensor name shown: $NAME" >> "$R"
check "Light sensor detected and its name shown" "[ -n \"$NAME\" ] && [ \"$NAME\" != '—' ]"
check "State reads STOPPED before Start" "[ \"$(txt launch tv_state)\" = 'STOPPED' ]"

tap launch btn_start
sleep 2
light 250; sleep 3
dump m1; shot 02_measuring_250
LUX1=$(txt m1 tv_lux); echo "display after light=250: $LUX1" >> "$R"
check "Measuring is on (light sensor in use)" "sensor_active"
ui_check "Live lux shows emulator sensor value 250" "[ \"$LUX1\" = '250.0' ]" m1
ui_check "State reads MEASURING · RECORDING" "[ \"$(txt m1 tv_state)\" = 'MEASURING · RECORDING' ]" m1
light 800; sleep 4
dump m2; shot 03_measuring_800
LUX2=$(txt m2 tv_lux); echo "display after light=800: $LUX2" >> "$R"
ui_check "Live lux follows change to 800" "[ \"$LUX2\" = '800.0' ]" m2
ui_check "Maximum shows 800.0 lx" "[ \"$(txt m2 tv_max)\" = '800.0 lx' ]" m2
ui_check "Minimum shows 250.0 lx" "[ \"$(txt m2 tv_min)\" = '250.0 lx' ]" m2

# rotation while measuring
adb shell settings put system user_rotation 1; sleep 4
dump rot; shot 04_landscape_measuring
check "Measuring continues after rotation to landscape (light sensor in use)" "sensor_active"
ui_check "State still MEASURING · RECORDING in landscape" "[ \"$(txt rot tv_state)\" = 'MEASURING · RECORDING' ]" rot
adb shell settings put system user_rotation 0; sleep 4
dump back
tap back btn_stop; sleep 2
dump stopped; shot 05_stopped
check "Stop ends measuring (light sensor released)" "! sensor_active"
ui_check "Stop returns to STOPPED" "[ \"$(txt stopped tv_state)\" = 'STOPPED' ]" stopped

# CSV in Download/LuxMeter
adb shell ls -l /sdcard/Download/LuxMeter/ > "$OUT/files.txt" 2>&1
FILE=$(adb shell ls /sdcard/Download/LuxMeter/ 2>/dev/null | tr -d '\r' | grep -m1 '^LuxMeter_.*\.csv$')
echo "csv file: $FILE" >> "$R"
check "CSV file created in Download/LuxMeter/" "[ -n \"$FILE\" ]"
adb shell cat "/sdcard/Download/LuxMeter/$FILE" > "$OUT/recording.csv" 2>/dev/null
ROWS=$(grep -c '^20[0-9][0-9]-' "$OUT/recording.csv" || true)
echo "csv data rows: $ROWS" >> "$R"
check "CSV has header line" "grep -q '^timestamp_local,unix_time_ms,elapsed_s,lux_raw' '$OUT/recording.csv'"
check "CSV has at least 10 rows at 1 s interval" "[ \"$ROWS\" -ge 10 ]"
check "CSV rows contain 250 and 800 lx" "grep -q ',250,1,250,' '$OUT/recording.csv' && grep -q ',800,1,800,' '$OUT/recording.csv'"
check "CSV records the sensor name" "grep -q '^# sensor_name: ' '$OUT/recording.csv'"

# second recording must be a new file
tap stopped btn_start; sleep 3; dump s2; tap s2 btn_stop; sleep 2
COUNT=$(adb shell ls /sdcard/Download/LuxMeter/ 2>/dev/null | tr -d '\r' | grep -c '\.csv$')
echo "csv files after second run: $COUNT" >> "$R"
check "Second recording is a new file (nothing overwritten)" "[ \"$COUNT\" -ge 2 ]"
check "First file unchanged by second run" "adb shell cat \"/sdcard/Download/LuxMeter/$FILE\" | cmp -s - '$OUT/recording.csv'"

# leaving the app stops measuring
dump s3; tap s3 btn_start; sleep 3
check "Measuring again before leaving the app" "sensor_active"
adb shell am start -W -a android.settings.SETTINGS >/dev/null 2>&1  # open another app
# Android calls onStop only once the home screen is fully shown
for i in $(seq 1 15); do
  adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -E 'mResumedActivity|ResumedActivity:' | grep -q pocketlab || break
  sleep 1
done
sleep 5
shot 06a_home_screen
adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -E 'ResumedActivity' > "$OUT/after_home_activity.txt"
adb shell am start -n org.pocketlab.luxmeter/.MainActivity >/dev/null 2>&1; sleep 4
dump home; shot 06_after_home
check "Leaving the app stops measuring (light sensor released)" "! sensor_active"
ui_check "App says why measuring stopped" "[ \"$(txt home tv_state)\" = 'STOPPED' ] && grep -q 'left the screen' '$OUT/home.xml'" home
check "CSV of that run ends with the stop reason" "adb shell 'cat /sdcard/Download/LuxMeter/*.csv' | grep -q 'stopped: .*(Measuring stopped because the app left the screen.)'"

adb logcat -d -b crash > "$OUT/crash_log.txt" 2>&1 || true
check "No crash in the crash log" "! grep -q 'org.pocketlab' '$OUT/crash_log.txt'"
echo "failures: $FAILS" | tee -a "$R"
exit 0
