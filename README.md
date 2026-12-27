# Pocket Lux Meter

Offline Android app (Android 8 and later) that turns the phone's ambient light
sensor into a logging lux meter: live lux, graph, min/max/time-weighted
average, lux-hours, calibration factor, CSV files in Download/LuxMeter/.

Build: tools/build.sh (needs Ubuntu packages android-sdk-build-tools,
android-framework-res, dalvik-exchange and the Robolectric android-all 14 jar).
Tests: tools/test.sh. Verification: docs/VERIFICATION-0.1.md.
