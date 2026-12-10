# 路徑組 V0.1 — 房間門口備用匹配與定位錯誤處理（2026-12-09）

## 1. 完成內容

本次接續已合併的 PR #27，在最新 master `4616af0`（含 PR #36）上完成兩項改進，程式提交為 `a17c008`：

- 找不到可直線抵達的合法節點時，若可辨識唯一所屬房間，使用該房間的合法門口節點作為備用起點。
- 新增詳細結果介面，區分定位失敗與目的地不可達；原本的 `findRoute()` 仍回傳 `Route?`，共用 JSON 不變。

依 PR #27 審查要求，移除路徑組重複的圖資合併檔案，正式流程與相關測試均直接讀取地圖組全棟 Graph、Destination 及同版本 SVG。地圖組負責跨樓層配對與圖資合併；路徑組只使用已提供的圖資。A* 核心演算法未改動；本次不新增版本 Adapter，也不改其他組的 UI、定位或 3D 程式。

## 2. 匹配流程及使用方式

定位結果 → 確認資料版本、座標及樓層 → 起點匹配 → A* → Route 驗證 → UI／3D。

| 匹配或錯誤 | 意義 |
| --- | --- |
| `EXACT` | 使用唯一精確 Graph 錨點；載入 geometry 時仍拒絕已知牆體內的點 |
| `DIRECT` | 選擇同樓層最近且整段接入線合法的節點 |
| `ROOM_DOOR` | 無直接匹配時，改用唯一所屬房間最近的合格門口節點 |
| `INVALID_AREA` | 位於已知牆體或未定義為合法通行的區域（非精確節點的幾何判斷） |
| `AMBIGUOUS_NODE` | 精確位置對應多個節點，拒絕猜測 |
| `NO_SAFE_MATCH` | 找不到直接匹配或符合條件的房間門口 |
| `NoRoute` | 已取得導航起點，但目的地不可達 |

`ROOM_DOOR` 是將導航起點設在門口，不是計算從定位點到門口的實際行走路線。**不能把這段備用匹配畫成已驗證的不穿牆直線。** Route 的 `path` 從 Graph 起點開始，`length` 是 Graph 邊權重總和，不包含接入距離。

### 呼叫範例

使用目前全棟 Graph、Destination 與相同版本的各層 SVG（1–5，5 代表 RF）。以下假設 `graphText`、`destinationsText`、`svgByFloor: Map<Int, String>` 與同版本 `startText` 已由呼叫端載入：

```kotlin
val graph = RouteJson.decodeGraph(graphText)
val destinations = RouteJson.decodeDestinations(destinationsText)
val geometry = RouteGeometry.fromSvg(
    graph, svgByFloor.map { (floor, svg) -> RouteFloorSvg(floor, svg) }
)
val planner = RoutePlanner(destinations, allowDraftSvgUnits = true, geometry = geometry)
val start = RouteJson.decodeStart(startText)
when (val result = planner.findRouteDetailed(graph, start, "L_A129", "any")) {
    is RouteSearchResult.Success -> {
        val routeJson = RouteJson.encodeRoute(result.route)
        // 傳給 3D 組；ROOM_DOOR 時不要把定位點到門口畫成可走直線。
    }
    is RouteSearchResult.PositionFailure -> {
        // 依 result.reason 提示重新定位或無安全匹配點。
    }
    RouteSearchResult.NoRoute -> {
        // 已有起點，但目前模式或路網下無可達路線。
    }
}
```

呼叫端另需處理不合法輸入的 `IllegalArgumentException`（例如 metadata 不一致）；上例的詳細結果不會取代資料驗證。未載入 `geometry` 時只保留精確節點行為，不能處理任意座標。`allowDraftSvgUnits = true` 僅適用目前草稿；SVG 單位不是公尺。移動模式 `any` 不限制設施、`stair` 排除電梯邊、`elev` 排除樓梯邊。

### 門口如何辨識

