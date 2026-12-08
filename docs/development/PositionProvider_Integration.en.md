# Integrating Sensor Team positioning into the app module

Both `:sensor-team` and `:app` are standalone Android applications. Extract the localization code into a shared Android library, such as `:fingerprint-localization`, so both applications use the same algorithm. Integrate **positioning and map display** first. Routing also needs a compatible, usable start position.

> **Status:** Section 1 is done. The library is `:fingerprint-localization` in `sensor-team/fingerprint-localization/`, and a successful `getCurrentPosition()` returns a `Position` in the unified Localization Result format. `:app` depends on it, and its debug build has a 定位測試 (positioning test) launcher entry that calls the library. See the [library README](../../sensor-team/fingerprint-localization/README.md). Sections 2–4 (production UI, 3D marker, route start) are not implemented yet.

## 1. Extract the localization code

Move the following four files from [Sensor Team](../../sensor-team/src/main/java/com/example/sensorteam/) into the shared library, together with the existing JVM tests. Keep each application's screen, permission dialogs, and WebView in its application module.

| File | Responsibility |
|---|---|
| `PositionProvider.kt` | Positioning entry point, coordinates, and success or failure results |
| `WifiFingerprintScanner.kt` | Requests fresh Wi-Fi scan results from Android |
| `FingerprintRepository.kt` | Reads the 1F fingerprint JSON and checks floor and coordinate-system metadata |
| `FingerprintMatcher.kt` | Standardizes all valid APs within each scan, then applies weighted KNN on shared BSSIDs |

Register the library in the root `settings.gradle.kts` and add `implementation(project(":fingerprint-localization"))` to both applications. Reuse the project's SDK, Kotlin, serialization, coroutines, and AndroidX settings. The current provider, result, and constructor dependencies are mostly `internal`. Expose a public factory such as `PositionProvider.create(context)`, along with the provider, `LocalizationPosition`, `LocalizationResult`, `PositionOptions`, `PositionResult`, and `PositionError`. Use the application context to initialize the scanner and read the asset. Keep scanning, parsing, and KNN implementation types internal to the library.

The current build reads `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json`. Move the fingerprint packaging logic into the library's generated assets so both APKs can read the JSON under its existing filename. Keep SVG packaging in Sensor Team and use the main app's existing map assets. If a checkout is missing the fingerprint file, place it at that path before building. Position requests without the asset return `DATASET`.

## 2. Request a position from Compose

Add a location button to `NavigationScreen` in [MainActivity.kt](../../app/src/main/java/com/example/campusindoornavigation/MainActivity.kt). Keep one provider instance in the screen or ViewModel. Carry over Sensor Team's manifest and runtime permission flow, including `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_WIFI_STATE`, and `CHANGE_WIFI_STATE`. Use the Activity Result API to request location permission. Once precise location is granted, call the provider from a coroutine. Wi-Fi and device location must be enabled.

The following call assumes permission has been granted and omits button state handling. Add the public factory during library extraction.

```kotlin
// Run in the screen or ViewModel coroutine scope.
when (val result = provider.getCurrentPosition()) {
    is PositionResult.Success -> lastPosition = result.localization.position
    is PositionResult.Failure -> positionError = result.reason
}
```

Disable the location button while a request is pending. Update UI state on success. On failure, show a dialog and retain the last successful marker. Repeated requests can encounter Android Wi-Fi scan throttling.

## 3. Pass the position to the 3D map

[FloorMap.kt](../../app/src/main/java/com/example/campusindoornavigation/FloorMap.kt) currently loads the map through `renderMap()` in `viewer.html`. Add a `position: LocalizationPosition?` parameter and pass the latest position from Compose. Wait for `mapBridge` to report readiness before calling a new JavaScript API such as `window.setUserPosition(u, v)`. Resend the latest position after a recreated WebView becomes ready.

Add or update a single marker in [3d/src/viewer.js](../../3d/src/viewer.js). Apply the same SVG-to-scene transform used by the floor map, then rebuild the app's packaged viewer through the 3D team's build process. Both modules currently use the same 1F SVG. Pass `position.x` as `u` and `position.z` as `v` in **SVG units**, which the viewer must transform into scene coordinates.

## 4. Use the fix as a routing start if needed

[RoutePlanner.kt](../../app/src/main/java/com/example/campusindoornavigation/routing/RoutePlanner.kt) currently accepts only exact on-node starts. A weighted KNN estimate usually falls between nodes. To start navigation, match the position to a safe routing node before creating a `RouteStart`. Match the graph's `buildingId`, `mapVersion`, `coordinateSystemId`, and floor. For the current draft graph, enable the explicit 1F SVG-units mode, or convert to the production graph coordinate system after calibration. The result includes a UTC timestamp and a placeholder confidence of 0.0.

## Acceptance checks

- Build both apps, confirm that both APKs contain the fingerprint JSON, and run the shared localization tests.
- At known points in Engineering Building 5, confirm that the marker aligns with the 1F map and stays aligned after rotation, zooming, and map retry.
- Check permission denial, Wi-Fi disabled, stale scans, and insufficient matches. Confirm that each failure shows a reason and preserves any existing position marker.
