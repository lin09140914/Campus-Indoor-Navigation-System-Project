import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { buildGraph, normalizeText, renderOutputs } from './build-floor1-graph.mjs';
import { svgToDraft, draftToSvg, metricTransformForReference } from './map-coordinate-transform.mjs';
import { findDraftRoute } from '../examples/floor1-draft-route.mjs';

const read = p => fs.readFileSync(new URL('../' + p, import.meta.url), 'utf8');
const json = p => JSON.parse(read(p));
const inputs = [4, 5].map(f => json(`data/drafts/floor-${f}/annotations.json`));
const sources = inputs.map(a => read(a.source.path));
const graphs = inputs.map((a, i) => buildGraph(a, sources[i]));

test('4F and RF export synchronized versions, references and globally unique floor nodes', () => {
  const used = new Set([1, 2, 3].flatMap(f => json(`data/drafts/floor-${f}/graph.json`).nodes.map(n => n.id)));
  for (const [i, a] of inputs.entries()) {
    const g = graphs[i];
    for (const n of g.nodes) { assert.ok(!used.has(n.id), n.id); used.add(n.id); assert.equal(n.floor, a.floor); }
    for (const [file, text] of Object.entries(renderOutputs(a, g))) assert.equal(normalizeText(read(`data/drafts/floor-${a.floor}/${file}`)), text);
    const map = json(`data/drafts/floor-${a.floor}/node_map.json`);
    assert.equal(new Set(map.entries.map(e => e.svg_anchor_id)).size, g.nodes.length);
    for (const entry of map.entries) assert.ok(sources[i].includes(`id="${entry.svg_anchor_id}"`));
    assert.ok(fs.existsSync(new URL('../' + g.coordinate_reference.definition_path, import.meta.url)));
    assert.throws(() => buildGraph(a, sources[i] + '\n'), /SVG 已改變/);
    assert.ok(g.edges.every(e => e.kind === 'walk'));
  }
});

test('RF retains its rooftop name and does not route to the dashed elevator shafts', () => {
  const g = graphs[1], floor = json('data/drafts/floor-5/floors.pending.json').floors[0];
  assert.equal(floor.label, 'RF（5F）');
  assert.equal(floor.floor, 5);
  assert.equal(floor.elevation_m, null);
  assert.equal(g.nodes.filter(n => n.type === 'stair').length, 3);
  assert.equal(g.nodes.filter(n => n.type === 'elev').length, 0);
  assert.equal(g.nodes.find(n => n.id === 'F5-RF-MACHINE').type, 'walk');
  assert.ok(sources[1].includes('id="elevators"'));
  assert.ok(!g.nodes.some(n => /^A5\d\d$/.test(n.id)));
});

test('4F room and door decisions do not inherit nonexistent rooms or a B-wing south exit', () => {
  const g = graphs[0];
  assert.equal(g.nodes.filter(n => n.role === 'room').length, 36);
  assert.ok(!g.nodes.some(n => n.id === 'A415' || n.id === 'F4-EXIT-B-S'));
  assert.ok(sources[0].includes('space-A414-annex-unlabelled'));
  assert.ok(sources[0].includes('id="door-path313"'));
  assert.ok(sources[0].includes('id="door-path315"'));
  for (const [source, wall] of [['path130', '646.56,228.187'], ['path145', '821.68,228.187']]) {
    const paths = sources[0].match(/<path [^>]*data-source-centerline="[^"]+"[^>]*\/>/g);
    assert.ok(paths.some(p => p.includes(source) && p.includes(wall)), source);
  }
});

for (const [i, input] of inputs.entries()) {
  test(`${input.floor === 5 ? 'RF' : '4F'} A* matches independent Dijkstra for every destination pair`, () => {
    const g = graphs[i], dest = json(`data/drafts/floor-${input.floor}/destinations.json`).locations;
    const adjacency = new Map(g.nodes.map(n => [n.id, []]));
    for (const e of g.edges) { adjacency.get(e.a).push([e.b, e.w]); adjacency.get(e.b).push([e.a, e.w]); }
    let reachable = 0, separated = 0;
    for (const from of dest) {
      const dist = new Map(g.nodes.map(n => [n.id, Infinity])); dist.set(from.node_id, 0);
      const remaining = new Set(dist.keys());
      while (remaining.size) {
        const id = [...remaining].reduce((a, b) => dist.get(a) <= dist.get(b) ? a : b); remaining.delete(id);
        if (!Number.isFinite(dist.get(id))) break;
        for (const [next, w] of adjacency.get(id)) if (dist.get(id) + w < dist.get(next)) dist.set(next, dist.get(id) + w);
      }
      for (const to of dest) {
        const actual = findDraftRoute(g, from.node_id, to.node_id), expected = dist.get(to.node_id);
        if (Number.isFinite(expected)) { assert.ok(actual, `${from.node_id} -> ${to.node_id}`); assert.ok(Math.abs(actual.length - expected) < 1e-7); reachable++; }
        else { assert.equal(actual, null); separated++; }
      }
    }
    assert.equal(reachable, input.floor === 4 ? 1525 : 8);
    assert.equal(separated, input.floor === 4 ? 324 : 56);
  });
}

test('RF declared components reject omitted destinations, accidental joins and undeclared disconnection', () => {
  const input = inputs[1], source = sources[1];
  const undeclared = structuredClone(input); delete undeclared.navigationComponents;
  assert.throws(() => buildGraph(undeclared, source), /不連通/);
  const omitted = structuredClone(input); omitted.navigationComponents.groups[0].terminalIds.pop();
  assert.throws(() => buildGraph(omitted, source), /導航分區/);
  const joined = structuredClone(input); joined.corridors.push({ name: 'incorrect-roof-shortcut', points: [[112, 304.667], [892.72, 264.107]] });
  assert.throws(() => buildGraph(joined, source), /導航分區/);
  const wrongGroup = structuredClone(input);
  [wrongGroup.navigationComponents.groups[0].terminalIds[0], wrongGroup.navigationComponents.groups[1].terminalIds[0]] =
    [wrongGroup.navigationComponents.groups[1].terminalIds[0], wrongGroup.navigationComponents.groups[0].terminalIds[0]];
  assert.throws(() => buildGraph(wrongGroup, source), /導航分區/);
});

test('RF offset round-trips SVG anchors and future metric calibration preserves the shared origin', () => {
  const a = inputs[1], g = graphs[1];
  const raw = buildGraph({ ...a, draftTransform: null }, sources[1]);
  for (let i = 0; i < raw.nodes.length; i++) {
    const back = draftToSvg([g.nodes[i].x, g.nodes[i].z], a.draftTransform);
    assert.ok(Math.hypot(back[0] - raw.nodes[i].x, back[1] - raw.nodes[i].z) < 1e-8);
  }
  assert.deepEqual(svgToDraft([.24, -.24], a.draftTransform), [0, 0]);
  assert.equal(g.svg_transform.scale_m_per_svg_unit, null);
  assert.equal(g.svg_transform.origin_x_m, null);
  assert.equal(g.svg_transform.origin_z_m, null);
  // Synthetic test scale only; never written as a project measurement.
  const calibrated = structuredClone(a);
  calibrated.svgTransform = metricTransformForReference(a.draftTransform, a.source.viewBox, .1);
  const metric = buildGraph(calibrated, sources[1]);
  for (let i = 0; i < g.nodes.length; i++) assert.ok(Math.hypot(metric.nodes[i].x - g.nodes[i].x * .1, metric.nodes[i].z - g.nodes[i].z * .1) < 1e-8);
});