`RouteGeometry.kt` 使用 SVG `rooms` 圖層的 `data-room-id` 與房間多邊形，找出唯一所屬房間；再使用 `doors` 圖層中相同的 `data-room-id` 與 `data-opening-axis/fixed/min/max` 定位開口。候選 Graph 節點必須同樓層、`type = door`、落在該開口上且不在牆體內。依 XZ 直線距離選最近者（等距依 ID）。不依靠門扇圓弧或 ID 字尾判斷。沒有房間 ID、開口關聯或對應節點的空間不適用此備用機制。

## 3. 測試結果（使用者本機，2026-12-09）

測試於移植後 `a17c008` 執行，Python 3.13、Node 26.14.0、JDK 25.0.3、kotlinc；Android 使用專案原有 Gradle wrapper。

| 測項 | 結果 |
| --- | --- |
| 人工建圖的 7 項功能／舊介面檢查 | 全通過：同房間門口、排除無關較近門口、牆內／區外拒絕、無路線、精確／直接匹配與舊介面 |
| 正式圖資，無幾何 | 60/60（0 可達、60 不可達） |
| 正式圖資，有幾何 | 60/60（0 可達、60 不可達） |
| 假設跨層圖資，無幾何 | 60/60（36 可達、24 不可達） |
| 假設跨層圖資，有幾何 | 60/60（36 可達、24 不可達） |
| `:app:assembleDebug :app:testDebugUnitTest` | BUILD SUCCESSFUL（17s） |

每組跨層比較為 5 個起點樓層 × 4 個不同目的地樓層 × 3 種模式，各選代表起終點；A* 與 Dijkstra 比對可達性、路徑成本，並驗證成功路線。使用幾何時兩者共用同一幾何判斷，並非獨立驗證 SVG 本身是否符合現場。正式圖資 540 節點、550 邊；使用地圖組產生器在 checkout 外建立 15 條假設跨層邊（共 565 邊），樓梯成本為 XZ 距離 +40，電梯 +20，僅供測試，RF 維持封鎖。臨時資料已清除，正式圖資未修改。

### 11 筆定位紀錄

讀取 `sensor-data/position-traces/2026-12-08/` 的成功 result 座標，使用正式全棟圖資與 geometry。已比對原始一樓 157 個節點、159 條邊、座標系統和 SVG（除整合版本及相對 Graph 路徑標記外一致）；每筆原始版本輸入皆被拒絕，僅在測試內轉接 `map_version` 後執行搜尋。CSV 無 confidence，測試以 0 作占位，不作為定位準確度判定。

結果：10 筆 `DIRECT`，均可規劃至 A129；第 02 筆 `453be76d`，(866.0000000000001, 322.0) 回傳 `NO_SAFE_MATCH`。該點非常接近 A、B 棟連接走廊西側邊界 x=866.4，尚未確認現場位置。0 筆 `INVALID_AREA`、0 筆對所有一樓目的地皆無路線。沒有實際紀錄觸發 `ROOM_DOOR`，該功能由人工案例驗證。11 筆是模型歷史輸出，不是實測真值，也不代表 90.91% 定位準確率。

## 4. 手動選點發現的限制

以下均為互動工具在本機實際選點的紀錄；保留精確座標供後續重現，不宣稱本次已修正。

| 樓層 | X | Z | 目前結果／原因 |
| --- | ---: | ---: | --- |
| 1F | 577.382446 | 176.398956 | `DIRECT` → F1-C-024，142.528 SVG-unit；WC 角落，近處直線受阻，未限制最遠匹配距離 |
| 1F | 577.287231 | 176.771011 | `NO_SAFE_MATCH`；WC 未具房間 ID，與上一點僅相距約 0.384 SVG-unit |
| 1F | 604.303040 | 165.533493 | `NO_SAFE_MATCH`；清潔間無房間 ID／對應門口節點 |
| 1F | 604.998169 | 115.830772 | `NO_SAFE_MATCH`；男廁未建立房間及門口關聯 |
| 1F | 951.487183 | 173.010513 | `INVALID_AREA`；北側入口門扇外側，未納入大廳通行區 |
| 1F | 954.836304 | 176.261780 | 同上；大廳邊界 z=177.14667 |
| 2F | 851.393433 | 537.924500 | `DIRECT` → F2-STAIR-B-WEST，19.324 SVG-unit；樓梯內部分隔不屬於 walls，是否可跨越待現勘 |
| 2F | 898.485779 | 371.031158 | `INVALID_AREA`；連接走廊定義到 x=895.84，外側牆至 x=905.68，中間 9.84 SVG-unit 未定義，待地圖組核對 |

