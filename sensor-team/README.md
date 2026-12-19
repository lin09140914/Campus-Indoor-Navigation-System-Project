# Sensor Team Wi-Fi localization

Run the `sensor-team` configuration in Android Studio, or build and install the debug APK from the repository root. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :sensor-team:assembleDebug :fingerprint-localization:testDebugUnitTest
./gradlew :sensor-team:installDebug
```

The positioning code, fingerprint dataset and location permissions live in the shared Android library [`fingerprint-localization/`](fingerprint-localization/README.md) (Gradle module `:fingerprint-localization`). This standalone test app and the main app `:app` both depend on it. Change the algorithm there; this app keeps only its own map, dialogs and CSV export.

Launch **Sensor Team** on an API 29 or newer device. In a debug build, tap **Locate** to start a live scan. A release build also requests an initial fix when the 1F map loads. For live scans, turn on Wi-Fi and device location, then allow precise location when prompted. Wi-Fi association and internet access are optional. A failed scan or match displays a dialog and retains the last successful marker.

This app packages `data/svg/floor-1.svg` from the repository root (`sensor-team/build.gradle.kts`). The library packages `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json` (`sensor-team/fingerprint-localization/build.gradle.kts`). Place the fingerprint JSON at the same repository-relative path before building on another checkout. An APK built without the file can still display the map and reports the missing dataset when you request a position.

The APK is at `sensor-team/build/outputs/apk/debug/sensor-team-debug.apk`. Live positioning and debug replay both use the shared [weighted KNN matcher](#positioning-algorithm). Results follow the unified Localization Result format, with `x` and `z` in SVG viewBox units in `eng5_LOCAL_PENDING`.

## PositionProvider.getCurrentPosition()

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

## Integration with other modules

`:sensor-team` is an Android application and its positioning API is currently `internal`. To share it with `:app` or another consumer, extract the positioning code into an Android library such as `:fingerprint-localization`. Register that library in `settings.gradle.kts` and add `implementation(project(":fingerprint-localization"))` to each consuming module. In the library, expose a public provider factory and the API types used by callers, including `PositionOptions`, `PositionResult`, and its public payload types. Package the fingerprint JSON with the library or provide it from the host app.

Keep one provider instance in the host screen or ViewModel. The host must declare the Wi-Fi scan and location permissions and obtain precise location permission before calling. With Wi-Fi and device location enabled, call the suspending function from a coroutine. For example, after the shared library exposes the API:

```kotlin
scope.launch {
    val result = provider.getCurrentPosition()
    when (result) {
        is PositionResult.Success -> showPosition(result.localization.position)
        is PositionResult.Failure -> showPositionError(result.reason)
    }
}
```

Here, `scope` is the host's coroutine scope, and `showPosition` and `showPositionError` are host callbacks. To override only the metadata you need, pass named arguments from inside the coroutine:

```kotlin
val result = provider.getCurrentPosition(
    options = PositionOptions(mapVersion = "1.2"),
)
```

This call uses `buildingId = "eng5"` and `coordinateSystemId = "1.1"` from the defaults. Kotlin callers use the camelCase property names shown above. The snake_case names in the table are the serialized JSON fields. Changing an option labels the result and does not select a different dataset or convert its coordinates.
See how to connect the Wi-Fi positioning provider to the main Android app in the [中文整合指南](../docs/development/PositionProvider_Integration.md) or the [English integration guide](../docs/development/PositionProvider_Integration.en.md). Steps 1 (extract the library) and the `:app` dependency are done; the debug build of `:app` has a **定位測試** launcher entry that calls the library.

## Existing files edited

- `settings.gradle.kts` registers the independent `:sensor-team` module and `:fingerprint-localization` (in `sensor-team/fingerprint-localization/`).

## Positioning CSV traces

Each completed provider call writes a UTF-8 CSV to the app's private `files/position-traces/` directory. The `result` row records the final SVG coordinates or failure stage and reason. The `raw`, `normalized`, and `neighbor` rows contain the live RSSI readings, the Z-scores used for matching, and the ranked references with scores and weights.

After a manual **Locate** request, choose **Export CSVs** to save one ZIP containing `position-<request_id>.csv` and `wifi-scan-<request_id>.csv`. Use the positioning CSV for App replay. The scan CSV contains every Android scan result before the freshness filter, including BSSID, RSSI in dBm, frequency in MHz, and `ScanResult.timestamp - startedUs` in microseconds. Negative values mark observations last seen before the request started. A request with no scan results produces a scan CSV with only its header. Cancelling export leaves both files in the app.

### Offline position replay

In the Sensor Team debug build, extract `position-<request_id>.csv` from a live export ZIP and choose it with **Replay CSV**. Replay works with Wi-Fi off and location permission denied. It reads the saved raw BSSID and RSSI observations, applies the currently packaged allowlist, recomputes Z-scores and reruns weighted KNN. A trace from a failed field request can be replayed if it contains raw observations. A successful replay updates the existing 1F map marker.

Choose **Export Replay CSV** to save the new replay trace as one `position-<request_id>.csv`. This action leaves the imported file and the latest manual **Locate** ZIP available independently.

For a debug build, list the private traces and copy a selected file to your computer:

```sh
adb shell run-as com.example.sensorteam ls files/position-traces
adb exec-out run-as com.example.sensorteam cat files/position-traces/position-REQUEST_ID.csv > position.csv
```

## Verification

The debug APK builds and the library's JVM tests pass. The packaged SVG and fingerprint JSON match their source files. The Windows verification used a writable Gradle cache and the locally installed SDK AAPT2 executable. Device checks are pending for live scanning, permission and stale-result errors, and marker updates on site.

## Offline Wi-Fi fingerprint cleaning

Run the cleaner from the repository root with Python 3.8 or later.

```sh
python tools/wifi-fingerprint/clean.py
```

The default input is `sensor-data/wifi-fingerprint/eng5_floor1_wifi_fingerprints_org.json`. It is a JSON array of scan records with a `wifi_signals` array per scan and a nonempty string `bssid` per observation. The script writes `eng5_floor1_wifi_fingerprints.json`, `eng5_floor1_wifi_fingerprints.bssid-allowlist.json`, and `eng5_floor1_wifi_fingerprints.manifest.json` to `sensor-data/wifi-fingerprint/raw/`. The allowlist lists every distinct BSSID retained in the cleaned dataset. The shared localization library packages the cleaned JSON and allowlist for both Android apps.

Use `--input PATH` and `--output-dir DIRECTORY` to process another dataset or write to a separate directory. Explicit relative paths are resolved from the working directory. Other input files keep their basenames in the output directory. Invalid input produces a nonzero exit code.

The script counts each trimmed, case-folded BSSID once per scan. It keeps an observation when its BSSID appears in at least three scans across the input and at least three scans at that coordinate. A coordinate is identified by building ID, coordinate system ID, floor, and exact `position.x` and `position.z` values. Legacy records without a usable coordinate use the dataset-wide filter. The cleaner preserves all scan records and the values and order of surviving observations.

After writing the files, the terminal reports the number of distinct coordinates and the number of distinct retained APs at each point, including points with zero APs.

The manifest records `cleaning_rule_version`, the inclusive threshold `max_removed_scan_count`, source and output filenames and SHA-256 checksums, and before/after counts of scans, distinct BSSIDs, and observations. Bump `RULE_VERSION` from its current value of `1.2.0` when changing counting, filtering, or output behavior. Regenerate and commit the cleaned JSON, generated BSSID allowlist, and manifest together. Identical input bytes and rules produce identical output bytes.

## Positioning algorithm

The shared [Kotlin matcher](fingerprint-localization/src/main/java/com/example/fingerprintlocalization/FingerprintMatcher.kt) compares a single live or replayed scan against the packaged first-floor fingerprints.

1. **Prepare the signals.** Filter the phone scan against the packaged BSSID allowlist. For both the query and each reference scan, trim and lowercase BSSIDs, accept RSSI values from −126 to −1 dBm, and keep the strongest RSSI per BSSID. Compute z-scores separately within each scan using its mean and population standard deviation. An empty or constant-RSSI query cannot be normalized.
2. **Infer AP groups from the reference data.** Two BSSIDs supply grouping evidence when they have the same frequency and campus MAC signature and their RSSI differs by at most 3 dB in at least three reference scans. The signature ignores the local-administration bit of the first MAC octet and the high nibble of the fourth octet. Each BSSID in a qualifying pair must have exactly one recorded valid frequency across the dataset. BSSIDs without sufficient evidence are counted individually. Grouping is inferred from scan records and can include multiple BSSIDs per radio.
3. **Filter and score candidates.** Find the exact BSSIDs that appear in both scans, then count the distinct AP groups represented by those shared BSSIDs. A candidate needs at least **seven shared groups**. For each distance term, average the squared differences within each shared group first, then take the square root of the mean across groups. This gives each shared group equal influence even when it contains several matched BSSIDs.
4. **Estimate the position.** Rank candidates by ascending score and take the three best fingerprint records. Each gets weight `1 / (score + 0.1)`. The output is the weighted mean of their SVG coordinates. Multiple records at the same coordinate can each contribute weight. A match with fewer than three qualifying candidates returns `INSUFFICIENT_SIGNALS`.

The candidate score combines three terms.

| Term | Contribution |
|---|---|
| Normalized signal distance | Group-weighted z-score RMSE |
| Absolute signal distance | `0.25 × (group-weighted RSSI RMSE in dB / 10)` |
| Overlap penalty | `2 × (1 − shared group count / union group count)` |

The union includes every AP group observed in either scan. The shared count is based on exact BSSID matches, so two different aliases from the same group do not create a match by themselves. The absolute RSSI term retains signal-level information that per-scan z-scoring removes.

### Interpreting replay traces

The `raw` rows retain duplicate and excluded observations and record their allowlist membership in `in_bssid_allowlist`. The `normalized` rows show the z-score for each retained BSSID. The `result` row reports `qualifying_count` after the shared-group filter. In `neighbor` rows, `shared_bssids` is the exact BSSID match count, which can exceed the shared AP group count used for scoring. Each row also records the composite score, interpolation weight, and reference coordinates. Debug replay accepts older traces that lack the allowlist column and recomputes the estimate from their raw observations using the current packaged dataset and matcher.

In a same-location replay of two scans, the distance between the estimates fell from 108.86 to 0.46 SVG units after these changes. This measures repeatability for that scan pair. Measuring absolute positioning error requires the surveyed SVG coordinate of the scan location.

If Sensor Team reports a dataset error after switching from an older branch, clean the Sensor Team module and rebuild so its generated assets use the current fingerprint pair.
