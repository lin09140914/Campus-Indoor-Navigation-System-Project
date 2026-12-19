# 工程五館座標原點與圖面對齊

**正式原點依 [PR #15](https://github.com/lin09140914/Campus-Indoor-Navigation-System-Project/pull/15) 已定案：1F SVG 的 `viewBox` 左上角。A129 不是世界原點。**

較早的討論曾提出選取 A129 附近牆角；本批在同步最新 `master` 後依已合併規格修正。A129 牆角保留為圖面對齊控制點 R，不移動正式原點。

資料登記檔：[eng5-coordinate-reference.json](../../data/drafts/eng5-coordinate-reference.json)。本登記涵蓋 1F～3F；與 4F／RF 共用批次版本為 `2026-12-05-eng5-node-dedup-draft1`，Building ID 暫用 `eng5`，座標系統仍為 `eng5_LOCAL_PENDING`，因公尺比例與整合尚未完成。

## 正式原點 O

- ID：`ENG5_ORIGIN_F1_VIEWBOX_TOP_LEFT`。
- 1F SVG `viewBox="0 0 1122.6667 793.62665"` 的左上角 `(u,v)=(0,0)` 對應世界 `(x,y,z)=(0,0,0)`。
- 1F 地坪高度定義為 `y=0`；2F／3F 高度仍為 `null`，不能將各層地坪都設為 0。
- 世界 +Y 向上；1F SVG 向右為 +X，向下為 +Z，旋轉 `0°`。
- 1F 已知 `origin_x_m=0`、`origin_z_m=0`、`rotation_deg=0`；`scale_m_per_svg_unit=null`，等待實測比例。

各層 SVG 的 `fixtures` 層有 `reference-origin-eng5` 標記 O；上層 O 是共同原點的水平投影，不表示上層高度為 0。原點不是可通行導航節點，不加入 `nav-anchors` 或 Node Mapping。

## A129 對齊控制點 R

R 為 1F A129 圖面左上方北牆與西牆的牆線交點，SVG **`(36.08,160.42667)`**；2F／3F 分別對照 A213／A313 的牆角。此處方向指圖面方向，不代表已校準地理方位。

![A129 牆線對齊控制點 R（不是世界原點）](../reviews/eng5-origin-reference.png)

`reference-A129-NW` 是獨立的控制點，房號文字位置與房間中心都不作為控制點。原圖可視牆線不等於已量測的牆中心或外表面；現勘仍須記錄該點的實體對應、牆面取法與照片。

## 其他樓層如何對齊

各層分別登記轉換，不能因 `viewBox` 相同就自行把各層左上角設成建築物原點。本批逐一對照 R、A 棟長翼西北角、B 棟長翼西北角與東南角，四處牆線控制點在三張現有圖上相符，捨入殘差不超過 `0.001` SVG 單位。

因此目前三層的圖面草稿都登記水平偏移 0、旋轉 `0°`；這是圖面對照結果，不是實測精度。2F／3F 的現場對齊、比例及樓高仍待確認。若某層日後被裁切、平移或旋轉，必須重新計算該層 `svg_transform`，不能另設世界原點。

## 草稿與正式公尺座標

SVG 幾何保留原位置。Graph 現在的 `unit` 仍為 **`svg-unit`**，距離亦是圖面單位，不能當作公尺。`draft_transform` 是離線草稿輔助欄位，預覽會依其反向轉換疊回原圖。

在本批原圖座標下：

```text
x_draft = u
z_draft = v
```

R 的草稿座標是 `(36.08,160.42667)`，不是零點。取得確認後的比例 `s_f`，再依統一規格轉換。1F 的正式轉換為：

```text
origin_x_m = 0
origin_z_m = 0
scale_m_per_svg_unit = s_1
rotation_deg = 0
```

R 在 1F 的世界水平座標會是 `(36.08*s_1,160.42667*s_1)`。不得將偏移填為 `-36.08*s_1`、`-160.42667*s_1` 來把 A129 改成世界原點。其他樓層仍須各自確認對齊與比例。

三層 `floors.pending.json` 只登記已知偏移、旋轉與高度基準，比例仍為 `null`，不作為正式 `floors.json` 交付。`tools/map-coordinate-transform.mjs` 的通用轉換函式支援不同 viewBox 與旋轉；測試中的合成比例不寫入圖資。

## 驗證與待完成事項

已收錄 [2026-12-05、12-06 現場量測資料](../../data/measurements/eng5/2026-12-05_06/README.md)，包含尺寸、樓高回報及控制點照片說明，尚未套用至圖資。特別是 1F～3F 現場回報的東南外角與本登記西北角不同，不能直接替換控制點；既有世界原點、比例與轉換設定保持不變。

`python tools/validate-floor1-svg.py --floor 1`（或 `2`、`3`）會檢查原點 O、控制點 R、控制牆角、版本與圖面／Graph 對應。正式驗收 `--strict` 仍應失敗，因實測比例、2F／3F 樓高、現場對齊、設施配對、門禁與既有房間疑義尚未完成。

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](pr26-graph-review-fixes.md)。
