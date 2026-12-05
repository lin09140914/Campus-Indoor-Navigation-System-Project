# 工程五館 3F SVG／Graph 草稿

本批版本 `2026-12-05-eng5-node-dedup-draft1`，與 1F～RF 共用批次版本，Building ID 暫用 `eng5`。依使用者安排，實際尺寸延後量測；此批檢查分層結構、圖面路網與資料對應，不代表已完成世界座標或實際通行驗收。

![3F 分層圖面與 A309 至 B301 的路線預覽](../../../docs/reviews/floor3-navigation-preview.png)

## 來源與檔案

來源為工五館 A、B 棟 PDF 第 4 頁，圖面標示 **3F、圖號 29-4**。使用已安裝的 Inkscape 匯入單頁向量，再分類牆、空間、樓梯、電梯、門與文字。工作副本 `raw-floorplans/Engineering5_3F_working.svg` 位於忽略追蹤的底圖資料夾，不列入交付。

- `../../svg/floor-3.svg`：取代舊的假資料樣板；9 個圖層、155 個封閉牆物件、54 處門口與 116 個錨點，文字保留為可編輯 `text`。
- `annotations.json`：人工對照圖面的輪廓、入口與連接點，另列共用空間房號及暫不導航的房間；這是內部編圖輸入。
- `graph.json`：116 節點、119 條無向邊；含 30 個有房號的可導航空間、一個暫名機房前室、3 個本層對外門及 5 個設施候選接點。
- `node_map.json`：每個 Graph 節點與 SVG 錨點一對一對應。
- `destinations.json`：40 個目的地，其中 A306-1 暫與 A306 共用節點。
- `rooms.csv`：可導航房間與前室的相容表，包含 A306-1 的共用節點對應；不將 A302 填成已連通房間。
- `floors.pending.json`：已知偏移／旋轉為 0，比例與上層樓高留 `null` 的待填模板，不是正式 `floors.json`。
- `validation-report.json`：分別列出草稿檢查結果與正式交付待辦。

## 保留的疑義

1. **A306／A306-1**：原圖同一區域有兩個房號，未畫出隔牆。保留一個實體空間、兩個文字標示及兩個目的地對應；暫共用 `A306` 節點，不補造隔牆。現場若確認有隔間，需同時更新輪廓、門口、Graph 與對應表。
2. **A302**：保留完整 SVG 地板、牆及圖面門。門通向北側未命名外側空間，目前無法確認與主走廊相連的開口，因此沒有加入 Graph 或目的地下拉選單。
3. **A304**：依圖面經過標示機房的前室，再穿過內門到達。`F3-MACHINE-A304-ACCESS` 使用暫名，路線附通行待確認註記；不能視為已獲准穿越機房。
4. **A309 東北側隔間**：獨立保留未命名空間，不混入 A309 的主要地板輪廓，也不推定正式房號。
5. **設施及對外門**：3 處樓梯與 2 座電梯僅為本層候選接點；乙梯接點放在外側平台，原牆不任意開口。與其他樓層是否同座、進出動線、門是否開放仍待確認。3F 對外門不當作地面入口，未建立任何跨層邊。

## 座標狀態

保留原始 PDF 的 `viewBox="0 0 1122.6667 793.62665"`，將子物件轉換套用至幾何座標；沒有套入 2F 匯入空白文件時的平移或縮放。相同 PDF 頁框不代表各樓層已對齊實際建築。

Graph `x/z/w` 仍為 **SVG 圖面單位**，不是公尺。正式原點依 PR #15 為 1F viewBox 左上角 O，A129／A213／A313 的牆角 R 只作對齊控制點。本批經四處牆角核對後，各層圖面登記偏移與旋轉為 0，Graph x/z 對應原 SVG u/v；這不取代現場對齊、公尺比例與樓高量測。詳見[座標登記說明](../../../docs/maps/eng5-coordinate-reference.md)。牆寬仍是可視線寬草稿，非實測牆厚。

## 更新與驗證

先對照 SVG 更新 `annotations.json`。人工確認座標與通路後，執行：

```powershell
node tools/build-floor3-graph.mjs --sync-anchors
node tools/build-floor3-graph.mjs --check
python tools/validate-floor1-svg.py --floor 3 --report data/drafts/floor-3/validation-report.json
node --test tools/floor3-navigation.test.mjs
```

`--sync-anchors` 會修改 SVG 錨點、來源 SHA256 及關聯 JSON，不會替代人工核對幾何與通行。只需重建 JSON 時不加參數；來源雜湊不同時會拒絕產生。Inkscape 儲存若加入編輯殘留或巢狀轉換，仍須按驗證結果整理。

`--strict` 應因未校正與待確認項目而失敗，避免誤認正式交付通過。回歸測試亦確認 1F、2F 既有資料仍可重現，3F ID 不與前兩層重複。

在專案根目錄執行 `python -m http.server 8080 --bind 127.0.0.1`，開啟 `http://127.0.0.1:8080/examples/floor3-graph-draft.html` 可預覽路線。A306-1 可單獨選取，但暫路由到 A306 共用節點；A302 不出現在選單。

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](../../../docs/maps/pr26-graph-review-fixes.md)。
