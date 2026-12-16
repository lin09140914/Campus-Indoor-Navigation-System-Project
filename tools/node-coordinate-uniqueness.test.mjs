import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { buildGraph, anchorId } from './build-floor1-graph.mjs';

const read = path => fs.readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const json = path => JSON.parse(read(path));
const merges = [
  [2, 'F2-C-004', 'F2-STAIR-A-WEST', [90, 282], ['F2-C-043']],
  [2, 'F2-C-008', 'F2-EXIT-B-E', [1082.4, 554.507], ['F2-C-030', 'F2-C-040']],
  [2, 'F2-C-010', 'F2-EXIT-B-S', [878.68, 646.267], ['F2-C-009']],
  [3, 'F3-C-004', 'F3-STAIR-A-WEST', [90, 282], ['F3-C-044']],
  [3, 'F3-C-008', 'F3-EXIT-B-E', [1082.4, 554.507], ['F3-C-031', 'F3-C-041']],
  [3, 'F3-C-010', 'F3-EXIT-B-S', [878.68, 646.267], ['F3-C-009']],
  [4, 'F4-C-004', 'F4-STAIR-A-WEST', [90, 282], ['F4-C-044']],
  [4, 'F4-C-008', 'F4-EXIT-B-E', [1082.4, 554.507], ['F4-C-031', 'F4-C-041']],
];

test('all eight reviewed collisions keep semantic IDs, original coordinates and every incident connection', () => {
  for (const [floor, removed, kept, at, neighbors] of merges) {
    const graph = json(`data/drafts/floor-${floor}/graph.json`);
    const mapping = json(`data/drafts/floor-${floor}/node_map.json`).entries;
    const destinations = json(`data/drafts/floor-${floor}/destinations.json`).locations;
    const source = read(`data/svg/floor-${floor}.svg`);
    assert.ok(!graph.nodes.some(n => n.id === removed));
    assert.ok(!graph.edges.some(e => e.a === removed || e.b === removed));
    assert.ok(!mapping.some(e => e.node_id === removed || e.svg_anchor_id === anchorId(removed)));
    assert.ok(!source.includes(`id="${anchorId(removed)}"`));
    const node = graph.nodes.find(n => n.id === kept);
    assert.deepEqual([node.x, node.z], at); // Merge, never nudge a coordinate to bypass the check.
    assert.equal(node.type, kept.includes('STAIR') ? 'stair' : 'door');
    assert.ok(mapping.some(e => e.node_id === kept && source.includes(`id="${e.svg_anchor_id}"`)));
    assert.ok(destinations.some(d => d.node_id === kept));
    const geometryInput = json(`data/drafts/floor-${floor}/annotations.json`);
    const geometry = buildGraph({ ...geometryInput, siteSurvey: null }, source);
    const actual = geometry.edges.filter(e => e.a === kept || e.b === kept).map(e => e.a === kept ? e.b : e.a).sort();
    assert.deepEqual(actual, neighbors);
  }
});

test('every floor rebuild has unique coordinates and no collapsed self edges or duplicate undirected edges', () => {
  for (let floor = 1; floor <= 5; floor++) {
    const input = json(`data/drafts/floor-${floor}/annotations.json`);
    const source = read(input.source.path), graph = buildGraph(input, source);
    assert.deepEqual(graph, json(`data/drafts/floor-${floor}/graph.json`));
    assert.equal(new Set(graph.nodes.map(n => JSON.stringify([n.floor, n.x, n.z]))).size, graph.nodes.length);
    assert.equal(new Set(graph.edges.map(e => [e.a, e.b].sort().join('|'))).size, graph.edges.length);
    assert.ok(graph.edges.every(e => e.a !== e.b && Number.isFinite(e.w) && e.w > 0));
  }
});

test('calibration and rotation retain semantic node selection without reintroducing coincident nodes', () => {
  const a = json('data/drafts/floor-2/annotations.json');
  a.svgTransform = { origin_x_m: 4, origin_z_m: -3, scale_m_per_svg_unit: .2, rotation_deg: 37 };
  const g = buildGraph(a, read(a.source.path));
  assert.ok(g.nodes.some(n => n.id === 'F2-STAIR-A-WEST' && n.type === 'stair'));
  assert.ok(!g.nodes.some(n => n.id === 'F2-C-004'));
  assert.equal(new Set(g.nodes.map(n => JSON.stringify([n.floor, n.x, n.z]))).size, g.nodes.length);
});

test('coincident semantic objects require review instead of silently deleting a room or facility', () => {
  const input = json('data/drafts/floor-2/annotations.json');
  input.facilities[0].at = input.rooms[0].at;
  assert.throws(() => buildGraph(input, read(input.source.path)), /語意節點座標重複/);
});

test('a via point exactly at its facility or door is merged without creating a zero-length edge', () => {
  const input = json('data/drafts/floor-2/annotations.json');
  const facility = input.facilities.find(f => f.id === 'F2-STAIR-A-WEST');
  facility.via.unshift(facility.at);
  input.rooms[0].via.unshift(input.rooms[0].door);
  const graph = buildGraph(input, read(input.source.path));
  assert.equal(new Set(graph.nodes.map(n => JSON.stringify([n.floor, n.x, n.z]))).size, graph.nodes.length);
  assert.ok(graph.nodes.some(n => n.id === facility.id && n.type === 'stair'));
  assert.ok(graph.nodes.some(n => n.id === input.rooms[0].id + '#door' && n.type === 'door'));
  assert.ok(graph.edges.every(e => e.w > 0 && e.a !== e.b));
});

test('confirmed RF non-service is exported consistently and invented elevator nodes are rejected', () => {
  const input = json('data/drafts/floor-5/annotations.json');
  const graph = buildGraph(input, read(input.source.path));
  const pending = json('data/drafts/floor-5/floors.pending.json').floors[0];
  assert.deepEqual(pending.vertical_access, graph.vertical_access);
  assert.equal(graph.vertical_access.elevator_reachability, 'not_served');
  assert.equal(graph.vertical_access.cross_floor_enabled, false);
  assert.equal(graph.vertical_access.status, 'site_confirmed_restricted');
  assert.ok(read(input.source.path).includes('data-elevator-reachability="not_served"'));
  const missing = structuredClone(input); delete missing.verticalAccess;
  assert.throws(() => buildGraph(missing, read(missing.source.path)), /RF 必須保留/);
  input.facilities.push({ id: 'F5-UNCONFIRMED-ELEVATOR', type: 'elev', label: 'unconfirmed', at: [890, 250], via: [[892.72, 264.107]] });
  assert.throws(() => buildGraph(input, read(input.source.path)), /RF 電梯停靠尚未確認/);
});
