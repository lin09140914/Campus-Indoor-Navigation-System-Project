# Campus Indoor Navigation System（校園室內導航系統）

An offline Android app that helps a visitor find a room in **Engineering Building 5**. It estimates your position on the first floor from Wi-Fi signals, plans a route across floors (any / stairs only / elevator only), and draws the route on a 3D map. Group 1 (G01).

一個完全離線的 Android App，幫助訪客在工程五館找到房間：用 Wi-Fi 指紋在 1F 定位、規劃跨樓層路線（不限／只走樓梯／只走電梯），並在 3D 地圖上顯示路線。

- Demo video: https://youtu.be/9Fp4NE9GO30
- Test APK (Android 10 or later): https://drive.google.com/file/d/1W3fSRy7xGQdAqZ14FDiaEB6-QmeV4uQV/view?usp=drive_link

## Features

- **Locate** (first floor only): one tap scans nearby Wi-Fi and matches it against 89 reference scans at 22 surveyed positions (weighted k-nearest neighbours, k = 3). On failure the app says why (no permission, Wi-Fi or location off, scan refused, too few known signals).
- **Route planning** on a graph of five floors (540 nodes, 516 edges, 184 destinations, 11 links between floors): A\* search, no route through walls, locked or restricted passages left out, a clear message when no route exists.
- **3D map** (Three.js in a WebView): floor models and the route; floor buttons show each part of a cross-floor route.
- **Demonstration mode**: starts from a fixed public corridor point on the floor the screen shows, for use anywhere.
- Everything is packaged in the APK. No server, no internet.

## Requirements

- JDK 21, Android SDK (compileSdk 37), an Android phone or emulator with Android 10 (API 29) or later.
- Linux, macOS or Windows. Step-by-step setup: [docs/Environment_Setup.en.md](docs/Environment_Setup.en.md).
- Node.js 26.13.1 and Python 3.13 are needed only to run the map-data checks and tests.

## Build and run

