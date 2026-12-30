# Pocket Lux Meter

An offline Android app, and a web app, that use the phone's built-in ambient
light sensor as a logging illumination meter.

**Website:** https://jalam1001.github.io/pocket-lux-meter/
**Web app:** https://jalam1001.github.io/pocket-lux-meter/app/ (installable, works offline)
**Android app:** [Download the APK](https://github.com/Jalam1001/pocket-lux-meter/releases/latest/download/PocketLuxMeter.apk) (Android 8 and later)
**Status:** v0.1: live lux, illumination-versus-time graph, minimum, maximum,
time-weighted average, cumulative exposure in lux-hours, Start/Stop/Reset,
recording intervals from 0.25 s to 60 s, optional calibration factor, sensor
details, CSV files in Download/LuxMeter/ or a folder you choose.

> Phone light sensors are made for screen brightness, not for science. Without a
> calibration factor from comparison with a calibrated lux meter, readings are
> uncalibrated. No absolute accuracy is claimed.

No internet permission, no accounts, no API keys, no cloud. The CSV format and
the limits of phone sensors are described in the app's "About these numbers"
card and in [docs/VERIFICATION-0.1.md](docs/VERIFICATION-0.1.md).

## Web app (v0.2)

A self-contained web app that does not need the Android app. It reads lux in
one of two ways, chosen on its Source tab:

1. **Light sensor** (first choice): the browser's `AmbientLightSensor`. Browsers
   keep it switched off by default. Chrome, Edge and Opera expose it after the
   flag `chrome://flags/#enable-generic-sensor-extra-classes` ("Generic Sensor
   Extra Classes") is set to Enabled. Chrome rounds readings to the nearest
   50 lx and sends a new value only after a change of more than 25 lx.
   Samsung Internet, Firefox and Safari cannot read the sensor.
2. **Camera estimate** (fallback): the back camera with exposure time and ISO
   fixed by the app (Chrome on Android), lux ≈ C × mean linear luminance ÷
   (exposure time × ISO). Always labelled as an estimate; one calibration
   against a reference reading sets C.

Where neither is possible, the app says so and shows no number. Statistics
(minimum, maximum, time-weighted average, lux-hours), frame luminance and the
camera estimate run in WebAssembly (`core/`, Rust, no dependencies). The CSV
has the Android app's columns plus `source`. Recordings stay in the browser
(IndexedDB) until downloaded or deleted.

- `tools/build-web.sh` builds `web/app/lux_core.wasm` (Rust with the
  `wasm32-unknown-unknown` target).
- `tools/test-web.sh` runs the Rust tests, checks the WebAssembly core and the
  JavaScript ports against vectors produced by the Android app's own Java
  classes (`tools/gen-vectors.sh`), then the browser tests in headless
  Chromium (`tests/web/`).
- `.github/workflows/web.yml` tests, deploys `web/` to GitHub Pages and runs
  the browser tests against the live site; results go to the `web-evidence`
  branch.

## Build and test

- `tools/build.sh` builds `build/PocketLuxMeter-v0.1.apk` (Ubuntu packages
  android-sdk-build-tools, android-framework-res and dalvik-exchange, plus
  Robolectric's android-all 14 jar from Maven Central for compiling).
- `tools/test.sh` runs the JVM tests (unit tests and Robolectric tests on
  Android 8 to 16 framework code).
- `.github/workflows/emulator.yml` installs the APK on Android emulators and
  drives it; results go to the `ci-evidence` branch.
- Signing: the fixed debug key in `signing/debug.keystore`. Keep it, so every
  later version installs over the earlier one.

The code is split so later instruments can reuse it: `instrument/` (sensor
access behind one interface), `measure/` (statistics and graph history),
`record/` (CSV files and storage) and `ui/` (graph).

## Authors

Javed (Jalam1001): idea, requirements and acceptance testing.
Built with Claude (Anthropic).
