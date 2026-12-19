import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { svgToDraft, draftToSvg, metricTransformForReference } from './map-coordinate-transform.mjs';
import { buildGraph } from './build-floor1-graph.mjs';

const read = path => JSON.parse(fs.readFileSync(new URL('../' + path, import.meta.url), 'utf8'));
const registry = read('data/drafts/eng5-coordinate-reference.json');
const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-8, `${a} != ${b}`);

test('all floors follow PR #15 and keep A129 separate from the official origin', () => {
  for (const f of registry.floors) {
    const g = read(`data/drafts/floor-${f.floor}/graph.json`);
    const pending = read(`data/drafts/floor-${f.floor}/floors.pending.json`);
    assert.equal(g.map_version, registry.map_version);
    assert.equal(g.coordinate_reference.reference_id, 'ENG5_ORIGIN_F1_VIEWBOX_TOP_LEFT');
    assert.deepEqual(svgToDraft([0, 0], g.draft_transform), [0, 0]);
    assert.deepEqual(svgToDraft([36.08, 160.42667], g.draft_transform), [36.08, 160.42667]);
    assert.equal(g.unit, 'svg-unit');
    assert.deepEqual(g.svg_transform, { origin_x_m: 0, origin_z_m: 0, scale_m_per_svg_unit: null, rotation_deg: 0 });
    assert.equal(pending.floors[0].elevation_m, f.floor === 1 ? 0 : null);
    assert.ok(g.nodes.every(n => n.x >= 0 && n.z >= 0));
  }
});

test('draft conversion round-trips with a nonzero reference and rotated drawing axes', () => {
  for (const rotation_deg of [0, 37, -90]) {
    const t = { origin_u_svg: 36.08, origin_v_svg: 160.42667, rotation_deg };
    for (const point of [[36.08, 160.42667], [90, 202.5], [110.64, 96.66667]]) {
      const back = draftToSvg(svgToDraft(point, t), t);
      close(back[0], point[0]); close(back[1], point[1]);
    }
  }
});

test('future metre transform maps the reference to zero rather than resetting the SVG viewBox corner', () => {
  // Synthetic scale for math verification only; never saved as a project measurement.
  const draft = { origin_u_svg: 36.08, origin_v_svg: 160.42667, rotation_deg: 90 };
  const t = metricTransformForReference(draft, [10, 20, 1122, 794], 0.25);
  close(t.origin_x_m, 35.1066675); close(t.origin_z_m, -6.52);
  const angle = t.rotation_deg * Math.PI / 180, du = 36.08 - 10, dv = 160.42667 - 20;
  close(t.origin_x_m + t.scale_m_per_svg_unit * (du * Math.cos(angle) - dv * Math.sin(angle)), 0);
  close(t.origin_z_m + t.scale_m_per_svg_unit * (du * Math.sin(angle) + dv * Math.cos(angle)), 0);
  assert.notEqual(t.origin_x_m, 0);
});

test('changing the draft origin preserves node IDs, topology and SVG-unit edge lengths', () => {
  for (const floor of [1, 2, 3]) {
    const input = read(`data/drafts/floor-${floor}/annotations.json`);
    const source = fs.readFileSync(new URL('../' + input.source.path, import.meta.url), 'utf8');
    const shifted = { ...input, draftTransform: { origin_u_svg: 36.08, origin_v_svg: 160.42667, rotation_deg: 0, unit: 'svg-unit' } };
    const relative = buildGraph(shifted, source), raw = buildGraph({ ...input, draftTransform: null }, source);
    assert.deepEqual(relative.nodes.map(n => n.id), raw.nodes.map(n => n.id));
    for (let i = 0; i < raw.nodes.length; i++) {
      close(relative.nodes[i].x, raw.nodes[i].x - 36.08);
      close(relative.nodes[i].z, raw.nodes[i].z - 160.42667);
    }
    for (let i = 0; i < raw.edges.length; i++) {
      assert.equal(relative.edges[i].a, raw.edges[i].a); assert.equal(relative.edges[i].b, raw.edges[i].b);
      close(relative.edges[i].w, raw.edges[i].w);
    }
  }
});

test('unknown or invalid calibration is rejected instead of inventing a unit scale', () => {
  const t = registry.floors[0].draft_transform;
  for (const scale of [null, 0, -1, '1', NaN, Infinity]) assert.throws(() => metricTransformForReference(t, [0, 0, 100, 100], scale));
  assert.throws(() => svgToDraft([0, 0], { ...t, origin_u_svg: NaN }));
});
