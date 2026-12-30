# Pocket Lux Meter v0.2: verification report

v0.2 adds a website and a self-contained web app. The Android app is unchanged.

Date: 2026-12-30. Updated for the Start measuring button on the Source tab (his request after his first phone look).

## Environment

- Local: headless Chromium 158 (Linux), Node 22, Rust 1.100 (wasm32-unknown-unknown), OpenJDK 17+.
- GitHub Actions (ubuntu-24.04): Playwright's Chromium, Node 22, Temurin 17, Rust stable.
- Live site: https://jalam1001.github.io/pocket-lux-meter/ tested from GitHub Actions (this build environment cannot open github.io).
- No phone or tablet was used. Every reading of a light sensor or a camera in these tests comes from a test-only stand-in (see "What was not tested").

## Summary

| Suite | Local | GitHub Actions | Live site |
|---|---|---|---|
| Camera estimate on his Android phone (Chrome 159), his test | | | PASS |
| Rust core unit tests | 5/5 PASS | 5/5 PASS | n/a |
| WebAssembly core and JavaScript ports vs the Android app's Java code | 12/12 PASS | 12/12 PASS | n/a |
| Browser tests (front page and web app) | 79/79 PASS | 79/79 PASS | 79/79 PASS |
| Android app identical to v0.1 (APK SHA-256 1f5321de…, app/, apk/, signing/ unchanged) | PASS | PASS | n/a |

## Version integrity

- `apk/PocketLuxMeter-v0.1.apk` SHA-256 `1f5321def6f27dd7db93162bfb348ed6ff911efd279ab72b9e8487042aa56c22`, the file tested on the emulators in v0.1. The release attaches this file unchanged.
- `git diff v0.1 HEAD -- app apk signing tools/build.sh tools/test.sh` is empty (checked in every web.yml run). The v0.1 JVM and emulator tests therefore still describe the shipped APK.

## Maths checked against the Android app

`tools/gen-vectors.sh` runs the Android app's own classes (ExposureStats, SampleBuffer, CsvFormat) and writes tests/vectors/java-vectors.json; CI regenerates it and checks it is identical.

- Statistics (min, max, time-weighted average, covered time, lux-hours, Start/Stop/Reset rules): 40 random sessions, 4,704 steps, all equal within 1e-9 relative.
- CSV number formatting: 318 values in three formats, all identical.
- Graph point thinning: identical points and keep-rate.
- Camera maths: sRGB decoding, mean linear luminance (grey 118 = 18.1 %), clipped share, E = C × Y ÷ (t × ISO), calibration.

## Browser checks (local run; the same suite runs on GitHub Actions and against the live site)

```
PASS | front page loads (phone)
PASS | front page title (phone)
PASS | front page "Open the web app" goes to app/ (phone)
PASS | front page APK link is the latest release APK (phone)
PASS | front page tells this Chrome the sensor needs the setting (phone)
PASS | front page text contrast at least 7:1 (phone)
PASS | front page has no sideways scrolling (phone)
PASS | front page has no script errors (phone)
PASS | front page loads (tablet)
PASS | front page title (tablet)
PASS | front page "Open the web app" goes to app/ (tablet)
PASS | front page APK link is the latest release APK (tablet)
PASS | front page tells this Chrome the sensor needs the setting (tablet)
PASS | front page text contrast at least 7:1 (tablet)
PASS | front page has no sideways scrolling (tablet)
PASS | front page has no script errors (tablet)
PASS | front page button opens the web app
PASS | front page sees the sensor when the setting is on
PASS | app shows no number without a source
PASS | app asks for a source
PASS | Start without a source opens the Source tab
PASS | Source says the sensor is turned off in this browser
PASS | Source shows the three steps to turn it on
PASS | light sensor choice is disabled
PASS | no Start measuring button without a usable source
PASS | a camera without exposure control is refused (Chromium fake camera)
PASS | Measure explains that no reading is possible and shows no number
PASS | app text contrast at least 7:1
PASS | app has no script errors
PASS | real sensor API, sensor permission not given (headless default): says blocked for this site
PASS | real sensor API, permission given, computer has no light sensor: says no sensor reachable
PASS | with a sensor the app picks the light sensor
PASS | live reading shows the sensor value
PASS | state shows measuring and recording
PASS | minimum and maximum
PASS | reading count
PASS | time-weighted average lies between min and max
PASS | lux-hours equal average x measured time
PASS | graph is drawn
PASS | settings are locked while measuring
PASS | Stop ends measuring
PASS | calibration factor doubles the displayed values
PASS | factor outside 0.01 to 100 is refused
PASS | each Start makes a new recording
PASS | CSV file name like the Android app
PASS | CSV header: the Android columns plus source
PASS | CSV rows hold the sensor values in order
PASS | CSV lux-hours never go down
PASS | CSV metadata names the source and the browser rounding
PASS | recordings survive a reload
PASS | a recording can be deleted
PASS | hiding the page stops measuring, like the Android app
PASS | no script errors in the sensor run
PASS | a camera with exposure control is accepted
PASS | camera estimate becomes the source
PASS | Source shows a Start measuring button once a usable source is chosen
PASS | Start measuring opens the Measure tab and starts
PASS | the app fixes exposure time and ISO (manual mode)
PASS | estimate follows E = C x Y / (t x ISO): grey 118 at 1/60 s, ISO 100 gives about 489 lx
PASS | estimate is labelled not calibrated
PASS | calibration hint is shown
PASS | one calibration brings the estimate to the reference
PASS | label changes to calibrated once
PASS | in too much light the app steps down to the shortest exposure and lowest ISO, then shows no estimate
PASS | if the camera leaves manual exposure, the app asks again, then uses the exposure the camera reports and says so
PASS | no script errors in the camera run
PASS | phone camera "lateReport": estimate about 489 lx with the fixed exposure
PASS | phone camera "lateReport": no script errors
PASS | phone camera "neverManual": estimate about 491 lx with the camera's own exposure, labelled
PASS | phone camera "neverManual": no script errors
PASS | phone camera "reject": estimate about 491 lx with the camera's own exposure, labelled
PASS | phone camera "reject": no script errors
PASS | phone camera "noValues": no estimate and a plain reason
PASS | phone camera "noValues": no script errors
PASS | tablet landscape: side rail and two columns
PASS | tablet: no sideways scrolling
PASS | web app opens with no network after the first visit
PASS | installable: manifest with name, icons and standalone display
PASS | version 0.2.0 shown in Settings
```