```bash
git clone https://github.com/lin09140914/Campus-Indoor-Navigation-System-Project.git
cd Campus-Indoor-Navigation-System-Project
./gradlew :app:assembleDebug          # Windows: .\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or download the test APK above and allow the installation when the phone asks.

Using the app:

1. Open **校園室內導航**. Choose the floor with the top buttons.
2. Press **定位我的位置 Locate me** (only works on the first floor of Engineering Building 5, with Wi-Fi and location on), or choose **示範導航** (demonstration start) to use the app anywhere.
3. Open the destination menu, pick a floor with **到 xF**, choose a room, and choose **不限 / 樓梯 / 電梯** (any / stairs / elevator).
4. The route is drawn in blue. Use the floor buttons to see each part of a cross-floor route.

In demonstration mode the start is on the floor shown on the screen when you choose the destination, so keep the top buttons on **1F** to start from the first floor.

## Tests

```bash
./gradlew :app:testDebugUnitTest :fingerprint-localization:testDebugUnitTest   # app and localization unit tests
node --test tools/*.test.mjs examples/floor1-draft-route.test.mjs               # map data tests (Node.js)
python3 -m unittest discover -s tools -p "test_floor1*.py"                      # map data tests (Python)
python3 tools/validate-building-graph.py                                        # whole-building graph check
```

The exact checks that run on every pull request are in [.github/workflows/master-pr.yml](.github/workflows/master-pr.yml).

## Project layout

| Path | Content |
|---|---|
| `app/` | Android app (Kotlin, Jetpack Compose), route planning, packaged map data |
| `sensor-team/fingerprint-localization/` | Wi-Fi fingerprint localization library |
| `3d/` | Three.js viewer and floor models |
| `data/` | floor plans (SVG), path graph drafts, site surveys and measurements |
| `tools/` | map-data generators, validators and tests |
| `docs/` | architecture, interface contracts, team guides, weekly reports, decision log |

## Team

Group 1 (G01), eleven members in five teams plus integration.

| Member | Team | GitHub | Main work |
|---|---|---|---|
| 林蘇彥 | Integration | [lin09140914](https://github.com/lin09140914) | architecture and interface specifications, CI checks, contribution rules, fingerprint localization as an Android library in the app (#31), integration testing, demo and final report |
| 王立勳 | Integration | [slps101023](https://github.com/slps101023) | development environment and schedules, data specification, pull-request review, three-floor integration and floor switching (#28), position trace replay (#35), integrated navigation across floors (#41) |
| 陳泳銓 | Map data | [Billcyc](https://github.com/Billcyc) | layered SVG floor plans and path graphs for 1F to RF (#13, #24, #26), whole-building graph (#30), field measurement records (#39), site confirmations (#40) |
| 陳柏叡 | Map data | — | map data team: floor plans and graph data |
| 金昊 | Map data | — | map data team: site-visit drawings of stairs, elevators and access status (applied in #40) |
| 蔡博硯 | Localization | [jackbest814](https://github.com/jackbest814) | sensor data collection and fingerprint data (#29, #33), localization accuracy work (#43, open) |
| 呂翊銘 | Localization | — | localization team: Wi-Fi survey and fingerprint data |
| 林育睿 | Route planning | [rayray951210-a11y](https://github.com/rayray951210-a11y) | A\* search (#17), map matching and multi-floor routing (#27, #37), geometric matching (#42, open) |
| 蔡宇修 | 3D | [tsaimatthew2022-oss](https://github.com/tsaimatthew2022-oss) | Three.js map rendering and route display (#21, #25, #32) |
| 德萬什 | User interface | [Devyansh630](https://github.com/Devyansh630) | destination and mode screen (#20, #22), 3D map in the main app (#23), Locate button (#36), start from the located position (#38) |
| 古普塔 | User interface | — | user interface team |

Pull requests are squash-merged, so each appears on `master` as one commit by its author, and the pull-request history shows who changed what. Work reaches `master` through reviewed pull requests ([CONTRIBUTING.md](CONTRIBUTING.md)).

## Known limits

Positioning works on the first floor only; there is no live tracking; the map is in drawing units, not metres; doors with opening hours are treated as closed; the roof is not connected. At six first-floor doors the median positioning error was about 2 m near the survey points and 10 to 23 m on the west side of building A, where there are no survey points (one phone, 17 December 2026).

---

## 開發者指南（Developer Guide）

**繁體中文** | [English](README.en.md)

所有參與本專案的開發者，在開始實作前，請先閱讀團隊規範、系統架構及所屬組別的開發規格。

## 1. 團隊協作規範

- [CONTRIBUTING.md](./CONTRIBUTING.md) — Git Branch、Pull Request、Code Review、測試及跨組協作規範。

所有開發者都必須遵守此文件。

## 2. 系統架構與技術棧

- [System Architecture](./docs/architecture/System_Architecture.md) — 系統架構、五組模組關係與 Android／Three.js 整合方式。
- [Technology Stack](./docs/architecture/Technology_Stack.md) — 開發語言、框架、依賴套件與版本規範。
- [開發環境安裝與建置指南](./docs/Environment_Setup.md) — Linux、macOS、Windows 的 JDK／Android SDK 安裝與路徑設定，以及 Gradle 建置和依賴更新流程。

請依照統一技術棧進行開發，不得自行變更影響其他組別的共用依賴。

## 3. 各組開發規格

請閱讀所屬組別的開發規格：

| 組別 | 開發規格 | V0.1 進度表 |
|---|---|---|
| 地圖組 | [Map Team](./docs/development/Map_Team_Development.md) | [地圖組進度表](./docs/planning/v0.1/milestones/map-team.md) |
| 定位組 | [Localization Team](./docs/development/Localization_Team_Development.md) | [定位組進度表](./docs/planning/v0.1/milestones/localization-team.md) |
| 路徑組 | [Route Team](./docs/development/Route_Team_Development.md) | [路徑組進度表](./docs/planning/v0.1/milestones/route-team.md) |
| 3D 組 | [3D Team](./docs/development/3D_Team_Development.md) | [3D 組進度表](./docs/planning/v0.1/milestones/3d-team.md) |
| UI 組 | [UI Team](./docs/development/UI_Team_Development.md) | [UI 組進度表](./docs/planning/v0.1/milestones/ui-team.md) |

各組可自行決定內部實作方式，但必須符合所屬開發規格及跨組介面契約。

## 4. 跨組共用規格

涉及其他組別的資料或函式時，必須參考：

- [Data Specification](./docs/interfaces/schemas/Data_Specification.md) — 八項統一資料格式。
- [Function Interface](./docs/interfaces/functions/function.md) — 跨組 Function 的 Input、Output 及使用條件。

跨組介面不得由單一組別擅自修改。

## 5. 開發流程

1. 閱讀本專案的團隊規範及技術棧。
2. 閱讀所屬組別的開發規格。
3. 確認需要使用的跨組資料與 Function。
4. 從開發分支進行實作。
5. 完成功能後執行基本測試。
6. 建立 Pull Request 至 `master`。
7. 通過必要檢查及至少一位非作者 Reviewer 批准後，才能合併。

涉及統一資料規格、跨組 Function 或技術棧的修改，必須先與受影響組別協調。

## 6. 1F 分層圖資與離線檢查草稿

1F SVG 已依 V1.1 契約分類，牆體為封閉輪廓，門與文字獨立，並附上對應的導航草稿。
目前有 41 個房間、7 個入口及 6 個樓梯／電梯候選接點，共 157 個節點與 159 條邊；實際尺寸依使用者安排延後量測，距離維持 SVG 圖面單位。設施進出動線與跨層同座關係仍待確認，未加入跨層邊。

- [SVG 物件與圖層說明](data/svg/README.md)
- [導航草稿、重建方式與待確認事項](data/drafts/floor-1/README.md)
- [草稿／正式交付分開列出的檢查報告](data/drafts/floor-1/validation-report.json)

離線預覽：在專案根目錄執行 `python -m http.server 8080 --bind 127.0.0.1`，
開啟 <http://127.0.0.1:8080/examples/floor1-graph-draft.html>。
此工具使用 Python／Node 標準函式庫與獨立的預覽用 A*，不新增 npm 套件，也不屬於 Android 路徑組的正式 API。

草稿檢查通過不代表已完成正式世界座標整合、實測或 APK 驗收。

## 7. 2F 分層圖資與導航草稿

2F 已依原始向量圖建立分層 SVG，以及對應的 30 間房間、3 個對外門與 5 個設施候選接點，共 116 個節點、119 條邊。實際比例與共用原點仍待確認，未建立跨層連線。

- [2F 資料、重建命令與限制](data/drafts/floor-2/README.md)
- [2F 草稿檢查報告](data/drafts/floor-2/validation-report.json)
- 離線服務啟動後，開啟 `examples/floor2-graph-draft.html` 預覽。

## 8. 3F 分層圖資與導航草稿

3F 已依圖號 29-4 建立分層 SVG 與 119 節點、121 條邊的導航草稿。A306-1 暫與 A306 共用節點；A302 入口未確認，保留圖面但未納入路網。A304 經機房前室的動線與設施接入仍待現場確認。

- [3F 資料、重建命令與限制](data/drafts/floor-3/README.md)
- [3F 草稿檢查報告](data/drafts/floor-3/validation-report.json)
- 離線服務啟動後，開啟 `examples/floor3-graph-draft.html` 預覽。

## 9. 工程五館共同原點與對齊控制點

三層使用 `2026-12-02-eng5-origin-draft2` 批次。依 master PR #15，正式原點是 1F viewBox 左上角 O；A129 牆角保留為對齊控制點 R，不是世界原點。1F 地坪定義為高度 0，比例與 2F／3F 高度仍待測。詳見[座標登記說明](docs/maps/eng5-coordinate-reference.md)。

