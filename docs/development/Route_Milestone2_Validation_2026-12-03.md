# 路徑組 V0.1 — 第二階段本機驗證（2026-12-03）

- 執行者：本人（Windows PowerShell 5.1）；ChatGPT 協助實作、測試工具及整理文件。
- 測試版本：[1040640](https://github.com/lin09140914/Campus-Indoor-Navigation-System-Project/commit/104064000676a1471db4a1607a2a3e0a49a5d7ec)，分支 `feature/route/milestone2-map-matching` 的下載版本；verifier 已比對 LF-normalized Kotlin 來源與預編譯 JAR manifest。
- 圖資：`2026-12-02-eng5-origin-draft2`，`eng5_LOCAL_PENDING`，SVG 單位。圖資 SHA-256 見 verifier 紀錄。verifier 使用 Java 25.0.3；Gradle 9.5.0。未另確認 Gradle 實際 JVM 或三次執行的完整 repository 雜湊。
- 本頁及下列 transcript 依本人提供的終端輸出整理；移除本機路徑，不宣稱是原始 log 檔案或獨立重跑。

## 結果

| 測試 | 結果 |
| --- | --- |
| 自建圖 A*/Dijkstra | 147/147 PASS |
| 1F 原有精確節點回歸（157×54×3） | 25,434/25,434 PASS |
| 第二階段具名測試 | 36/36 PASS |
| 獨立矩形幾何 oracle（含於上述具名測試） | 625/625 PASS（574 匹配、51 拒絕） |
| 三層選定圖資測試 | PASS，392 節點、399 邊、0 碰牆邊 |
| JSON 端到端回歸 | PASS，32 秒，2 項工作 |
| Android APK 編譯 | PASS，51 秒，36 項工作 |

證據：[Windows verifier transcript](route-validation/2026-12-03/windows-verifier-transcript.txt)、[JSON transcript](route-validation/2026-12-03/windows-json-transcript.txt)、[Android build transcript](route-validation/2026-12-03/windows-android-build-transcript.txt)。AI 環境先前的重跑不重複計數。

## 實際圖資與診斷

| 樓層 | 節點 | 邊 | 目的地 |
| --- | ---: | ---: | ---: |
| 1F | 157 | 159 | 54 |
| 2F | 116 | 119 | 38 |
| 3F | 119 | 121 | 40 |
| 合計 | 392 | 399 | 132 |

第二階段圖資測試以每層一個目的地及三種模式驗證所有精確起點，再對每個節點偏移 (+0.1,+0.1) 進行診斷；另測各樓層間無連接的情況。紀錄的 1,520 可達比對、18 預期不可達、36 重疊座標拒絕，以及 380 匹配、12 無匹配，並非互斥的單一統計母體。18 筆預期不可達包含跨層無連線測試；380/392 只是偏移取樣匹配比例，不代表定位準確率。2F、3F 各三組重疊座標（C-004/STAIR-A-WEST、C-008/EXIT-B-E、C-010/EXIT-B-S）依規則拒絕精確座標不唯一的輸入。

JSON 回歸測試以既有 `RouteJsonCheck.kt` 讀取 1F 草稿，使用已知節點的模擬定位，不是感測器實測。預期與實際結果：`ENTRANCE-A-W` → `A118`，12 節點、成本 299.2666337835625 SVG 單位、floors=[1]、transitions=[]，PASS。此測試未載入 geometry，驗證的是既有 JSON 資料契約及精確節點回歸，不等同新版任意座標 JSON 整合驗收。

## 限制

- 跨樓層搜尋、stairs/elev 模式以自建跨層圖驗證；實際三層草稿無正式跨層連接，比例及樓高未確認。
- 真實圖資非節點取樣缺乏獨立位置真值，不能據此宣稱所有位置匹配正確；凹入區域、定位誤差校正暫不實作。
- APK 編譯成功（stripDebugDebugSymbols 的原生函式庫警告未阻止建置），未安裝或執行實機；Android runtime SVG 解析、定位、UI、3D 串接尚待驗證。
- 本機三層驗證使用 verifier 的 TSV 投影；JSON smoke test 另透過正式 RouteJson 讀取原始 JSON。