### 跨組交接與後續

- **地圖組：**目前 SVG 統計有 141 個房間 ID 區域，其中 140 個可查得同房間的門口標記及同名 door 節點資料，3F A302 例外。另有 49 個無房間 ID 的 `space-*` 區域（1F/2F/3F/4F/RF：18/9/11/9/2）。這只是結構統計，未逐一驗證門口座標及所有房間位置，不能視為覆蓋率。請確認必要的室內區域、門口關聯、Graph 節點及邊，並核對 2F 走廊白區及樓梯障礙；正式跨樓層連接仍由地圖組確認。部分很近的走廊節點為短垂直投影邊，非本次錯誤，可視需要簡化。
- **定位／UI 組：**定位 `2026-12-05-eng5-node-dedup-draft1` 與全棟 Graph `2026-12-05-eng5-building-integration-draft1` 不同。雖已核對一樓座標相容，正式轉接仍需協調，不能直接移除版本檢查。PR #27 已合併任意座標匹配；UI 呼叫時須載入 geometry。現有 DebugReplayRouting 有測試用版本轉接，正式 Locate 按鈕尚未將座標送入路徑搜尋。建議 UI 接入 `findRouteDetailed()` 及錯誤提示；正式實機測試未完成。
- **路徑組：**直接匹配目前沒有最大距離限制，未提供任意局部折線繞行或 Graph 邊投影。下一階段評估可通行區內的局部繞行及較合理的匹配策略；不應用全域最近門口或允許穿牆掩蓋未建模的區域。門口外側若要允許導航，需另外定義入口範圍。

## 5. 重現方式

在 repo 根目錄執行（需要 Python、JDK、kotlinc、Node，並設定 PATH；Android 另需 SDK）：

```powershell
python tools/routing/run_position_matching_checks.py
python tools/routing/check_position_traces.py
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

只執行人工測試可加 `--synthetic-only`。定位紀錄工具為目前版本的診斷工具，遇到來源版本、圖資或筆數改變會要求重新核對，不會自動放寬版本限制。跨層工具也針對目前尚無正式跨層邊的草稿；正式跨層圖資更新後應調整相應預期，不可視更新為演算法故障。

互動選點工具（五層、縮放、細十字標記、座標輸入、歷史紀錄）：

```powershell
python tools/routing/route_matching_lab.py
```

開啟 `http://127.0.0.1:8765/`，選擇樓層並輸入上表座標。藍色線僅表示匹配關係，不代表已計算房間內行走路徑。Ctrl+C 關閉。所有工具均使用暫存目錄編譯目前 Kotlin，讀取正式圖資，不變更正式 Graph、SVG 或 assembly。整理版保留原先已在 Windows 執行過的測試內容，移除對舊 PR 合併／補丁工具的依賴；整理後的兩項測試已由本人從正式路徑重跑，結果一致。移除舊合併依賴後，需再執行下列回歸測試；本文件上方數據為清理前的已完成測試紀錄。

### 審查清理後的回歸測試

```powershell
python tools/routing/run_core_checks.py
python tools/routing/run_milestone2_checks.py --floors 1 2 3 4 5
python tools/routing/run_position_matching_checks.py
python tools/routing/check_position_traces.py
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

舊核心測試維持一樓所有起點／目的地比對，但使用全棟 Graph；第二階段測試改為直接使用全棟交付包，保留矩形幾何、跨層模式、路徑驗證及獨立 Dijkstra 比對。已由地圖組負責的獨立樓層合併及設施配對檢查不再於路徑組重複實作。既有歷史報告與終端紀錄不回寫。
