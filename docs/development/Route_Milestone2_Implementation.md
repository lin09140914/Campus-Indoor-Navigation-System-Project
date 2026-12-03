# Route milestone 2 — implementation and verification

初始開發基準：master `03360826eab16e15a351518be3edc76a779f5004`。2026-12-03 確認最新 master 為 `7b1e503d6187d15da14bec300aa25158826cf675`，PR #24 已合併；兩份既有修改檔案 blob 未變。
原始 RoutePlanner.kt / run_core_checks.py 的 Git blob SHA 已分別核對為 `11ad2bf89c59f59ac92c633d48fa15f42dd6bde4` / `4a9bdeeaaade9844ca3457bf91c44263da3b9aba`。

## 功能

- 保留 `findRoute(graph, start, destinationId, mode)`、原本的 RouteJson 及 A* 核心。
- `RouteGeometry.fromSvg` 讀取各樓層 SVG 的牆體、房間、走廊及設施地板，檢查 SVG 建築／樓層／地圖版本與 Graph 相符。公尺圖資須由呼叫端提供與 floors.json 相符的正式座標轉換。
- 先以同樓層節點的 XZ 距離排序，逐一檢查定位點到節點是否穿越、接觸牆體，且整條線段均在已知通行區域內；找不到合法節點回傳 null。等距節點按 ID 決定順序。重複的精確座標維持拒絕。
- 已有 Graph 邊若碰牆，在 A* 前排除；無合法路線回傳 null。跨樓層邊的實際設施配對由地圖組負責。
- `RouteDataset.merge` 合併各樓層獨立 Graph / Destination；核對 building_id、map_version、coordinate_system_id、單位、ID、端點、權重。跨樓層邊只接收呼叫端明確提供且已確認的邊，絕不依名稱或距離自動建立。
- `RouteValidator` 獨立驗證 path、length、floors、transitions、mode 與圖資料。

## 呼叫範例

同樓層草稿（在 Android 中，graphText、destinationsText、svgText 應讀取同一版本的資產）：

```kotlin
val graph = RouteJson.decodeGraph(graphText)
val destinations = RouteJson.decodeDestinations(destinationsText)
val geometry = RouteGeometry.fromSvg(graph, listOf(RouteFloorSvg(1, svgText)))
val planner = RoutePlanner(destinations, allowDraftSvgUnits = true, geometry = geometry)
val start = RouteJson.decodeStart(startText)
val route = planner.findRoute(graph, start, "L_A125", "any")
val result = RouteJson.encodeRoute(route)
```

多樓層草稿：先用各樓層相符的 graph.json 與 destinations.json 建立 `RouteDataset`，再執行 `RouteDataset.merge(parts)`。如果地圖組確認跨層邊，傳入 `verifiedCrossFloorEdges`；未提供時各層不連通是正常結果。`RouteGeometry.fromSvg(merged.graph, floorSvgs)` 必須取得每層 SVG。若地圖組直接交付整棟 Graph，就不需要 merge。

正式資料不開啟 `allowDraftSvgUnits`；每個 `RouteFloorSvg` 提供由 floors.json 讀取的 `RouteSvgTransform(originX, originZ, scale, rotationDeg)`。不得將 SVG 單位當成公尺。不得將草稿定位座標假裝成感測器正式輸出。

## 保守限制及整合待辦

