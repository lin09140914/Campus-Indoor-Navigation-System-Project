// Run with no arguments for the shipped bundle, or pass an isolated 1F–4F test bundle.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {resolve, join} from 'node:path';
import {Scene, Vector3} from 'three';
import {createRouteLayer} from '../src/route.js';
import {findBuildingDraftRoute} from '../../tools/building-route-check.mjs';

const directory = resolve(process.argv[2] ?? 'app/src/main/assets/navigation');
const read = name => readFileSync(join(directory, name), 'utf8');
const json = name => JSON.parse(read(name));
const graph = json('graph.json');
const registry = json('floors.pending.json');
const mapping = new Map(json('node_map.json').entries.map(entry => [entry.node_id, entry.svg_anchor_id]));
const publicNodes = new Set(graph.nodes.filter(node => node.public_navigation !== false).map(node => node.id));
const publicGraph = {...graph, nodes: graph.nodes.filter(node => publicNodes.has(node.id)),
  edges: graph.edges.filter(edge => publicNodes.has(edge.a) && publicNodes.has(edge.b))};
const floors = registry.floors.map(record => {
  const anchors = new Map();
  for (const [tag] of read(record.svg).matchAll(/<circle\b[^>]*>/g)) {
    const attr = Object.fromEntries([...tag.matchAll(/([\w-]+)="([^"]*)"/g)].map(m => [m[1], m[2]]));
    if (attr.id) anchors.set(attr.id, [Number(attr.cx), Number(attr.cy)]);
  }
  const scene = new Scene();
  const floor = {building_id: registry.building_id, map_version: registry.map_version,
    coordinate_system_id: registry.coordinate_system_id, floor: record.floor, draft_transform: record.draft_transform};
  return {floor, anchors, layer: createRouteLayer(scene, floor, () => {}), overlay: scene.getObjectByName('navigation-route')};
});

function checkPoint(mesh, localX, node, anchors) {
  const point = mesh.localToWorld(new Vector3(localX, 0, 0));
  const [x, z] = anchors.get(mapping.get(node.id));
  assert.ok(Math.hypot(point.x-x, point.z-z) < 0.001, node.id);
}

function verify(route) {
  for (const {floor, anchors, layer, overlay} of floors) {
    const result = layer.render(route, graph, {active_floor: floor.floor});
    assert.equal(result.status, 'success', JSON.stringify(result.error));
    assert.equal(result.on_route, route.floors.includes(floor.floor));
    let index = 0;
    for (const [i, to] of route.path.entries()) {
      if (!i) continue;
      const from = route.path[i-1];
      if (from.floor !== to.floor) {
        const here = [from, to].find(n => n.floor === floor.floor);
        if (!here) continue;
        const mesh = overlay.children[index++];
        assert.equal(mesh.name, 'transfer-' + here.id);
        const step = route.transitions.find(t => t.from === from.id && t.to === to.id);
        assert.equal(mesh.geometry.parameters.thetaSegments, step.kind === 'stair' ? 3 : 32);
        checkPoint(mesh, 0, here, anchors);
      } else if (from.floor === floor.floor && (from.x !== to.x || from.z !== to.z)) {
        const mesh = overlay.children[index++];
        const half = mesh.geometry.parameters.width/2;
        checkPoint(mesh, -half, from, anchors);
        checkPoint(mesh, half, to, anchors);
      }
    }
    const endpoints = route.path.length === 1 ? route.path : [route.path[0],route.path.at(-1)];
    for (const n of endpoints.filter(p => p.floor === floor.floor)) checkPoint(overlay.children[index++], 0, n, anchors);
    assert.equal(overlay.children.length, index);
    assert.equal(result.transfers.length, overlay.children.filter(c => c.name.startsWith('transfer-')).length);
  }
}

const destinations = json('destinations.json').locations.filter(d => d.public_navigation !== false);
let reachable = 0, unreachable = 0;
for (const destination of destinations) {
  const route = findBuildingDraftRoute(publicGraph, 'F1-C-003', destination.node_id);
  if (route) { verify(route); reachable++; }
  else unreachable++;
}
assert.equal(reachable, 134);
assert.equal(unreachable, 19);
for (const mode of ['any', 'stair', 'elev']) {
  for (const [from, to] of [['F1-C-003','A417'], ['A417','F1-C-003']]) {
    const route = findBuildingDraftRoute(publicGraph, from, to, mode);
    assert.equal(route.transitions.length, 3);
    verify(route);
    assert.equal(floors[0].layer.render({...route, transitions: []}, graph).error.code, 'INVALID_ROUTE');
  }
  assert.equal(findBuildingDraftRoute(publicGraph,'F1-C-003','F5-STAIR-A-EAST',mode), null);
}
for (const {layer, overlay} of floors) {
  assert.equal(layer.render(null, null).status, 'success');
  assert.equal(overlay.children.length, 0);
  layer.dispose();
}
console.log(graph.map_version, {reachable, unreachable, crossFloor: '1F–4F both directions passed'});
