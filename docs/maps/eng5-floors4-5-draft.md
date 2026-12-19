# 工程五館 4F／RF SVG 與 Graph 草稿

本批版本為 `2026-12-05-eng5-node-dedup-draft1`，依專案統一資料規格 V1.1 整理。**結構與圖面對應通過，正式交付仍待完成。** 實際尺寸依使用者安排延後量測，所有距離均為 SVG 圖面單位。

## 檔案與樓層定義

| 樓層 ID | 原圖名稱 | SVG | 草稿資料 | 節點／邊 | 房間目的地 | 樓梯／電梯候選 |
|---|---|---|---|---|---|---|
| 4 | 4F，圖號 29-5 | [floor-4.svg](../../data/svg/floor-4.svg) | [floor-4](../../data/drafts/floor-4/README.md) | 126／129 | 36 | 3／2 |
| 5 | RF，圖號 29-6 | [floor-5.svg](../../data/svg/floor-5.svg) | [floor-5](../../data/drafts/floor-5/README.md) | 28／26 | 2（暫編） | 3／0 |

使用者已確認「5F」指 RF 屋頂層，因此資料以整數 `floor=5` 識別，`floor.label` 與圖面保留 **RF（5F）**；不代表已量得第五層高度。原 PDF 第 5、6 頁以 Inkscape 匯出為向量工作副本；原始底圖不納入 Git。

每層獨立保留六個標準圖層及 `doors`、`fixtures`、`labels`。牆體為有面積的封閉輪廓，門口保留真正缺口；門扇、開門方向與文字分開。井道混合 CAD 路徑中的直線實體邊界歸入牆體，X 標記留在參考層。牆寬 0.5 SVG 單位只是繪圖線寬，並非實測牆厚。

## 共用原點及圖面對齊

沿用已定案的 [1F 原點規則](eng5-coordinate-reference.md)：世界原點是 1F `viewBox` 左上角，1F 地坪為 Y=0。+Y 向上，旋轉 0° 時 SVG 右方為 +X、下方為 +Z；A129 仍只作控制點。

本批使用獨立的 [座標登記](../../data/drafts/eng5-upper-floors-coordinate-reference.json)，其中 1F 列為唯讀參考，4F／RF 為本批交付列。本次亦同步修正 2F／3F 重複節點並統一 1F～RF 資料版本，結構幾何與控制點保持不變；這些草稿尚未合併成全棟正式資料。

| 樓層 | 草稿原點 `(origin_u_svg, origin_v_svg)` | 草稿公式 | 圖面控制點容差 |
|---|---|---|---|
| 4F | `(0, 0)` | `x=u, z=v` | 0.001 SVG 單位 |
| RF | `(0.24, -0.24)` | `x=u-0.24, z=v+0.24` | 0.1 SVG 單位 |

4F 以 A 棟長翼西北角、B 棟西北角及東南角核對；RF 以東側井道及聯絡塔西側的三個牆角核對。RF 圖面有約 .24 單位平移，個別轉角另有 .08 單位製圖差異，因此明列較寬的 **圖面容差**。控制點皆另核對 1F 實際牆線，這仍不能證明現場完全重合或已確認同座。

`draft_transform` 是離線草稿輔助資料；SVG 保留原 PDF 座標，導航錨點亦使用原座標。正式 `svg_transform.scale_m_per_svg_unit` 皆為 `null`，上層 `elevation_m` 皆為 `null`。RF 的 `origin_x_m`／`origin_z_m` 也保留 `null`，因其數值依實測比例決定；若日後確認比例為 s、旋轉仍為 0°，本次草稿對齊對應偏移為 `(-0.24*s, +0.24*s)`，不得直接填成零。最終仍須依現勘更新正式轉換。

## 通行判讀與限制

- 4F 為一個連通區，共 43 個目的地：36 房間、2 對外門、3 樓梯及 2 電梯候選。未標房號的空間只保留 SVG，不補造 A415 等房號。A414 東側小隔間獨立保留。B 棟南側沒有圖面門口，未沿用其他層出口。
- RF 分為西側與東側兩區，共 8 個目的地。Graph 的 `navigation_components` 是草稿輔助欄位，列出兩區節點與原因；每區內可尋路，跨區應回傳無路線。未確認的屋頂通路不補線，也未建立跨樓層邊。
- RF 電梯實際停靠能力為未知，不是已確認無法抵達。底圖僅見虛線井道及機房，使用者於 2026-12-05 確認尚未現勘；`elevators` 暫留空，`vertical_access` 明列停靠待確認且禁止跨層接入 RF。電梯機房仍是房間候選，不能當成電梯。
- 西側樓梯候選只接至外側平台；實際入口、門禁、機房通行、各樓層設施同座及各對外門用途仍待確認。

## 檢查與重建

```sh
node tools/build-floor4-graph.mjs --check
node tools/build-floor5-graph.mjs --check
python tools/validate-floor1-svg.py --floor 4
python tools/validate-floor1-svg.py --floor 5
node --test tools/upper-floors-navigation.test.mjs
```

修改 SVG 或人工標註後，須先核對通行幾何，再執行相應產生器的 `--sync-anchors` 更新來源 SHA256、Graph、Node Mapping、Destination 及 pending Floor。不能只改 SHA256 跳過座標審查。

兩層各附 `validation-report.json` 與疊圖預覽。檢查涵蓋固定圖層、封閉牆體、真正門口、唯一 ID、同樓層座標唯一性、Graph 欄位／權重、無穿牆、錨點一對一、版本與來源雜湊、控制點及全部目的地組合的尋路結果。`--strict` 仍應失敗，避免把未實測草稿當作正式公尺資料；正式交付尚需比例、樓高、現場對齊、實際牆厚、正式建築／座標 ID、通行與跨層設施配對及整合組驗收。

![4F 圖面及路網疊圖](../reviews/eng5-floor4-graph-draft.png)

![RF 圖面及兩區路網疊圖](../reviews/eng5-floor5-graph-draft.png)

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](pr26-graph-review-fixes.md)。
