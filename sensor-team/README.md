# Sensor Team Wi-Fi localization

Run the `sensor-team` configuration in Android Studio, or build and install the debug APK from the repository root. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :sensor-team:assembleDebug :sensor-team:testDebugUnitTest
./gradlew :sensor-team:installDebug
```

Launch **Sensor Team** on an API 29 or newer device. Turn on Wi-Fi and device location, then allow precise location when prompted. The 1F map requests an initial fix, and **Locate** requests another scan. Wi-Fi association and internet access are optional. A failed scan or match displays a dialog and retains the last successful marker.

Gradle packages `data/svg/floor-1.svg` and `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json` from the repository root. The module's build configuration is in `sensor-team/build.gradle.kts`, and generated assets are under `sensor-team/build/`. Place the fingerprint JSON at the same repository-relative path before building on another checkout. An APK built without the file can still display the map and reports the missing dataset when you request a position.

The APK is at `sensor-team/build/outputs/apk/debug/sensor-team-debug.apk`. The matcher standardizes each scan across all its valid APs, then uses shared BSSIDs for weighted KNN. Positions use SVG viewBox coordinates.

## PositionProvider integration

[`PositionProvider.getCurrentPosition()`](src/main/java/com/example/sensorteam/PositionProvider.kt) is a suspending Kotlin function with the following signature.

```kotlin
suspend fun getCurrentPosition(options: PositionOptions = PositionOptions()): PositionResult
```

`PositionOptions` has three optional string fields with defaults: `buildingId = "eng5"`, `mapVersion = "1.1"`, and `coordinateSystemId = "1.1"`. Supplied values are copied into the success payload as metadata. Positioning uses the Engineering Building 5 first-floor fingerprint dataset.

| Result variant | Fields |
|---|---|
| `PositionResult.Success` | `localization: LocalizationResult` and `trace: File?` |
| `PositionResult.Failure` | `reason: PositionError` and `trace: File?` |

The serializable `LocalizationResult` is available at `result.localization` on success.

| Kotlin property | JSON field | Type and meaning |
|---|---|---|
| `buildingId` | `building_id` | `String` from the resolved options |
| `mapVersion` | `map_version` | `String` from the resolved options |
| `coordinateSystemId` | `coordinate_system_id` | `String` from the resolved options |
| `position` | `position` | `LocalizationPosition` containing `x: Double` (horizontal), `z: Double` (vertical), and `floor: Int` (fixed at `1`). The coordinates use SVG viewBox units. |
| `confidence` | `confidence` | `Double` currently fixed at `0.0` |
| `timestamp` | `timestamp` | `String` containing the estimate time in ISO 8601 UTC |

On failure, `reason` contains an error such as `PERMISSION`, `SCAN_TIMEOUT`, `DATASET`, or `INSUFFICIENT_SIGNALS`. In both variants, `trace` holds the diagnostic CSV file if it was saved and is otherwise `null`. The trace is separate from the serialized localization payload.

See how to connect the Wi-Fi positioning provider to the main Android app in the [中文整合指南](../docs/development/PositionProvider_Integration.md) or the [English integration guide](../docs/development/PositionProvider_Integration.en.md).

## Existing files edited

- `settings.gradle.kts` registers the independent `:sensor-team` module.

## Positioning CSV traces

Each completed provider call writes a UTF-8 CSV to the app's private `files/position-traces/` directory. The `result` row records the final SVG coordinates or failure stage and reason. The `raw`, `normalized`, and `neighbor` rows contain the live RSSI readings, the Z-scores used for matching, and the ranked references with scores and weights.

After a manual **Locate** request, choose **Export CSV** to save a copy using the Android document picker. Failed requests with saved traces offer export after the positioning error dialog closes. Declining or cancelling leaves the internal CSV in place.

For a debug build, list the private traces and copy a selected file to your computer:

```sh
adb shell run-as com.example.sensorteam ls files/position-traces
adb exec-out run-as com.example.sensorteam cat files/position-traces/position-REQUEST_ID.csv > position.csv
```

## Verification

The debug APK builds and all five JVM tests pass. The packaged SVG and fingerprint JSON match their source files. The Windows verification used a writable Gradle cache and the locally installed SDK AAPT2 executable. Device checks are pending for live scanning, permission and stale-result errors, and marker updates on site.
