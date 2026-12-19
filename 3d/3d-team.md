# 3D 組 V0.1 開發進度表

## 1. 建議開發進度

| 截止日期（2026 年） | 交付項目 | 最低完成要求 |
| --- | --- | --- |
| 11/29 | 單樓層 3D 地圖 | 使用地圖組 SVG 完成 `renderMap()` 初版，能在 Android WebView 顯示單層地圖並旋轉視角。 |
| 12/04 | 路線顯示與多樓層支援 | 完成 `renderRoute()`，讓路線疊加地圖，並支援 UI 指定樓層顯示對應地圖與路徑。 |
| 12/11 | V0.1 最終成果 | 完成 UI 整合、渲染異常處理及地圖／路線正確性測試。 |

## 2. 各階段驗收標準

| 階段 | 驗收標準 |
| --- | --- |
| 11/29 | 單層地圖的空間結構與原始 SVG 一致；可 360 度旋轉，且 `renderMap()` 結果可由 UI 顯示。 |
| 12/04 | 多樓層資料可依樓層切換；同層與跨層 Route 在正確樓層、座標位置呈現；更新路線不破壞既有地圖。 |
| 12/11 | 以實際 SVG、Graph 與 Route 測試渲染結果，記錄預期與實際畫面、偏移及異常；無效或版本不符的資料能回報錯誤。 |

## 3. 需要實作的功能

- 使用 Three.js 實作 `renderMap()`，依統一 SVG 與樓層資料建立可旋轉的單層／多層場景。
- 實作 `renderRoute()`，將 Route 正確疊加在場景中，並清除舊路線。
- 支援由 UI 指定顯示樓層，保持地圖、路徑與共通座標一致。
- 提供 Android WebView 可使用的渲染介面與錯誤狀態。

## 4. 11/29 單樓層驗收紀錄

2026/11/26 於 Android 17（API 37）模擬器通過驗收。測試使用本工作區建置的 debug APK、Android System WebView 145.0.7632.218 與工程五館一樓 SVG 草稿。

| 驗收項目 | 實測結果 |
| --- | --- |
| Android UI 顯示模型 | 原生 Activity 在本機頁面就緒後呼叫 `renderMap()`，WebView 成功繪出 1F。重複呼叫後仍只有一個模型畫布。 |
| 360° 水平旋轉 | 透過 Android 觸控輸入連續單指滑動，從畫面座標軸累計方位角。兩次分別量得 364.16° 和 388.48°。 |
| 俯視圖與 SVG 一致 | 204 段牆、59 個空間、8 個走廊區塊、4 個樓梯區及 2 個電梯區的平面邊界通過比對。84 組門的構件均有對應，門扇端點誤差均在 0.1 SVG 單位以內。 |
| 錯誤回報 | 不相符的樓層資料回傳 `MAP_MISMATCH`，再載入正確資料後成功顯示。 |

[立體畫面](android/acceptance/android-3d.png) · [俯視畫面](android/acceptance/android-top.png) · [原始圖面](android/acceptance/android-svg.png) · [可重跑的裝置驗收](android/verify-webview.mjs)

### 11/27 UI 組 WebView 精簡模式與 SVG 路徑切換

Android 17（API 37）模擬器以同一份 `viewer.html` 讀取工程五館 1F 與 A118 一樓教室範例。WebView 只顯示模型與座標軸。往返切圖沿用原畫布，連續選圖以最後一次為準。讀取不存在的 SVG 會回報 `SVG_LOAD_FAILED`，之後可正常載回 1F。

1F 以 11 次單指滑動累計旋轉 393.96°。204 段牆、59 個空間、8 個走廊區塊、84 組門、4 個樓梯區及 2 個電梯區的俯視比對通過。本次樓層驗收範圍為 1F。 [精簡模式立體畫面](android/acceptance/minimal-3d.png) · [精簡模式俯視畫面](android/acceptance/minimal-top.png)

## 5. 12/04 路線疊加驗收（本次範圍為 1F）

主 App 以工程五館 1F 的西側入口 `ENTRANCE-A-W` 作為示範起點，使用路徑組的 `RoutePlanner.findRoute()` 計算目前目的地與通行模式的 Route，再由 `renderRoute(route, graph, scene, {active_floor: 1})` 疊加。定位與公尺比例待整合，目前圖資使用 `eng5_LOCAL_PENDING` 的 SVG 單位。

