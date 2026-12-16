# 路徑組 V0.1 — 第二階段開發說明

> 2026-12-09 更新：依 PR #27 審查要求，移除路徑組自行合併樓層圖資的功能，改為直接使用地圖組全棟交付包。最新匹配及錯誤處理介面見[本週開發說明](Route_Position_Matching_2026-12-09.md)。舊版測試紀錄保留作為歷史證據。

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

### 呼叫範例（目前全棟草稿）

從 `data/drafts/building/bundle/` 或主 App 同版本導航資產載入全棟 Graph、Destination 及所有樓層 SVG，再接收相容版本的定位 JSON。以下 `svgByFloor` 為各層 SVG 的 Map<Int, String>：

```kotlin
val graph = RouteJson.decodeGraph(graphText)
val destinations = RouteJson.decodeDestinations(destinationsText)
val geometry = RouteGeometry.fromSvg(graph, svgByFloor.map { (floor, svg) -> RouteFloorSvg(floor, svg) })
val planner = RoutePlanner(destinations, allowDraftSvgUnits = true, geometry = geometry)
val start = RouteJson.decodeStart(startText)
val route = planner.findRoute(graph, start, "L_A118", "any")
val result = RouteJson.encodeRoute(route)
```

移動模式：`any` 不限制樓梯／電梯；`stair` 排除電梯邊；`elev` 排除樓梯邊。

舊 `findRoute()` 找不到合法匹配或路徑時回傳 `null`；新 `findRouteDetailed()` 可區分定位失敗與無路線。輸入資料不合法仍會拋出 `IllegalArgumentException`。請參閱本週開發說明。

### 如何顯示結果

- `path`：依序排列的 Graph 節點，包含座標與樓層。
- `length`：Graph 路徑的邊權重總和，不含定位點至首節點的接入距離。
- `floors`、`transitions`：經過的樓層及跨層設施紀錄。

直接匹配的接入線已檢查，但不包含在 `path` 內。房間門口備用匹配不代表已驗證定位點到門口的直線可通行，UI／3D 不應將這段畫成可走路線。

## 3. 目前限制及待整合事項

| 項目 | 目前狀態 |
| --- | --- |
| 跨樓層 | 演算法已通過模擬測試，待地圖組提供正式樓梯／電梯連接 |
| 座標 | 草稿仍使用 SVG 單位，待確認公尺比例、樓高及轉換 |
| 節點資料 | 舊版重疊座標已由地圖組修正；若未來精確匹配不唯一，仍拒絕猜測 |
| 特殊位置 | 定位誤差修正及無法直線接入節點的區域，留待後續討論 |
| 跨組整合 | 本機測試及 APK 編譯已通過，Android 執行期及實機串接待測 |

詳細驗證結果見[測試報告](Route_Milestone2_Validation_2026-12-03.md)。

## 附錄：實作及開發細節

<details>
<summary>多樓層圖資與正式座標</summary>

- 直接讀取地圖組 `data/drafts/building/bundle/graph.json`、`destinations.json` 與所有樓層 SVG；不再於路徑組執行樓層合併。
- 跨樓層配對、權重與驗證由地圖組產生器管理，路徑組只使用圖資中已提供的邊。
- 以 `RouteGeometry.fromSvg(graph, floorSvgs)` 讀取全棟 Graph 所有樓層 SVG。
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
python tools/routing/run_milestone2_checks.py --floors 1 2 3 4 5
python tools/routing/run_position_matching_checks.py
.\gradlew.bat :app:assembleDebug
```

`--floors` 只選擇測試起點／目的地樓層，仍讀取完整全棟 Graph、Destination 與所有樓層 SVG。模擬跨層測試使用獨立暫存圖資。JSON 回歸沿用[第一階段重現方式](Route_Milestone1_Validation_2026-11-25.md)，暫時 JVM 專案須複製 routing/ 內全部 Kotlin 檔案及 RouteJsonCheck.kt。

</details>
