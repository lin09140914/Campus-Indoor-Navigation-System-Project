# 工程五館全棟 Graph 整合流程

2026-12-05 依組長指示優先準備功能整合，尺寸、實際比例、牆厚、樓層高度與原點轉換都維持現有設定。未收到同座及通行確認前，不啟用實際跨層邊；RF 保留既有禁止接入狀態。

## 本次可獨立完成的工作

新流程將 1F～RF 單層草稿合成一個 Graph，同步 Floor、Destination、Mapping 與 SVG 交付版本。現況有 540 個節點、550 條單層 Edge、183 個 Location；所有原房間、設施與出口 ID 保留，Mapping 一對一覆蓋 540 個節點。

人工設定在 [assembly.json](../../data/drafts/building/assembly.json)，產物固定放在 [bundle](../../data/drafts/building/bundle/graph.json)。來源單層資料一律唯讀；產物不是正式根目錄圖資，不自動覆蓋 APP／3D 圖資副本。

各層共用的來源批次版本及來源雜湊記入 manifest；整合包使用獨立 `map_version`。包內 SVG 只改根版本及 `nav-anchors` 的 Graph 相對路徑，全部幾何保持不變。因此包內 SVG、Graph、Mapping、Destination 與 Floor 的版本一致，原稿仍保留原版本。

每層保留自己的 `draft_transform`／`svg_transform`，RF 的 `(0.24,-0.24)` 草稿原點不套用到其他樓層。全棟 Graph 的 x/z 已在來源草稿的共同水平座標中，不能再轉換一次。高度與比例仍為原值／`null`；這輪不進行尺寸校正。

## 金昊可分批回報的配對資料

目前整理五類設施在 1F→2F、2F→3F、3F→4F 的 **15 組候選**：A 棟東側甲梯、A 棟西側乙梯外側平台、B 棟西側丙梯、A 棟東側電梯、A 棟西側電梯。名稱與相近座標只用來整理待辦，不代表實體同座已確認。1F 西南側附屬樓梯未推定對應其他層。

每組配對有下列欄位：

| 欄位 | 填寫方式 |
|---|---|
| `id`、`a`、`b`、`kind` | 配對識別碼、兩端既有 Node ID、`stair` 或 `elev` |
| `status` | `pending` 待確認、`confirmed` 可接線、`blocked` 封鎖 |
| `shaft_id` | 現場確認後給同一座實體設施固定 ID；不同樓層同座使用同一 ID |
| `same_shaft_confirmed` | 是否確認兩端確為同座，不可只靠圖面推定 |
| `access_confirmed` | 是否確認兩端入口及路線實際可通行；外側平台不等於梯間入口 |
| `reviewed_by`、`reviewed_at`、`evidence` | 確認人、有效日期時間、照片編號／現勘紀錄引用 |
| `w`、`weight_basis` | 與路徑組確認的測試成本及依據；目前單位為 SVG 圖面測試單位 |
| `note` | 待確認、門禁或封鎖原因 |

收到一組確認就可只更新該組，其餘保持 `pending`。啟用時須同時具備 `status=confirmed`、兩個確認旗標、設施 ID、確認人／時間／證據及有效成本。產生器拒絕未確認配對夾帶成本、缺少證據、錯誤設施類型、重複配對、同一接點被配到不同設施或任意跳層的樓梯連線。電梯可在確認後依實際停靠層配對，不因圖面高度自行假設。

## 成本與 RF 規則

原單層 Edge 權重保持不變。新增跨層成本必須有限且大於零，並至少等於兩端 XZ 直線距離，確保現有 A* 啟發函式不高估成本。**不提供預設真實建築的跨層成本**，不把未知樓高設成 0，也不把圖面單位冒稱等效公尺。路徑組確認測試成本規則後，逐筆填入並註明測試用途。

RF 有三組 4F→RF 樓梯候選列為 `blocked`；RF 電梯沒有確認入口或既有節點，不補造端點。RF `vertical_access` 原封保留；即使有人把某組改成 `confirmed`，產生器與驗證仍會拒絕。RF 西、東兩區也沒有未確認的橫向通道。

目前已啟用跨層邊為 **0**，整合包仍有六個連通區。因此現在跨樓層查詢應回傳無路線；`structure=pass` 只代表合併與對應正確，不代表現場已可跨層導航。

## 檢查與測試

```sh
node tools/build-building-graph.mjs
node tools/build-building-graph.mjs --check
python tools/validate-building-graph.py
node --test tools/build-building-graph.test.mjs
```

Node 產生器檢查所有來源版本／雜湊、節點唯一性、合法權重、跨層設施與確認資料、RF 封鎖、Mapping／Destination 引用及各層錨點投影。`--check` 亦逐一比對所有生成檔，包括 SVG 與報告。

獨立 Python 驗證重新解析 XML，將整合包逐層與原稿比對，確認除了交付版本與 Graph 路徑外內容完全相同，並核對原座標、原轉換、高度、來源雜湊、錨點及所有連線是否確實來自單層資料或已確認配對。現有單層 SVG／Graph 檢查繼續執行。

新增回歸測試包含：真實資料未確認不接線；單一樓梯／電梯配對可分批啟用；三種模式的可達性；缺證據／錯權重／錯配對與 RF 接入會失敗；原尺寸與資料不變；Route 欄位、途經樓層及每次跨層 `transitions` 正確。

配對或成本設定變更時須遞增整合 `map_version`；另有回歸測試確認版本防護會拒絕以舊版本覆寫新設定。來源版本與原始 SVG 保持不變，包內副本自動同步新的交付版本。

正向跨層測試只在測試記憶體內建立**合成確認紀錄及成本**，比較 1F～4F 全部 175 個目的地的 30,625 組起終點與獨立 Dijkstra 結果；另測 `stair`／`elev` 模式及 RF 不可達。這些假設不寫入 assembly 或交付 Graph，不能當作現勘證據。

報告另提供三種模式的樓層代表點矩陣；它是抽查，不代表 RF 全層內部連通。RF 兩區分離另由回歸測試檢查。

## 交給路徑組時的限制

目前 Android `RoutePlanner.findRoute` 即使開啟 `allowDraftSvgUnits`，仍要求所有節點位於 1F，因此會拒絕此多樓層圖面單位草稿。路徑組需明確增加多樓層整合測試支援；地圖組不修改正式 `findRoute` API、演算法或 APP 預設圖資，也不改 `unit` 繞過限制。

可先交付此包的 Graph、Destination、Mapping、Floor 與來源 manifest，請路徑組保留版本／座標一致性、唯一位置匹配、三模式及 RF 限制。地圖組的 `tools/building-route-check.mjs` 只是離線驗證介面，回傳標準 Route 欄位，並非替代路徑組的正式實作。

在金昊確認配對前，已可測試資料載入、單層路徑及跨層無路線；正向跨層功能先透過合成測試驗證。收到確認後可立即分批重建資料，再由路徑組做真正的跨層整合測試。
