import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { buildGraph, readAnnotations, renderRoomsCsv, renderOutputs, draftDir, normalizeText, synchronizeAnchors } from './build-floor1-graph.mjs';
import { findDraftRoute } from '../examples/floor1-draft-route.mjs';
import { draftToSvg } from './map-coordinate-transform.mjs';

const input = readAnnotations();
const source = fs.readFileSync(new URL('../data/svg/floor-1.svg', import.meta.url), 'utf8');
const graph = buildGraph(input, source);
// Unrestricted geometry fixture proves the original drawn connectivity independently of access policy.
const geometryGraph = buildGraph({ ...input, siteSurvey: null }, source);

test('草稿可重現，未測量座標不冒用公尺', () => {
  assert.equal(graph.unit, 'svg-unit');
  assert.equal(graph.status, 'draft');
  assert.equal(graph.svg_transform.scale_m_per_svg_unit, null);
  assert.deepEqual(graph, JSON.parse(fs.readFileSync(`${draftDir}/graph.json`, 'utf8')));
  assert.equal(renderRoomsCsv(input), normalizeText(fs.readFileSync(`${draftDir}/rooms.csv`, 'utf8')));
  assert.deepEqual(buildGraph(input, normalizeText(source).replaceAll('\n', '\r\n')), graph);
  assert.equal(new Set(graph.nodes.map(n => n.id)).size, graph.nodes.length);
  assert.ok(graph.nodes.every(n => n.floor === 1));
  assert.ok(graph.edges.every(e => e.kind === 'walk'));
});

test('幾何原稿保留各目的地與甲梯東側通道；公開路網另依現勘封鎖', () => {
  const graph = geometryGraph;
  for (const n of graph.nodes) assert.ok(findDraftRoute(graph, 'ENTRANCE-A-W', n.id), `漏接節點 ${n.id}`);
  const route = findDraftRoute(graph, 'A125', 'B101');
  const corridorX = 1765 / 2;
  const svgPoints = route.path.map(n => draftToSvg([n.x, n.z], input.draftTransform));
  assert.ok(svgPoints.some(([u, v]) => Math.abs(u - corridorX) < 1e-8 && Math.abs(v - 405 / 2) < 1e-8));
  assert.ok(svgPoints.some(([u, v]) => Math.abs(u - corridorX) < 1e-8 && Math.abs(v - 1108 / 2) < 1e-8));
  assert.equal(route.via, null);
});

test('幾何原稿的 B103 與南側 A119 僅經內門，不因公開封鎖改畫捷徑', () => {
  const graph = geometryGraph;
  for (const [room, through] of [['B103', 'B105'], ['TEMP-A119-S', 'A120']]) {
    const route = findDraftRoute(graph, 'ENTRANCE-A-N', room);
    assert.deepEqual(route.path.slice(-3).map(n => n.id), [through, `${room}#door`, room]);
    const blocked = { ...graph, edges: graph.edges.filter(e => e.a !== through && e.b !== through) };
    assert.equal(findDraftRoute(blocked, 'ENTRANCE-A-N', room), null, `${room} 不可穿牆直連走廊`);
  }
});

test('重複標號保留原始房號，暫名不混用為正式房號', () => {
  for (const label of ['A119', 'A114']) {
    const matches = graph.nodes.filter(n => n.role === 'room' && n.source_label === label);
    assert.equal(matches.length, 2);
    assert.ok(matches.every(n => n.temporary_id && n.id.startsWith('TEMP-')));
    assert.equal(graph.nodes.some(n => n.id === label), false);
  }
});

test('邊長符合幾何距離，填入比例後節點與路線長度一起換算', () => {
  const nodes = new Map(graph.nodes.map(n => [n.id, n]));
  for (const e of graph.edges) {
    const a = nodes.get(e.a), b = nodes.get(e.b);
    assert.ok(a && b);
    assert.equal(e.w, Math.hypot(a.x - b.x, a.z - b.z));
    assert.ok(e.w > 0);
  }
  const calibrated = structuredClone(input);
  calibrated.svgTransform = { scale_m_per_svg_unit: 0.1, rotation_deg: 0, origin_x_m: 0, origin_z_m: 0 };
  const scaled = buildGraph(calibrated, source);
  assert.equal(scaled.unit, 'm');
  const a = findDraftRoute(graph, 'A125', 'A123'), b = findDraftRoute(scaled, 'A125', 'A123');
  assert.ok(Math.abs(b.length - a.length * 0.1) < 1e-8);
  assert.deepEqual(b.path.map(n => n.id), a.path.map(n => n.id));
});

test('SVG 來源改變或校正值錯誤時拒絕產生誤對齊資料', () => {
  assert.throws(() => buildGraph(input, source + '\n'), /SVG 已改變/);
  for (const factor of [0, -1, '0.1']) {
    const bad = structuredClone(input); bad.svgTransform = { scale_m_per_svg_unit: factor, rotation_deg: 0, origin_x_m: 0, origin_z_m: 0 };
    assert.throws(() => buildGraph(bad, source), /svgTransform|scale_m_per_svg_unit/);
  }
});

