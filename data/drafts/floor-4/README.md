# 4F 導航草稿

依圖號 29-5／4F 建立，版本 `2026-12-05-eng5-node-dedup-draft1`。126 個節點、129 條邊，36 個房間與 7 個門／設施目的地；與 [SVG](../../svg/floor-4.svg) 逐一對應。

資料包含人工標註 `annotations.json`、`graph.json`、`node_map.json`、`destinations.json`、`rooms.csv`、`floors.pending.json` 及 [驗證報告](validation-report.json)。[圖面與座標說明](../../../docs/maps/eng5-floors4-5-draft.md) 列出原點、待確認通行與正式交付條件。

本層使用 SVG 單位；公尺比例、樓高及實際牆厚未測。樓梯與電梯僅為本層候選接點，未配對跨層同座，未建立跨層邊。未命名空間不補造正式房號；西側樓梯只連至外側平台。

檢查：`node tools/build-floor4-graph.mjs --check`、`python tools/validate-floor1-svg.py --floor 4`。正式檢查加 `--strict` 仍應失敗。

本次 PR #26 的節點合併與 RF 停靠待確認處理，詳見[審查修正紀錄](../../../docs/maps/pr26-graph-review-fixes.md)。