Screenshots and a sample CSV from the live run are on the `web-evidence` branch.

## Browser support (from documentation and from the checks above)

- AmbientLightSensor is off by default in every browser (caniuse.com/ambient-light; W3C Working Draft 14 May 2026). Chromium exposes it with the flag `#enable-generic-sensor-extra-classes`: checked here, absent by default and present with the flag in Chromium 158.
- Chromium rounds readings to the nearest 50 lx and reports only changes of more than 25 lx (Chromium change described on the W3C Devices and Sensors list, 2021). NOT TESTED here: the virtual sensor in headless Chromium did not connect.
- Camera exposure control (exposureMode manual, exposureTime, iso): supported by Chrome on Android per the W3C mediacapture-image implementation status. Chromium's fake camera has no exposure control and the app correctly refuses it (checked).

## On his phone (reported from his screenshot, not run by me)

- Chrome 159 on Android: Source tab works; camera estimate available with "exposure lock works"; back camera with exposure 1/38373 s to 1 s and ISO 50 to 800; light sensor off (flag not turned on). On Measure the first version stopped at once with "The camera switched back to automatic exposure" and gave no reading.

Fix (this report): the app now waits about 1.5 s after each exposure request before checking it, accepts a camera that reports matching exposure time and ISO even if it does not report the mode, sends white balance as a separate optional request, and asks twice more before giving up on the fixed exposure. If the camera still will not hold it, the estimate uses the exposure time and ISO the camera reports it chose itself, labelled "camera's own exposure" and noted in the CSV; if the camera reports neither, the app says so and shows no number. A camera log is shown in Settings, Device details. The new stand-in cameras reproduce the phone's behaviour (late report, never manual, request refused, no values reported); the previous version fails the "never manual" check. 

Retest after the fix, 2026-12-30 20:50 UTC, on his Android phone in Chrome 159: PASS. His words: "Yes it worked" (camera estimate shows a reading after Start measuring). This was his own test on real hardware; I did not see the reading or which exposure mode the camera used.

## What was not tested

- Real phone: the camera estimate worked on his phone (above). NOT TESTED on a real phone or tablet: the light sensor with the Chrome flag on, Chrome's 50 lx rounding, the accuracy of the camera estimate against a reference meter, installing the web app to the home screen, wake lock, the Tab A9+.
- Sensor readings in the browser tests come from a test-only stand-in for AmbientLightSensor; camera frames come from a test-only stand-in camera (a grey canvas with phone-like exposure controls). The real APIs were checked only for: sensor switched off, sensor blocked, sensor on with no hardware, camera without exposure control.
- The camera constant (4500) is a textbook value for an f/1.8 phone lens with a white diffuser; it is not measured. Readings are labelled as estimates.

## Open defects

None known.