test('新版 Node Mapping 與目的地逐一對應，跨資料版本相同', () => {
  const outputs = renderOutputs(input, graph);
  const mapping = JSON.parse(outputs['node_map.json']), destinations = JSON.parse(outputs['destinations.json']);
  const floors = JSON.parse(outputs['floors.pending.json']);
  assert.ok(graph.nodes.every(n => ['walk', 'door', 'stair', 'elev'].includes(n.type)));
  assert.equal(mapping.entries.length, graph.nodes.length);
  assert.equal(new Set(mapping.entries.map(e => e.svg_anchor_id)).size, graph.nodes.length);
  assert.equal(destinations.locations.length, 55);
  for (const doc of [mapping, destinations, floors]) {
    assert.equal(doc.building_id, graph.building_id); assert.equal(doc.map_version, graph.map_version);
  }
  for (const loc of destinations.locations) assert.ok(graph.nodes.some(n => n.id === loc.node_id && n.floor === loc.floor));
  assert.equal(floors.floors[0].elevation_m, 0); // Defined 1F vertical datum, not an invented floor height.
  for (const [name, content] of Object.entries(outputs)) assert.equal(normalizeText(fs.readFileSync(`${draftDir}/${name}`, 'utf8')), content);
});

test('1F 四處樓梯與兩座電梯均有本層候選節點、錨點及目的地', () => {
  assert.equal(input.facilities.filter(f => f.type === 'stair').length, 4);
  assert.equal(input.facilities.filter(f => f.type === 'elev').length, 2);
  const outputs = renderOutputs(input, graph);
  const mapping = JSON.parse(outputs['node_map.json']).entries;
  const locations = JSON.parse(outputs['destinations.json']).locations;
  for (const facility of input.facilities) {
    const node = graph.nodes.find(n => n.id === facility.id);
    assert.equal(node.type, facility.type);
    assert.equal(node.floor, 1);
    assert.equal(node.connector_status, input.siteSurvey.node_rules.find(r => r.node_id === node.id)?.connector_status ?? 'same-shaft-and-site-access-unconfirmed');
    assert.ok(mapping.some(m => m.node_id === node.id && source.includes(`id="${m.svg_anchor_id}"`)));
    assert.ok(locations.some(l => l.node_id === node.id && l.category === facility.type));
    assert.ok(findDraftRoute(geometryGraph, 'ENTRANCE-A-W', node.id));
  }
});

test('1F 附屬樓梯原幾何仍經西南出口；實際公開路網維持封鎖', () => {
  assert.equal(findDraftRoute(graph, 'A125', 'F1-STAIR-WEST-ANNEX'), null);
  const graphForGeometry = geometryGraph;
  const annex = 'F1-STAIR-WEST-ANNEX', gate = 'ENTRANCE-A-SW';
  assert.ok(findDraftRoute(graphForGeometry, 'A125', annex).path.some(n => n.id === gate));
  const closed = { ...graph, edges: graph.edges.filter(e => e.a !== gate && e.b !== gate) };
  assert.equal(findDraftRoute(closed, 'A125', annex), null);
  const west = graph.nodes.find(n => n.id === 'F1-STAIR-A-WEST');
  const [u, v] = draftToSvg([west.x, west.z], input.draftTransform);
  assert.ok(Math.abs(u - 90) < 1e-8 && Math.abs(v - 282) < 1e-8);
  const invalid = structuredClone(input);
  invalid.facilities.find(f => f.id === annex).viaNode = 'UNKNOWN-GATE';
  assert.throws(() => buildGraph(invalid, source), /找不到連線端點/);
});

test('錨點同步可重複執行，保留文字且不把已校正座標寫進 SVG', () => {
  const synced = synchronizeAnchors(input, source);
  assert.equal(synced.source, normalizeText(source));
  assert.equal(synced.sha256, input.source.sha256);
  const calibrated = structuredClone(input);
  calibrated.svgTransform = { origin_x_m: 30, origin_z_m: -20, rotation_deg: 90, scale_m_per_svg_unit: 0.1 };
  assert.deepEqual(synchronizeAnchors(calibrated, source), synced);
  assert.ok(synced.source.includes('id="label-A125"'));
});

test('SVG 轉世界座標同時套用 viewBox 原點、旋轉、比例與平移', () => {
  const rotated = structuredClone(input);
  rotated.source.viewBox[0] = 10;
  rotated.source.viewBox[1] = 20;
  rotated.svgTransform = { scale_m_per_svg_unit: 0.2, rotation_deg: 90, origin_x_m: 100, origin_z_m: -20 };
  const world = buildGraph(rotated, source);
  const before = input.rooms.find(n => n.id === 'A125').at, after = world.nodes.find(n => n.id === 'A125');
  assert.ok(Math.abs(after.x - (100 - 0.2 * (before[1] - 20))) < 1e-8);
  assert.ok(Math.abs(after.z - (-20 + 0.2 * (before[0] - 10))) < 1e-8);
  assert.ok(Math.abs(findDraftRoute(world, 'A125', 'A123').length - 0.2 * findDraftRoute(graph, 'A125', 'A123').length) < 1e-8);
});
