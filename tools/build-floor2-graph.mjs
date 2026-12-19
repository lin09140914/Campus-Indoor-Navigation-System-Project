// 2F uses the same graph contract and coordinate conversion as the 1F authoring tool.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildGraph, renderOutputs, normalizeText, synchronizeAnchors } from './build-floor1-graph.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
export function runFloorDraft(floor, args = []) {
  const draft = path.join(root, `data/drafts/floor-${floor}`);
  try {
    if (args.some(a => !['--check', '--sync-anchors'].includes(a)) || (args.includes('--check') && args.includes('--sync-anchors'))) {
      throw new Error(`用法：node tools/build-floor${floor}-graph.mjs [--check | --sync-anchors]`);
    }
    const annotationPath = path.join(draft, 'annotations.json');
    const input = JSON.parse(fs.readFileSync(annotationPath, 'utf8'));
    const svgPath = path.join(root, input.source.path);
    let source = normalizeText(fs.readFileSync(svgPath, 'utf8'));
    if (args.includes('--sync-anchors')) {
      const synced = synchronizeAnchors(input, source);
      source = synced.source; input.source.sha256 = synced.sha256;
      fs.writeFileSync(svgPath, source);
      fs.writeFileSync(annotationPath, JSON.stringify(input, null, 2) + '\n');
    }
    const graph = buildGraph(input, source);
    for (const [name, content] of Object.entries(renderOutputs(input, graph))) {
      const file = path.join(draft, name);
      if (args.includes('--check')) {
        if (!fs.existsSync(file) || normalizeText(fs.readFileSync(file, 'utf8')) !== content) throw new Error(`${name} 與標記不同。`);
      } else fs.writeFileSync(file, content);
    }
    console.log(`${floor}F ${args.includes('--check') ? '檢查通過' : '草稿已產生'}：${graph.nodes.length} 節點、${graph.edges.length} 邊；單位 ${graph.unit}。`);
  } catch (error) { console.error(error.message); process.exitCode = 1; }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) runFloorDraft(2, process.argv.slice(2));
