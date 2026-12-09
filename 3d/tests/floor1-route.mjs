import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {Scene, Group} from 'three';
import {createRouteLayer} from '../src/route.js';

// Pass the 1F draft graph from the team checkout.
const graph = JSON.parse(await readFile(process.argv[2], 'utf8'));
const floor = {floor:1, building_id:graph.building_id, map_version:graph.map_version,
  coordinate_system_id:graph.coordinate_system_id};
const scene = new Scene();
const building = new Group();
scene.add(building);
const layer = createRouteLayer(scene, floor, () => {});
const overlay = scene.getObjectByName('navigation-route');
// Known route from the routing team's J01 acceptance record.
const ids = 'ENTRANCE-A-W F1-C-051 F1-C-001 F1-C-027 F1-C-028 F1-C-029 F1-C-011 F1-C-012 F1-C-013 F1-C-030 A118#door A118'.split(' ');
const path = ids.map(id => graph.nodes.find(n => n.id === id));
const length = path.slice(1).reduce((sum, n, i) => {
  const previous = path[i].id;
  return sum + graph.edges.find(e => e.a === previous && e.b === n.id || e.b === previous && e.a === n.id).w;
}, 0);
const route = {...floor, mode:'any', path, length, floors:[1], transitions:[]};
assert.equal(layer.render(route, graph, {active_floor:1}).status, 'success');
for (const [i, node] of path.slice(1).entries()) {
  const mesh = overlay.children[i], previous = path[i];
  const half = mesh.geometry.parameters.width / 2;
  const dx = half * Math.cos(mesh.rotation.y), dz = -half * Math.sin(mesh.rotation.y);
  assert.ok(Math.hypot(mesh.position.x-dx-previous.x,mesh.position.z-dz-previous.z) < 1e-8);
  assert.ok(Math.hypot(mesh.position.x+dx-node.x,mesh.position.z+dz-node.z) < 1e-8);
}
assert.equal(overlay.children.at(-1).name, 'A118');
const invalid = [
  [{...route,coordinate_system_id:'other'}, graph, 'MAP_MISMATCH'],
  [route, {...graph,map_version:'other'}, 'MAP_MISMATCH'],
  [route, {...graph,unit:'m'}, 'MAP_MISMATCH'],
  [{...route,path:[{...path[0],x:5}]}, graph, 'INVALID_NODE'],
  [{...route,path:[path[0],path.at(-1)]}, graph, 'INVALID_EDGE'],
  [{...route,length:0}, graph, 'INVALID_ROUTE'],
  [{...route,transitions:[{from:path[0].id,to:path[1].id,kind:'stair'}]}, graph, 'INVALID_ROUTE'],
];
for (const [r, g, code] of invalid) assert.equal(layer.render(r,g).error.code, code);
assert.equal(layer.render(route,graph,{active_floor:2}).error.code, 'FLOOR_NOT_LOADED');
assert.equal(overlay.children.at(-1).name, 'A118');
assert.equal(layer.render({...route,path:[path[0]],length:0},graph).status, 'success');
assert.equal(overlay.children.length,1);
assert.equal(layer.render(null,null).status,'success');
assert.equal(overlay.children.length,0);
layer.dispose();
assert.deepEqual(scene.children,[building]);
console.log('1F route passed: 11 segment endpoints, replacement, same-node, clear, errors and disposal.');
