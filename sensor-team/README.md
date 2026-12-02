# Sensor Team position demo

Run the `sensor-team` configuration in Android Studio, or build and install the debug APK from the repository root. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :sensor-team:assembleDebug :sensor-team:testDebugUnitTest
./gradlew :sensor-team:installDebug
```

Launch **Sensor Team** on an API 29 or newer device. The 1F map and its first simulated position appear offline. Tap **Simulate location** to move the marker to a different preset point. Coordinates use the SVG viewBox. The app uses neither phone sensors nor location permissions.

Gradle packages the repository's `data/svg/floor-1.svg` with the APK. The output APK is `sensor-team/build/outputs/apk/debug/sensor-team-debug.apk`.

## Existing files edited

- `settings.gradle.kts` registers the independent `:sensor-team` module.
- `openspec/changes/add-position-view/tasks.md` tracks implementation and verification progress.
