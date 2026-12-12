# 工程五館現場確認：金昊 12/04、12/11 回報

[findings.json](findings.json) 逐項轉錄使用者提供的 1F、2F、3F、4F、RF 五張註記圖，共 **66 項**。底圖為 `master ba3599c`。保留各圖的 R／E／D／G／S／X／C 編號，區分「確認、有條件、上鎖／非一般通行、現場無法確認、未回報」。原始附件未存入倉庫；本紀錄不提供新的測量座標或實測尺寸。

## 已套用的導航設定

| 設施 | 已啟用的跨層配對 | 仍保留的限制 |
|---|---|---|
| 甲梯，A 棟東側 | 1→2、2→3、3→4 | RF 只到小梯廳，4→RF 不啟用 |
| 乙梯，A 棟西側 | 1→2、2→3、3→4 | 各層同座、入口同位置；RF 不啟用 |
| 丙梯，B 棟西側 | 1→2、2→3 | 4F、RF 未回報，不推定 3→4 |
| 東電梯 | 1→2、2→3、3→4 | 只停 1～4F，無 B、不到 RF |
| 西貨梯 | 無 | 停 B、1～4F，不到 RF；一般乘客權限未確認。B1 無圖資，不新增節點 |

共 **11 條跨層測試邊**。使用者同意每跨一層暫用 `max(100, 兩端水平距離)` SVG 單位；目前每組都為 100。這是功能測試成本，不能解讀為實測距離、樓高、公尺、時間或最短實際路線。尺寸、比例、原點、旋轉與高度設定維持原值。

## 公開路網與門禁

各單層 Graph 與全棟 bundle 使用 `conservative_public`：保留節點、房間、門與錨點，但移除上鎖、非一般通行、權限待確認及未回報出入口的通行邊。被移除的邊及原因保存在 `graph.site_access.excluded_edges`。被限制的目的地保留 `public_navigation=false`，供介面顯示狀態；不能把保留節點誤認為可到達。

1F G1～G2 間僅回報 08:00～17:00 開放；G2 以西只標「夜間禁止進出」，沒有精確夜間定義。**靜態 Graph 封鎖兩道閘門及限時西北入口**，不推定全天開放，也不自行設定 G2 的開放時間。若要提供白天路線，需由路徑組加入時段／權限判定，再採用獨立的通行設定。

1F 西側、西南側入口及戶外附屬梯上鎖；B103 為教職員室且未進入。A119 南側僅由外部推定經 A120 進入，未當作已核實公開通行。A124／A124-1 確認同室，保留原北門並新增房號別名，南門不加入可通行路網。A119、A114 的重複標號仍保留各自的 `TEMP-*` 穩定 ID，現勘沒有提供唯一正式代碼。

3F A306／A306-1 確認同室、共用節點；A302、A304 及機房前室為非一般通行。A302 的西側入口位置文字已收錄，但沒有由截圖估算新入口座標。4F A414 東側小隔間確認為儲物走道，不臆造新房號或入口。

RF 西側房間名稱更新為「智慧營建研究中心」，一般通行權限仍待確認。東側梯廳 X1 門打不開，路網在該門前中斷，不沿屋頂通道接到 B 棟。兩側屋頂門上鎖／禁止開啟且連動警報，東、西區不得串通。`elevator_reachability=not_served`；`cross_floor_enabled=false`，RF 全部跨層配對仍封鎖。

## 修改與檢查

人工來源：`findings.json`、各層 `annotations.json.siteSurvey` 及 `data/drafts/building/assembly.json`。修改現勘規則後重建各層與全棟 bundle，不直接編輯生成的 Graph。SVG 的實體幾何保持原值，只更新用途文字、現勘屬性、版本及錨點屬性。APP 與 3D 執行副本留待審查後由各組採用。

```sh
node tools/build-floor1-graph.mjs --sync-anchors
node tools/build-floor2-graph.mjs --sync-anchors
node tools/build-floor3-graph.mjs --sync-anchors
node tools/build-floor4-graph.mjs --sync-anchors
node tools/build-floor5-graph.mjs --sync-anchors
node tools/build-building-graph.mjs
node tools/build-building-graph.mjs --check
python tools/validate-building-graph.py
node --test tools/site-survey-policy.test.mjs
```
