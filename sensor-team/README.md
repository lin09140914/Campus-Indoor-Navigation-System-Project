# Sensor Team Wi-Fi localization

Run the `sensor-team` configuration in Android Studio, or build and install the debug APK from the repository root. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :sensor-team:assembleDebug :sensor-team:testDebugUnitTest
./gradlew :sensor-team:installDebug
```

Launch **Sensor Team** on an API 29 or newer device. Turn on Wi-Fi and device location, then allow precise location when prompted. The 1F map requests an initial fix, and **Locate** requests another scan. Wi-Fi association and internet access are optional. A failed scan or match displays a dialog and retains the last successful marker.

Gradle packages `data/svg/floor-1.svg` and `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json` from the repository root. The module's build configuration is in `sensor-team/build.gradle.kts`, and generated assets are under `sensor-team/build/`. Place the fingerprint JSON at the same repository-relative path before building on another checkout. An APK built without the file can still display the map and reports the missing dataset when you request a position.

The APK is at `sensor-team/build/outputs/apk/debug/sensor-team-debug.apk`. The matcher standardizes each scan across all its valid APs, then uses shared BSSIDs for weighted KNN. Positions use SVG viewBox coordinates.

## Existing files edited

- `settings.gradle.kts` registers the independent `:sensor-team` module.
- `openspec/changes/add-position-view/tasks.md` tracks implementation and verification progress.

## Fingerprint localization verification

The debug APK builds and all five JVM tests pass. The packaged SVG and fingerprint JSON match their source files. The Windows verification used a writable Gradle cache and the locally installed SDK AAPT2 executable. Device checks are pending for live scanning, permission and stale-result errors, and marker updates on site.