| 項目 | 結果 |
| --- | --- |
| 主 App（Android 17 / API 37） | 選擇 A125，將地圖放大到 130%，切換電梯模式後改選 A118。舊路線已替換，縮放維持 130%；清除後確認仍為同一場景、畫布與 1F 牆體。 |
| 幾何比對 | 西側入口到 A118 的 12 個節點形成 11 段路線。逐段比對 Three.js 路線兩端與原始 1F Graph 節點，全部通過。 |
| 路線生命週期 | 可替換路線、以單一節點標示起終點重合，以及用 null 清除路線。清除後底圖仍在。 |
| 錯誤回報 | 驗證版本、座標系統與單位、節點、邊、權重及樓層。指定其他樓層回傳 FLOOR_NOT_LOADED，使用已失效的場景回傳 INVALID_SCENE。 |

本次依需求驗收一樓。跨樓層導航另待圖資與跨層連線就緒。

[幾何驗證](tests/floor1-route.mjs) · [主 App 驗收程式](android/verify-main-route.mjs) · [A118 主 App 截圖](android/acceptance/main-route-1f.png)

### 2F、3F 桌面建模

依圖面版本 `2026-12-02-eng5-origin-draft2` 建立 [2F 模型](floor-2.glb)（39 個空間、144 段牆、55 組門）與 [3F 模型](floor-3.glb)（43 個空間、155 段牆、54 組門）。兩層各有 3 處樓梯與 2 座電梯。已於桌面比對房間、牆、走廊、樓梯平台、電梯底板的平面邊界及門扇端點，並重新匯入 GLB 核對模型。垂直尺寸沿用 1F 建模的示意值。

### 4F、RF（5F）桌面建模

2026-12-06 依 `2026-12-05-eng5-node-dedup-draft1` 圖面完成 [4F 模型](floor-4.glb) 與 [RF 模型](floor-5.glb)。桌面檢視器逐層核對空間、牆、走廊、樓梯與電梯底板及參考線的平面邊界，並核對 4F 的 129 段與 RF 的 20 段門扇線端點。兩份 GLB 均已重新載入，確認樓層、物件數及踏階幾何。RF 保留東、西兩區及井道參考線，電梯停靠狀態待現勘。模型採原始 SVG 平面座標，各層以本層地板為高度基準，牆、門和踏階高度為示意值。

## 6. 12/11 V0.1 五層導航驗收

驗收日期為 2026/12/06。工程五館五層的 SVG、各層 Floor、Graph、目的地及 GLB 均使用 `2026-12-05-eng5-node-dedup-draft1`。主 App 由來源目錄打包；已以位元組比對 APK 的五份 SVG、十五份 JSON 及共用檢視器。

### 地圖與路線對照

預期俯視邊界與原圖相符，路線起點、轉折與終點落在同樓層的 SVG 錨點上。實際使用 Three.js 幾何比對房間、走廊、牆及設施底板。以各層西側示範起點檢查全部 183 個目的地的「不限」模式，178 個可達，RF 東側 5 個不可達。各可達路線逐段核對兩端；全體最大偏差為 2.274 × 10⁻¹³ SVG 單位。此數值描述渲染與草稿的一致性。圖面邊界允差沿用 0.1 SVG 單位。

| 樓層 | 桌面實際畫面：西側起點到目的地 | 可達／不可達 | 比對邊界數 | 邊界最大偏差（SVG 單位，向上取整） |
| --- | --- | --- | ---: | ---: |
| 1F | [A118](tests/acceptance/route-1f.png) | 54／0 | 279 | 0.046875 |
| 2F | [A211](tests/acceptance/route-2f.png) | 38／0 | 199 | 0.000050 |
| 3F | [A309](tests/acceptance/route-3f.png) | 40／0 | 214 | 0.000050 |
| 4F | [A417](tests/acceptance/route-4f.png) | 43／0 | 218 | 0.000050 |
| RF（5F） | [西側未命名房間](tests/acceptance/route-5f.png) | 3／5 | 47 | 0.000046 |

RF 的 Graph 使用共同原點；轉回 SVG 時水平加 0.24、垂直減 0.24 圖面單位。RF 西區至東側機房的預期結果為無路線，實際已清空路線。以東區起點單獨驗證東區機房，可顯示同區路線。

### 異常與復原

