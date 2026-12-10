# 將 Sensor Team 定位接入 app 模組

目前 `:sensor-team` 與 `:app` 都是獨立的 Android application。建議將定位程式抽成共用 Android library（例如 `:fingerprint-localization`），讓兩個 app 使用同一份演算法。主 app 可以先接上 **定位與畫點**，路徑規劃另接座標相容且可用的起點。

> **進度：** 第 1 節已完成。Library 為 `:fingerprint-localization`，位於 `sensor-team/fingerprint-localization/`，`getCurrentPosition()` 成功時回傳符合統一定位結果規格的 `Position`。`:app` 已加入依賴，debug 版另有「定位測試」入口可呼叫 library。用法見 [library README](../../sensor-team/fingerprint-localization/README.md)。第 2～4 節（正式 UI、3D 標記、導航起點）尚未實作。

## 1. 抽出定位程式

將以下四個檔案從 [sensor-team 原始碼](../../sensor-team/src/main/java/com/example/sensorteam/) 移到共用 library，並搬移現有的 JVM 測試。保留兩個 app 各自的畫面、權限對話框與 WebView。

| 檔案 | 職責 |
|---|---|
| `PositionProvider.kt` | 定位入口、座標與成功／失敗結果 |
| `WifiFingerprintScanner.kt` | 向 Android 請求新鮮的 Wi-Fi 掃描結果 |
| `FingerprintRepository.kt` | 讀取 1F 指紋 JSON，檢查樓層與座標系 |
| `FingerprintMatcher.kt` | 對每筆掃描的所有有效 AP 做 Z-score，再按共同 BSSID 進行加權 KNN |

在根目錄 `settings.gradle.kts` 註冊 library，讓 `:app` 與 `:sensor-team` 都使用 `implementation(project(":fingerprint-localization"))`。沿用專案的 SDK、Kotlin、serialization、coroutines 和 AndroidX 設定。現有 `PositionProvider`、`PositionResult` 和建構依賴多為 `internal`，因此 library 應提供公開工廠（例如 `PositionProvider.create(context)`），只公開 provider、`LocalizationPosition`, `LocalizationResult`, `PositionOptions`、`PositionResult` 和 `PositionError`。工廠用 application context 建立掃描器並從 assets 讀取指紋，掃描、解析與 KNN 型別可保留在 library 內。

目前建置來源為 `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json`。將現有的指紋資產打包邏輯移到共用 library 的 generated assets，讓兩個 APK 都能以原本的檔名讀到 JSON。保留 `sensor-team` 自己的 SVG 打包設定；`app` 使用它既有的地圖資產。指紋若未隨 checkout 取得，須在建置前放到上述路徑，否則定位會回報 `DATASET`。

## 2. 從 Compose 畫面發起定位

在 [MainActivity.kt](../../app/src/main/java/com/example/campusindoornavigation/MainActivity.kt) 的 `NavigationScreen` 加入定位按鈕，並由畫面或 ViewModel 持有同一個 provider。承接 `sensor-team` 的 manifest 權限與執行期流程，包括 `ACCESS_COARSE_LOCATION`、`ACCESS_FINE_LOCATION`、`ACCESS_WIFI_STATE`、`CHANGE_WIFI_STATE`。用 Activity Result API 宣告定位權限請求，取得精確位置權限後，再從畫面的協程呼叫 provider。確認 Wi-Fi 與裝置位置服務均開啟。

以下是建議的呼叫方式。公開工廠需在抽取 library 時新增。範例假設權限已取得，並省略按鈕忙碌狀態管理。

```kotlin
// Run in the screen or ViewModel coroutine scope.
when (val result = provider.getCurrentPosition()) {
    is PositionResult.Success -> lastPosition = result.localization.position
    is PositionResult.Failure -> positionError = result.reason
}
```

定位期間停用按鈕。成功時更新畫面狀態，失敗時顯示對話框並保留上次成功的點。連按請求可能遇到 Android Wi-Fi 掃描節流。

## 3. 把座標交給 3D 地圖

[FloorMap.kt](../../app/src/main/java/com/example/campusindoornavigation/FloorMap.kt) 目前只負責用 `viewer.html` 的 `renderMap()` 載入地圖。新增 `position: LocalizationPosition?` 參數，讓 Compose 傳入最新座標。等 `mapBridge` 回報地圖就緒後，才呼叫擬新增的 JS API，例如 `window.setUserPosition(u, v)`。WebView 重建後應在就緒時補送最新座標。

在 [3d/src/viewer.js](../../3d/src/viewer.js) 新增或更新同一個 3D 標記，沿用地圖目前的 SVG 到場景轉換，再依 3D 團隊的建置流程更新 app 封裝的 viewer。兩個模組目前使用同一版 1F SVG，以 `position.x` 作為 `u`、`position.z` 作為 `v`，兩者皆為 **SVG units**；它們需要經過 viewer 的場景轉換才能放進 3D 場景。

## 4. 若要將定位點用作導航起點

[RoutePlanner.kt](../../app/src/main/java/com/example/campusindoornavigation/routing/RoutePlanner.kt) 目前只接受落在路網節點上的起點。KNN 的加權結果通常落在節點之間。若之後要啟動導航，需先將定位結果匹配到可安全使用的路網節點，再建立 `RouteStart`。路網須匹配 `buildingId`、`mapVersion`、`coordinateSystemId` 與樓層，並明確啟用 1F 草稿 SVG units 模式，或在取得尺規校正後轉為正式路網座標。定位結果包含 UTC 時間戳，可信度暫為 0.0。

## 驗收

- 建置兩個 app，確認 APK 各自含指紋 JSON，並跑通共用 library 的定位測試。
- 在工程五館 1F 以已知採樣點測試，確認 3D 標記與圖面對齊，旋轉、縮放及地圖重試後仍位置正確。
- 測試拒絕權限、Wi-Fi 關閉、掃描過舊與匹配不足。確認顯示原因，且已有的定位點保留在地圖上。
