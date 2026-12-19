import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import crypto from 'node:crypto';
import { buildGraph, renderOutputs, normalizeText } from './build-floor1-graph.mjs';
import { findDraftRoute } from '../examples/floor1-draft-route.mjs';

const read = p => fs.readFileSync(new URL('../' + p, import.meta.url), 'utf8');
const input = JSON.parse(read('data/drafts/floor-2/annotations.json'));
const source = read(input.source.path);
const graph = buildGraph(input, source);

test('2F exports retain floor IDs and facility types without colliding with 1F', () => {
  const outputs = Object.fromEntries(Object.entries(renderOutputs(input, graph)).filter(([name]) => name.endsWith('.json')).map(([name, value]) => [name, JSON.parse(value)]));
  assert.ok(graph.nodes.every(n => n.floor === 2));
  assert.ok(graph.nodes.filter(n => n.type === 'stair').length === 3);
  assert.ok(graph.nodes.filter(n => n.type === 'elev').length === 2);
  assert.ok(outputs['node_map.json'].entries.every(n => n.floor === 2));
  assert.ok(outputs['destinations.json'].locations.every(n => n.floor === 2));
  assert.equal(outputs['floors.pending.json'].floors[0].svg, '../../svg/floor-2.svg');
  const oldIds = new Set(JSON.parse(read('data/drafts/floor-1/graph.json')).nodes.map(n => n.id));
  assert.ok(graph.nodes.every(n => !oldIds.has(n.id)));
  assert.ok(graph.edges.every(e => e.kind === 'walk'));
});

test('2F anchor synchronization preserves labels and the explicit source hash', () => {
  const mapping = JSON.parse(read('data/drafts/floor-2/node_map.json'));
  for (const entry of mapping.entries) assert.ok(source.includes(`id="${entry.svg_anchor_id}"`));
  for (const room of input.rooms) assert.ok(source.includes(`id="label-${room.id}"`));
  assert.equal(crypto.createHash('sha256').update(normalizeText(source)).digest('hex'), graph.source.sha256);
  assert.throws(() => buildGraph(input, source + '\n'), /SVG 已改變/);
});

test('all 2F destination pairs respect site restrictions and A* agrees with Dijkstra', () => {
  const dest = JSON.parse(read('data/drafts/floor-2/destinations.json')).locations;
  const adj = new Map(graph.nodes.map(n => [n.id, []]));
  for (const e of graph.edges) { adj.get(e.a).push([e.b, e.w]); adj.get(e.b).push([e.a, e.w]); }
  for (const from of dest) {
    const dist = new Map(graph.nodes.map(n => [n.id, Infinity])); dist.set(from.node_id, 0);
    const remaining = new Set(dist.keys());
    while (remaining.size) {
      const id = [...remaining].reduce((a, b) => dist.get(a) <= dist.get(b) ? a : b); remaining.delete(id);
      for (const [next, w] of adj.get(id)) if (dist.get(id) + w < dist.get(next)) dist.set(next, dist.get(id) + w);
    }
    for (const to of dest) {
      const route = findDraftRoute(graph, from.node_id, to.node_id);
      if (!Number.isFinite(dist.get(to.node_id))) { assert.equal(route, null); continue; }
      assert.ok(route, `${from.node_id} -> ${to.node_id}`);
      assert.ok(Math.abs(route.length - dist.get(to.node_id)) < 1e-7);
    }
  }
});

test('2F calibration uses the common origin/rotation formula and retains floor 2', () => {
  const calibrated = structuredClone(input);
  calibrated.svgTransform = { origin_x_m: 12, origin_z_m: -7, rotation_deg: 90, scale_m_per_svg_unit: 0.1 };
  const result = buildGraph(calibrated, source);
  const sample = input.corridors[0].points[0], target = result.nodes[0];
  assert.ok(Math.abs(target.x - (12 - sample[1] * 0.1)) < 1e-8);
  assert.ok(Math.abs(target.z - (-7 + sample[0] * 0.1)) < 1e-8);
  assert.equal(target.floor, 2);
  assert.equal(result.unit, 'm');
});
