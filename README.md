# 開發者指南（Developer Guide）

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

