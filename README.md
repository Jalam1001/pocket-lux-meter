# Pocket Lux Meter

An offline Android app that uses the phone's built-in ambient light sensor as a
logging illumination meter.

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
