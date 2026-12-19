# fingerprint-localization（定位組 Android Library）

Gradle 模組 `:fingerprint-localization`，位於定位組資料夾 `sensor-team/fingerprint-localization/`。它封裝 Wi-Fi 指紋定位（掃描、Z-score 標準化、加權 KNN）、1F 指紋資料集與定位權限，供主 APP `:app` 與定位組獨立測試 APP `:sensor-team` 共用。

## 引入

```kotlin
// 在 app 模組的 build.gradle.kts
dependencies {
    implementation(project(":fingerprint-localization"))
}
```

Library 的 manifest 會將 `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`ACCESS_WIFI_STATE`、`CHANGE_WIFI_STATE` 合併進 APP。建置時會將 `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json` 打包為 library asset，APP 不需另外複製。

## 呼叫 `getCurrentPosition()`

```kotlin
val provider = PositionProvider.create(context)          // 在畫面或 ViewModel 持有同一個
// 先以 PositionProvider.REQUIRED_PERMISSIONS 取得精確位置權限
when (val result = provider.getCurrentPosition()) {      // suspend，於協程中呼叫
    is PositionResult.Success -> result.position          // Position，符合統一定位結果規格
    is PositionResult.Failure -> result.reason            // PositionError，不含座標或信心值
}
```

`Position.toJson()` 輸出[統一資料規格](../../docs/interfaces/schemas/Data_Specification.md)第 6 節的定位結果：

```json
{"building_id":"eng5","map_version":"2026-12-05-eng5-node-dedup-draft1",
 "coordinate_system_id":"eng5_LOCAL_PENDING","position":{"x":412.3,"z":356.8,"floor":1},
 "confidence":0.61,"timestamp":"2026-12-06T01:02:03.456Z","unit":"svg-unit"}
```

- **座標**：1F 比例尺尚未量測，因此沿用草稿座標系 `eng5_LOCAL_PENDING`。`x`、`z` 是 1F SVG viewBox 單位，不是公尺。原點為 viewBox 左上角，SVG 向右為 `+x`，向下為 `+z`。額外的 `unit: "svg-unit"` 與草稿 Graph 一致，用來避免被誤認為公尺。
- **map_version**：與 `data/svg/floor-1.svg` 及 `data/drafts/floor-1/graph.json` 相同，由單元測試檢查。地圖改版時須同步更新 `Position.kt` 的 `Floor1Map`。
- **confidence**：`1 / (1 + s)`，`s` 為 K 個鄰居 KNN 分數的加權平均。完全吻合時為 1.0。此值不是機率，也不是距離誤差，屬暫定定義，須由準確度測試驗證。計算信心值不改變定位座標。
- **timestamp**：Wi-Fi 掃描完成時間，ISO 8601 UTC。

失敗原因 `PositionError`：`PERMISSION`、`WIFI_DISABLED`、`LOCATION_DISABLED`、`SCAN_REJECTED`、`SCAN_TIMEOUT`、`SCAN_UNAVAILABLE`、`DATASET`、`INSUFFICIENT_SIGNALS`。

`PositionProvider.create(context, traceDirectory)` 可指定資料夾，每次定位寫出一份 CSV 診斷紀錄（獨立測試 APP 使用此功能）。

## 測試

```sh
./gradlew :fingerprint-localization:testDebugUnitTest
```

JVM 測試涵蓋原有的標準化、KNN、CSV 紀錄與資料集檢查，並新增定位結果 JSON 欄位、信心值範圍、地圖版本一致性，以及以真實資料集重播掃描取得有效座標。