| 情境 | 預期 | 實際 |
| --- | --- | --- |
| SVG 路徑不存在、內容無效、指定版本不符 | 回報可辨識的原因 | 分別取得 `SVG_LOAD_FAILED`、`INVALID_SVG`、`MAP_MISMATCH` |
| 快速依序請求 1F、4F | 顯示最後所選樓層 | 第一個請求收到 `SUPERSEDED`，最後為 4F，畫布數為 1 |
| 使用已換樓的舊場景 | 拒絕在舊樓層繪圖 | `INVALID_SCENE` |
| Route 節點缺失或座標不符、缺邊、總權重錯誤 | 拒絕不相容路線 | `INVALID_NODE`、`INVALID_EDGE`、`INVALID_ROUTE` |
| 單節點、換線、清除 | 正確替換標記，保留底圖 | 1F 回歸案例通過 |

可在團隊專案根目錄執行 `node 3d/tests/five-floor-routes.mjs` 及 `node 3d/tests/floor1-route.mjs data/drafts/floor-1/graph.json`。[五層路線測試](tests/five-floor-routes.mjs)

### Android 主 App 驗收

Android API 37 模擬器、Android System WebView 145.0.7632.218。實際安裝主 App 的 debug APK，從原生樓層與目的地選單操作，由 Kotlin 路徑規劃器產生 Route，再核對 WebView 內實際標記。

| 操作 | 預期與實際結果 |
| --- | --- |
| 1F 西側入口 → A125 → 電梯模式 → A118 → 清除 | 目的地與路線依序替換，130% 縮放保留；清除後保留同一底圖與畫布。[1F 畫面](android/acceptance/main-route-1f.png) |
| 依序選 2F A211、3F A309、4F A417、RF 西側未命名房間 | 每次選樓先清除舊線；四個目的地的實際標記中心與各自 SVG 錨點偏差皆為 0 SVG 單位。[4F 畫面](android/acceptance/main-route-4f.png) · [RF 畫面](android/acceptance/main-route-5f.png) |
| RF 西側起點選東側電梯機房 | 已確認原生 UI 出現兩區間無可達路線的提示，路線圖層清空。[無路線畫面](android/acceptance/main-rf-unreachable.png) |
| WebView 請求缺失 SVG，將錯誤傳回原生介面 | 收到 `SVG_LOAD_FAILED`；按「重試」後重新載入 RF，再切回 1F 成功。 |

重跑主 App 驗收可在已安裝測試 APK 的模擬器執行 [Android 驗收程式](android/verify-main-route.mjs)。從團隊專案根目錄執行 `node 3d/android/verify-main-route.mjs <裝置序號> <adb路徑>`。

工程五館各層草稿 Graph 目前僅含同層邊，電梯能否停靠屋頂仍待現勘。實際跨層路線、樓梯與電梯配對及公尺精度列為待外部資料驗收；示範起點是明示的固定節點。

## 12/08 PR #32 複驗

主 App 採用地圖組 PR #30 的整合版 `2026-12-05-eng5-building-integration-draft1`。Gradle 從 `app/src/main/assets/navigation/` 打包；更新步驟與 APK 比對指令見 [README](README.md)。12/06 表格保留當日分層草稿的驗收紀錄。

| 測項 | 本次結果 |
| --- | --- |
| 正式 APK | Debug APK 內的檢視器與 11 份整合包檔案逐位元組比對通過，包括五張 SVG、Graph、Destination、Floor 和 NodeMapping。 |
| 同層顯示 | 從各層西側示範起點測試 183 個目的地。178 個可達；RF 東側 5 個從西區無路線。線段、端點與 NodeMapping 的 SVG 錨點對位通過。 |
| 正式跨層查詢 | 主 App 路徑規劃器以不限、樓梯與電梯模式查詢 1F → 4F、4F → 1F 和 4F → RF，均回傳無路線。 |
| 本機假設資料 | 在 repo 外以獨立版本重建測試包。主 App 的 Kotlin 規劃器從 1F 西側入口至 4F A417，樓梯、電梯各回傳三次轉層。桌面瀏覽器執行打包版 Three.js 檢視器，依序切換 1 → 2 → 3 → 4 → 3 → 2 → 1，確認轉層標記與起終點恢復。本次未重跑 Android 裝置操作。 |

重跑正式圖資的 Node 測試可執行 `node 3d/tests/building-routes.mjs`。本機測試時另複製專案至 repo 外的目錄，為測試用 assembly 設定獨立版本並使用地圖組建置程式產出 bundle，再將其路徑作為此測試的唯一參數。測試檔保留在本機。
