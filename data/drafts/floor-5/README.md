# RF（floor=5）導航草稿

依圖號 29-6／RF 建立；使用者確認以 `floor=5` 識別屋頂層，顯示名稱保留 **RF（5F）**。版本 `2026-12-05-eng5-node-dedup-draft1`，28 個節點、26 條邊，2 個暫編房間與 6 個門／樓梯目的地，與 [SVG](../../svg/floor-5.svg) 逐一對應。

資料包含人工標註 `annotations.json`、`graph.json`、`node_map.json`、`destinations.json`、`rooms.csv`、`floors.pending.json` 及 [驗證報告](validation-report.json)。[圖面與座標說明](../../../docs/maps/eng5-floors4-5-draft.md) 記錄 .24 SVG 單位平移及 .08 單位局部製圖差異；不是現場測量精度。

西側／東側是兩個獨立連通區，Graph 的 `navigation_components` 明列分區；跨區尋路應回傳無路線。沒有圖面依據的屋頂通道不補線。虛線井道不能證明電梯是否能停靠 RF。2026-12-05 使用者確認尚未現勘，停靠狀態為未知；`vertical_access` 設為待確認且禁止跨層接入 RF，暫不建立電梯節點。電梯機房以房間候選處理。

公尺比例、樓高、實際牆厚、機房與屋頂門通行及跨層同座均未確認。檢查：`node tools/build-floor5-graph.mjs --check`、`python tools/validate-floor1-svg.py --floor 5`。正式檢查加 `--strict` 仍應失敗。

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](../../../docs/maps/pr26-graph-review-fixes.md)。