- 未載入 geometry 時只允許原本的精確節點定位，並信任原 Graph 邊；完整 milestone 2 使用情境必須載入 geometry。
- 目前實作針對已交付 SVG 的絕對 M/L/H/V/Z、rect、polygon；牆體不支援曲線或未套用的 transform，讀取時拒絕。已確認的 1F 大廳 C 曲線通行區採可驗證的內接弦多邊形，可能拒絕部分曲線邊緣合法位置；無法保守近似的曲線區會略過，不會以外接矩形假設可通行。完整通用 SVG 解析並非此次範圍。
- 通行區根據 SVG 分層幾何推定；未建模的障礙、門禁、人體淨寬、定位誤差、設施實際通行與地圖現勘不是本輪已驗證項目。
- Route 只含 Graph 原有節點，length 僅是圖邊權重總和。定位點至匹配節點的接入線段已檢查，但不塞入虛構節點；若 UI/3D 要畫此線段，應另以 Localization Result 和 route.path.first() 呈現，避免破壞共同資料契約。
- PR #24 已合併；跨樓層設施配對、公尺比例、正式樓高未確認。正式跨樓層路徑不能驗收。
- 12/03 Windows Android APK 編譯已通過；Android 執行期 XML parser、資產載入、UI / WebView 及實機串接仍未驗證。

## 測試

```powershell
python tools/routing/run_milestone2_checks.py
python tools/routing/run_core_checks.py --synthetic-only
# 在包含對應圖資的 checkout 執行
python tools/routing/run_milestone2_checks.py --floors 1
# 僅在三層同版草稿齊全時執行
python tools/routing/run_milestone2_checks.py --floors 1 2 3
.\gradlew.bat :app:assembleDebug
```

12/02 初版 35 項具名測試通過，見 [JVM 紀錄](route-validation/2026-12-02/milestone2-jvm-check.txt)。12/03 重新驗證：36 項具名測試（含獨立矩形線段裁切 oracle 的 625 點比對，574 合法匹配、51 拒絕），以及既有 147 組 A* / Dijkstra 自建圖回歸測試均通過，見 [最新 JVM 紀錄](route-validation/2026-12-03/milestone2-jvm-check.txt)。12/03 本人於 Windows 重新執行完整三層選定圖資測試、既有 JSON smoke test 及 Android APK 編譯，均通過。詳見 [本機驗證紀錄](Route_Milestone2_Validation_2026-12-03.md)。測試涵蓋隔牆最近點、牆角、門口、非通行區、跨層模式、版本錯誤、座標轉換、實際 SVG 大廳曲線片段、Route 驗證。另以 JavaScript 獨立讀取 PR #24 `3ad7e7ab8fc4af9dc5be7ebe83d1edab2f38b988` 全三層 SVG / Graph / Destination，核對 392 節點、399 邊、132 目的地及 503 牆體輪廓，沒有重複跨層 ID、邊端點、目的地對應或版本錯誤；所有節點與邊均未碰牆。此獨立比對不是完整 Kotlin 圖資測試，也不是 APK 驗收。

## 實際圖資測試及已知限制

- 最新 master 三層圖資共 392 節點、399 邊、132 目的地，版本 `2026-12-02-eng5-origin-draft2`。2F、3F 各有三組同座標不同 ID：C-004/STAIR-A-WEST、C-008/EXIT-B-E、C-010/EXIT-B-S（各自帶樓層前綴）。保留精確座標不唯一時回傳 null 的規則；測試個別列出這類拒絕，不當作圖不連通。
- `--floors 1 2 3` 會先檢查所有原圖邊及節點不碰牆，再以獨立 Dijkstra 比對每層所有精確節點對一個目的地的三種模式；預期可達但回傳 null 必須失敗。偏移 0.1 SVG 單位的取樣只作診斷，因沒有獨立的真實位置標記，不宣稱匹配率就是定位正確率。三層間沒有正式連線，因此跨樓層路徑須回傳 null。
- 定位誤差校正、凹入區域局部尋路、虛擬節點及真實跨層連接暫不納入本次 PR。

## GitHub 提交狀態

先前 AI 整合工具建立分支時收到 HTTP 403；本人已使用 GitHub Desktop 建立 `feature/route/milestone2-map-matching` 並推送 [commit 1040640](https://github.com/lin09140914/Campus-Indoor-Navigation-System-Project/commit/104064000676a1471db4a1607a2a3e0a49a5d7ec)。原始提交的 11 個檔案已與交付 ZIP 核對一致。12/03 Windows 測試使用該分支下載版本。PR 待提交審查。
