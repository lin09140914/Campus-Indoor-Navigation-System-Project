# 工程五館全棟 Graph 整合準備

此資料夾是 1F～RF 的**獨立整合測試包**，供地圖組整理跨層配對、路徑組準備測試。各層原稿、尺寸、比例、牆厚、地坪高度與座標轉換均維持不變。

目前整合結果為 **540 節點、550 條單層連線、183 個目的地、540 個錨點對應**。有 15 組 1F～4F 圖面候選配對待確認，3 組 RF 樓梯配對維持封鎖。**已啟用跨層邊為 0 條，不能宣稱全棟已連通。** 六個連通區分別為 1F、2F、3F、4F、RF 西側、RF 東側。

- [assembly.json](assembly.json)：唯一人工輸入，含待確認／已確認／封鎖配對及成本規則。
- [bundle/graph.json](bundle/graph.json)：合併後的單一 Graph，沿用標準節點、Edge 與模式名稱。
- [bundle/node_map.json](bundle/node_map.json)：全棟 Mapping；錨點以樓層及 SVG 局部 ID 一起定位。
- [bundle/destinations.json](bundle/destinations.json)：保留全部 Location ID 與 Node 引用。
- [bundle/floors.pending.json](bundle/floors.pending.json)：五層獨立轉換與原高度；RF 偏移不會套到其他層。
- `bundle/svg/`：原始 SVG 的交付副本，只同步整合版本與指向包內 Graph 的路徑，不重畫幾何。
- [bundle/manifest.json](bundle/manifest.json)：來源版本／雜湊與實際啟用、待確認、封鎖清單。
- [bundle/validation-report.json](bundle/validation-report.json)：結構結果、連通區與各模式樓層代表點可達性。

```sh
node tools/build-building-graph.mjs
node tools/build-building-graph.mjs --check
python tools/validate-building-graph.py
node --test tools/build-building-graph.test.mjs
```

生成器只寫入 `bundle/`，不修改單層 SVG／Graph，也不複製至 APP 或 3D 執行目錄。請修改 `assembly.json` 後重建，不要直接編輯產物。

配對、成本或其他整合設定有變更時，須先遞增 `assembly.json.map_version`。產生器會比對設定雜湊，拒絕以舊版本覆寫不同設定；包內 SVG 版本會一併更新。來源 JSON 雜湊採 UTF-8、LF、兩空白縮排的正規化表示。

啟用任何配對前，必須有同座與通行確認、實體設施 ID、確認人、時間、證據，以及與路徑組確認的明確測試成本。資料仍為 `svg-unit`，並非實測公尺；不能用未知樓高假填權重。RF 始終禁止跨層接入，直到有現場資料並經後續修改與審查。

**Android 交接限制：** 目前 `RoutePlanner` 的草稿開關只允許所有節點位於 1F。即使此整合包使用相同欄位，現有 Android 程式仍會拒絕多樓層圖面單位草稿。路徑組需明確支援多樓層整合測試模式；本工作不修改他組演算法，也不把資料冒標為公尺繞過限制。

完整交接、配對填法與驗證範圍見[全棟整合說明](../../../docs/maps/eng5-building-graph-integration.md)。
