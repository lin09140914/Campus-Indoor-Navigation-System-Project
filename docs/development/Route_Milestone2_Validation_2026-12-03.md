# 路徑組 V0.1 — 第二階段測試報告

測試日期：2026-12-03｜測試圖資：工五 1–3F 草稿

> 以上為當時版本的歷史測試報告。12/09 依審查移除舊合併程式後，現行測試改讀全棟交付包；重現方式請見[最新開發說明](Route_Position_Matching_2026-12-09.md)。本報告數據及原始紀錄不回寫。

## 1. 測試結果

本次核心功能、幾何判斷及 A* 路徑正確性測試均已通過。

| 測試項目 | 結果 |
| --- | --- |
| 最近合法節點匹配、穿牆及異常輸入 | 通過 |
| A* 最短路徑（自建圖與 1F 圖資） | 通過 |
| 模擬跨樓層搜尋與移動模式 | 通過 |
| 工五 1–3F 選定圖資檢查 | 通過 |
| 既有 JSON 讀取與輸出回歸 | 通過 |
| Android APK 編譯 | 通過 |

## 2. 發現的問題與尚待驗證事項

- 實際三層草稿尚未提供樓梯／電梯跨層連接，因此跨層功能目前只完成模擬測試。
- 2F、3F 各有三組重疊座標，精確匹配不唯一時會拒絕導航。
- 部分非節點取樣位置無法匹配，目前僅作診斷，尚未逐一確認原因。定位誤差修正及特殊區域的接入尋路留待後續討論。
- JSON 測試驗證原有資料格式與精確節點導航，未涵蓋新版任意座標 JSON 串接。
- APK 已完成編譯，尚未驗證 Android 執行期 SVG 解析、感測器與 UI／3D 實機整合。

## 3. 測試紀錄

以下紀錄由本人在 Windows 執行，ChatGPT 協助實作、測試工具及文件整理。紀錄依終端輸出轉錄，已移除本機路徑。

| 紀錄 | 內容 |
| --- | --- |
| [核心與圖資測試](route-validation/2026-12-03/windows-verifier-transcript.txt) | 功能、幾何判斷及最短路徑比對 |
| [JSON 測試](route-validation/2026-12-03/windows-json-transcript.txt) | 讀取及輸出的完整 Route JSON |
| [Android 編譯](route-validation/2026-12-03/windows-android-build-transcript.txt) | APK 建置結果 |

## 附錄：詳細數據與版本資訊

<details>
<summary>測試數據</summary>

| 測試 | 結果 |
| --- | --- |
| 自建圖 A*／Dijkstra | 147/147 PASS |
| 1F 精確節點回歸（157×54×3） | 25,434/25,434 PASS |
| 第二階段具名測試 | 36/36 PASS |
| 獨立矩形幾何比對（含於上述具名測試） | 625/625 PASS（574 匹配、51 拒絕） |
| 三層選定圖資 | 392 節點、399 邊、0 碰牆邊 |
| JSON 端到端回歸 | PASS，32 秒，2 項工作 |
| Android APK 編譯 | PASS，51 秒，36 項工作 |

| 樓層 | 節點 | 邊 | 目的地 |
| --- | ---: | ---: | ---: |
| 1F | 157 | 159 | 54 |
| 2F | 116 | 119 | 38 |
| 3F | 119 | 121 | 40 |
| 合計 | 392 | 399 | 132 |

三層測試以每層一個目的地及三種模式檢查所有精確起點，並測試跨層無連接的情況。另對每個節點偏移 (+0.1,+0.1) 作診斷。

- 可達比對 1,520 組、預期不可達 18 組（含跨層無連接）、重疊座標拒絕 36 次。
- 非節點診斷：380 匹配、12 無匹配。這些統計不是互斥的單一母體；380/392 不是定位準確率，也沒有獨立位置真值證明所有匹配正確。
- 2F、3F 重疊節點：C-004／STAIR-A-WEST、C-008／EXIT-B-E、C-010／EXIT-B-S。

JSON 測試範例：`ENTRANCE-A-W` → `A118`，12 節點，成本 299.2666337835625 SVG 單位，floors=[1]、transitions=[]，與預期一致。以既有 `RouteJsonCheck.kt` 讀取原始 JSON，使用已知節點模擬定位，未載入 geometry；三層核心測試則使用 verifier 的 TSV 投影。

APK 的 stripDebugDebugSymbols 原生函式庫警告未阻止建置。未安裝或執行實機。

</details>

<details>
<summary>版本、環境及其他驗證證據</summary>

- 測試版本：[1040640](https://github.com/lin09140914/Campus-Indoor-Navigation-System-Project/commit/104064000676a1471db4a1607a2a3e0a49a5d7ec)，分支 `feature/route/milestone2-map-matching` 的下載版本；11 個變更檔案與交付 ZIP 核對一致。verifier 已比對 LF-normalized Kotlin 來源與預編譯 JAR manifest。
- 圖資：`2026-12-02-eng5-origin-draft2`，`eng5_LOCAL_PENDING`，SVG 單位；圖資 SHA-256 見 verifier 紀錄。
- Windows PowerShell 5.1、verifier Java 25.0.3、Gradle 9.5.0。未另確認 Gradle 實際 JVM 或三次執行的完整 repository 雜湊；轉錄紀錄不等同原始 log 或獨立重跑。
- 初始開發基準：master `03360826eab16e15a351518be3edc76a779f5004`；12/03 核對 master `7b1e503d6187d15da14bec300aa25158826cf675`，PR #24 已合併，既有 RoutePlanner.kt／run_core_checks.py blob 仍為 `11ad2bf89c59f59ac92c633d48fa15f42dd6bde4`／`4a9bdeeaaade9844ca3457bf91c44263da3b9aba`。
- AI 環境：[12/02 初版 35 項測試](route-validation/2026-12-02/milestone2-jvm-check.txt)、[12/03 36 項測試及 147 組回歸](route-validation/2026-12-03/milestone2-jvm-check.txt)。獨立矩形比對使用線段裁切；AI 與 Windows 重跑不重複計數。
- 另以 JavaScript 檢查 PR #24 `3ad7e7ab8fc4af9dc5be7ebe83d1edab2f38b988` 三層圖資：392 節點、399 邊、132 目的地、503 牆體輪廓。未發現跨層 ID 重複、邊端點、目的地對應或版本錯誤；節點及邊未碰牆。這不等同完整 Kotlin 或 Android 驗收。

</details>
