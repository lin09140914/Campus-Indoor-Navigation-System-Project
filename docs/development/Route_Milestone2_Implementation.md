# 路徑組 V0.1 — 第二階段開發說明

## 1. 完成內容

- 起點不必剛好位於 Graph 節點，可自動匹配同樓層最近的合法節點。
- 檢查定位點接入路線及 Graph 邊是否碰到牆壁。
- 支援多樓層路徑搜尋與樓梯、電梯模式，並驗證輸出路徑。

沿用原本的 A*、`findRoute()` 介面與 JSON 格式。

## 2. 各組如何串接

| 組別 | 提供或接收的資料 |
| --- | --- |
| 地圖組 | 提供 Graph、Destination、各樓層 SVG，正式圖資另需 floors.json |
| 定位組 | 提供使用者座標、樓層及其他 Localization Result 欄位 |
| UI 組 | 提供目的地 ID 與移動模式，接收 Route 或失敗結果 |
| 3D 組 | 使用 Route 中的節點座標與樓層繪製路線 |

資料流程：定位結果與目的地 → 合法節點匹配 → A* 搜尋 → Route 驗證 → UI／3D 顯示。

### 呼叫範例（目前 1F 草稿）

先載入同版本的 Graph、Destination、SVG 與定位 JSON，再呼叫：

```kotlin
val graph = RouteJson.decodeGraph(graphText)
val destinations = RouteJson.decodeDestinations(destinationsText)
val geometry = RouteGeometry.fromSvg(graph, listOf(RouteFloorSvg(1, svgText)))
val planner = RoutePlanner(destinations, allowDraftSvgUnits = true, geometry = geometry)
val start = RouteJson.decodeStart(startText)
val route = planner.findRoute(graph, start, "L_A118", "any")
val result = RouteJson.encodeRoute(route)
```

移動模式：`any` 不限制樓梯／電梯；`stair` 排除電梯邊；`elev` 排除樓梯邊。

找不到合法匹配或路徑時回傳 `null`；輸入資料不合法時拋出 `IllegalArgumentException`。UI 需處理這兩種情況。

### 如何顯示結果

- `path`：依序排列的 Graph 節點，包含座標與樓層。
- `length`：Graph 路徑的邊權重總和，不含定位點至首節點的接入距離。
- `floors`、`transitions`：經過的樓層及跨層設施紀錄。

定位點到第一個節點的接入線已檢查，但不包含在 `path` 內。若需要顯示，請另外以原定位點與首節點繪製。

## 3. 目前限制及待整合事項

| 項目 | 目前狀態 |
| --- | --- |
| 跨樓層 | 演算法已通過模擬測試，待地圖組提供正式樓梯／電梯連接 |
| 座標 | 草稿仍使用 SVG 單位，待確認公尺比例、樓高及轉換 |
| 節點資料 | 2F、3F 各有三組重疊座標，精確匹配不唯一時回傳 `null` |
| 特殊位置 | 定位誤差修正及無法直線接入節點的區域，留待後續討論 |
| 跨組整合 | 本機測試及 APK 編譯已通過，Android 執行期及實機串接待測 |

詳細驗證結果見[測試報告](Route_Milestone2_Validation_2026-12-03.md)。

## 附錄：實作及開發細節

<details>
<summary>多樓層圖資與正式座標</summary>

- 每層建立 `RouteDataset(graph, destinations)`，以 `RouteDataset.merge(parts, verifiedCrossFloorEdges)` 合併。若已取得整棟 Graph，則不必合併。
- `verifiedCrossFloorEdges` 預設為空，須由地圖組確認實際樓梯／電梯配對及權重後才提供。
- 以 `RouteGeometry.fromSvg(merged.graph, floorSvgs)` 讀取每層 SVG。
- 正式公尺圖資不可開啟 `allowDraftSvgUnits`。每個 `RouteFloorSvg` 需提供依 floors.json 建立的 `RouteSvgTransform(originX, originZ, scale, rotationDeg)`。
- 草稿 SVG 單位不是公尺，也不是正式感測器座標。

</details>

<details>
<summary>程式檔案與匹配規則</summary>

| 檔案（routing/） | 功能 |
| --- | --- |
| RoutePlanner.kt | 主介面、資料模型、A* 與流程控制 |
| RouteJson.kt | 原有 JSON 讀取及輸出（不變） |
| RouteGeometry.kt | SVG 解析、牆壁與通行區判斷、節點匹配 |
| RouteDataset.kt | 合併多樓層資料並檢查一致性 |
| RouteValidator.kt | 驗證節點、邊、成本、樓層、模式及跨層紀錄 |

候選節點依同樓層 XZ 直線距離排序，等距按 ID。接入線須全段位於通行區且不碰牆；已知碰牆的同層 Graph 邊也會被排除。精確座標不唯一時拒絕匹配。精確 Graph 錨點仍須不在已知牆體內；未載入 geometry 時只保留舊版精確節點行為。RouteValidator 檢查輸出一致性，不取代最短路徑及幾何獨立驗證。

SVG 解析限於已交付圖資的絕對 M/L/H/V/Z、rect、polygon；不支援的牆體曲線或未套用 transform 會拒絕。1F 大廳 C 曲線通行區使用保守內接弦近似，可能拒絕部分合法邊緣；無法安全近似的曲線區略過。未建模障礙、門禁、人體淨寬及現勘不在本次驗證範圍。

</details>

<details>
<summary>如何重跑測試</summary>

核心測試需要 Python、JDK 及 kotlinc。從專案根目錄執行：

```powershell
python tools/routing/run_milestone2_checks.py
python tools/routing/run_core_checks.py --synthetic-only
python tools/routing/run_milestone2_checks.py --floors 1 2 3
.\gradlew.bat :app:assembleDebug
```

三層測試需使用同版本圖資；單層可用 `--floors 1`。JSON 回歸沿用[第一階段重現方式](Route_Milestone1_Validation_2026-11-25.md)，暫時 JVM 專案須複製 routing/ 內全部 Kotlin 檔案及 RouteJsonCheck.kt。

</details>
