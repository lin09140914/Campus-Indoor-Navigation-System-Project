# 工程五館 2F SVG／Graph 草稿

本批版本 `2026-12-05-eng5-node-dedup-draft1`，與 1F～RF 共用批次版本，Building ID 暫用 `eng5`。依使用者安排，實際尺寸延後量測；本輪檢查 SVG 結構、圖面路網與資料對應，不代表已完成正式世界座標交付。

![2F 分層圖面與 A211 至 B201 路線預覽](../../../docs/reviews/floor2-navigation-preview.png)

## 內容

- `../../svg/floor-2.svg`：依匯入的工五館 A、B 棟 2F 向量圖（圖號 29-3，匯入頁標籤 3）整理，取代舊的假資料樣板。
- `annotations.json`：人工對照圖面的房間輪廓、門口、走廊及設施候選點；供編輯工具使用，並非對外資料契約。
- `graph.json`：113 節點、117 條無向邊；30 個房間、3 個對外門與 5 個設施候選接點。
- `node_map.json`：全部節點與 SVG 錨點一對一對應。
- `destinations.json`、`rooms.csv`：目的地及相容房間表。圖上僅有數字的房號依 A/B 棟加前綴；用途未核實，房間類型保留 `other`。
- `floors.pending.json`：登記圖面偏移／旋轉為 0，比例與樓高仍為 `null` 的待填模板，不是正式 `floors.json`。
- `validation-report.json`：草稿一致性與正式交付條件分開記錄。

SVG 有六個必要圖層，以及獨立的 `doors`、`fixtures`、`labels`。144 個有面積的封閉牆物件保留 55 處圖面開口；門扇、開門弧線、設施子物件及文字可以分別編輯。牆寬 0.5 SVG 單位是原圖可視線寬的展開草稿，並非實測牆厚。隱藏的原圖與消防圖例不放入交付 SVG；原始工作副本另存於忽略追蹤的 `raw-floorplans/Engineering5_2F_working.svg`。

## 座標與導航限制

交付 SVG 保留 PDF 內頁座標，移除了匯入新文件時的外層縮放 `0.26458334` 與平移 `(220.00001, 0)`，並套用各子物件轉換。左側空白 A4 頁面未帶入交付檔。這項整理不代表已將 2F 對齊到建築的正式原點。

Graph `x/z/w` 仍為 **SVG 圖面單位**，不是公尺。正式原點依 PR #15 為 1F viewBox 左上角 O，A129／A213／A313 的牆角 R 只作對齊控制點。本批經四處牆角核對後，各層圖面登記偏移與旋轉為 0，Graph x/z 對應原 SVG u/v；這不取代現場對齊、公尺比例與樓高量測。詳見[座標登記說明](../../../docs/maps/eng5-coordinate-reference.md)。牆寬仍是可視線寬草稿，非實測牆厚。

樓梯與電梯各使用本層獨立 ID，未推定與 1F 同座，亦未加入跨層邊。西側乙梯原圖未標出明確進出口，因此 `F2-STAIR-A-WEST` 位於外側平台，保留原牆體，不以任意開口連進梯間。其餘設施接入仍是圖面候選動線，必須確認。設施節點並不表示電梯目前可用或樓梯門已開放。

三個對外門是 **2F 對外門**，不是地面出入口；用途與通行狀態待確認。未命名空間、廁所內部隔間與北側室外平台未納入目的地路網。

## 更新與檢查

先對照修改後的 SVG，更新 `annotations.json` 中相關的輪廓、門口與連接點。確認後執行以下命令，重新產生錨點、來源 SHA256 及所有 Graph 關聯檔：

```powershell
node tools/build-floor2-graph.mjs --sync-anchors
node tools/build-floor2-graph.mjs --check
python tools/validate-floor1-svg.py --floor 2 --report data/drafts/floor-2/validation-report.json
node --test tools/floor2-navigation.test.mjs
```

`--sync-anchors` 是明確的編輯操作，會寫入 SVG 與標記；它不會替代人工核對門口與實際通行。僅重建 JSON 時，執行不含參數的產生器；來源 SHA256 不符時會拒絕產生。Inkscape 儲存後若加入編輯殘留、巢狀轉換或改變 ID，仍需按驗證結果整理，不能只更新雜湊就視為通過。

預覽：

```powershell
python -m http.server 8080 --bind 127.0.0.1
```

開啟 `http://127.0.0.1:8080/examples/floor2-graph-draft.html`，可選起終點、查看完整圖網及設施候選接點。距離會明確標示為圖面單位。`--strict` 驗證目前應失敗，避免將未校正資料當作正式交付。

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](../../../docs/maps/pr26-graph-review-fixes.md)。
