# Pocket Lux Meter v0.1 — verification report

Date: 2026-12-27. Build: PocketLuxMeter-v0.1.apk, 67,618 bytes,
SHA-256 1f5321def6f27dd7db93162bfb348ed6ff911efd279ab72b9e8487042aa56c22.
Package org.pocketlab.luxmeter, version 0.1 (code 1), minSdk 26 (Android 8.0), targetSdk 34.
Signed with a fixed debug key (CN=Android Debug), certificate SHA-256
d519c8141255ea1b5787743c391b13faa8694cda89cd51d07980902e387c6937. Keep this
keystore so later versions install over v0.1.

## What was tested, and how

Environment: Linux cloud computer, no Android emulator and no phone. No KVM
and no access to Google's SDK download server, so an emulator could not run.

Testing used Robolectric 4.18.1, which runs the app's own code on real
Android framework builds on the computer. Framework builds used: API 26
(Android 8.0), 28 (9), 29 (10), 30 (11), 33 (13), 35 (15), 36 (16).
API 34 could not be started: Robolectric's own Android 14 build lacks a class
its code needs (a tool defect, not an app defect).

Limits of this method, stated plainly:
- No light sensor exists on the computer. Sensor descriptions and readings
  were INJECTED through Android's SensorManager, exactly as Android delivers
  them. No real light was measured.
- Android's MediaStore (Download folder) and the system folder picker were
  replaced by stand-ins in the tests. The tests prove how the app calls them,
  not how a real phone's storage behaves.
- Nothing was installed or run on a phone or tablet.

Result: 188 test runs, 188 PASS, 0 FAIL (command: tools/test.sh).

## Results by PRD feature

Expected vs actual. PASS = verified by a test run on the framework builds above.

1. Light sensor detection (SensorManager, TYPE_LIGHT) — PASS. Default sensor
   found; second light sensor offered in a drop-down and selectable.
2. Missing sensor handled — PASS. Clear "No light sensor found" panel,
   Start disabled, no file created, no readings invented.
3. Real-time lux display — PASS. Display equals injected value (320 -> "320.0").
4. Live graph — PASS. Rendered with Android's graphics code; whole session
   stays visible with fixed memory (2,048 points; 8-hour run checked).
5. Minimum, maximum, time-weighted average — PASS. 10 s at 320 lx + 10 s at
   80 lx gives average 200.0 (by time, not by reading count).
6. Start, Stop, Reset — PASS. Stop releases the sensor and the screen-on lock;
   readings after Stop are ignored; Reset clears stats and graph.
7. Adjustable recording interval — PASS. 0.25 s to 60 s; 5 s for 60 s gave
   12 rows; locked while measuring.
8. Cumulative exposure in lux-hours — PASS. 8-hour run alternating 100/300 lx:
   1,600 lx·h expected, 1,600 ± 0.1 actual.
9. Calibration correction factor — PASS. Factor 1.25 scales display, stats and
   CSV; invalid input rejected; comma decimal accepted; range 0.01–100.
10. Sensor name, manufacturer, resolution, range — PASS (plus version, power,
    reporting mode, accuracy status).
11. CSV recording and export — PASS. Metadata lines (#), header, one row per
    interval with raw lux, factor, corrected lux, cumulative lux-hours.
    Dot decimals in any phone language. Export shares the last file
    (read-only permission granted to the receiving app).
12. Saved in Download/LuxMeter/ — PASS on Android 8–9 (real file in the
    framework's Download folder, permission asked first) and on 10+ through
    MediaStore (stand-in). No permission needed on 10+.
13. Alternative storage location — PASS with a stand-in folder provider
    (system folder picker opens; files created in the chosen folder).
14. Never overwrite — PASS. Three recordings within the same second produced
    three files (LuxMeter_YYYYMMDD_HHMMSS.csv, then _2, _3).
15. Portrait, landscape, phone, tablet — PASS. All controls present in all
    four layouts; pictures in docs/screens/.
16. Offline, no accounts, no keys, no cloud — PASS by inspection: the app has
    no INTERNET permission, so Android blocks all network access.
17. Readability — PASS. Every text colour meets WCAG 2.2 AAA (7:1) in light
    and dark themes (checked by test); buttons are 56 dp (64 dp on tablets).
18. Actual sensor data only — PASS. No rows are written before the first
    reading arrives; nothing is filled in or smoothed.

## NOT TESTED

- Installing and running on a real phone or tablet (OnePlus 8 Pro, Galaxy S26,
  Galaxy Tab A9/A9+). This is the first thing to check.
- Real light sensor readings and their accuracy.
- Real MediaStore saving to Download/LuxMeter/ and the real folder picker.
- Battery use on a device.

## Device-specific limitations (documented in the app)

- Phone light sensors are made for screen brightness. They differ by model,
  sit behind glass or under the display, depend on the light's angle, and
  some read the screen's own light. Values are uncalibrated unless a factor
  from comparison with a calibrated lux meter is entered. No absolute accuracy
  is claimed.
- The sensor reports only when light changes; a value holds until the next
  reading.
- Measuring stops (and the CSV says so) if the app leaves the screen or the
  screen is locked, because Android stops sensor delivery to background apps.
  The screen stays on while measuring.
- Maximum range and resolution are whatever the phone reports.

## Open defects

None found in the tested scope.
