import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {Scene, Vector3} from 'three';
import {createRouteLayer} from '../src/route.js';
import {findDraftRoute} from '../../examples/floor1-draft-route.mjs';

const data = new URL('../../data/', import.meta.url);
const json = async path => JSON.parse(await readFile(new URL(path, data), 'utf8'));
const starts = ['F1-C-003', 'F2-C-003', 'F3-C-003', 'F4-C-003', 'F5-STAIR-A-WEST'];
for (const [index, start] of starts.entries()) {
  const floor = index + 1;
  const dir = `drafts/floor-${floor}/`;
  const graph = await json(dir+'graph.json');
  const destinations = await json(dir+'destinations.json');
  const publicNodes = new Set(graph.nodes.filter(n => n.public_navigation !== false).map(n => n.id));
  const publicGraph = {...graph, nodes:graph.nodes.filter(n => publicNodes.has(n.id)),
    edges:graph.edges.filter(e => publicNodes.has(e.a) && publicNodes.has(e.b))};
  const record = await json(dir+'floors.pending.json');
  const svg = await readFile(new URL(`svg/floor-${floor}.svg`, data), 'utf8');
  const anchors = new Map();
  for (const tag of svg.matchAll(/<circle\b[^>]*>/g)) {
    const attrs = Object.fromEntries([...tag[0].matchAll(/([\w-]+)="([^"]*)"/g)].map(m=>[m[1],m[2]]));
    if (attrs['data-node-id']) anchors.set(attrs['data-node-id'],[+attrs.cx,+attrs.cy]);
  }
  const {building_id,map_version,coordinate_system_id} = record;
  assert.equal(destinations.map_version,map_version);
  assert.ok(svg.includes(`data-map-version="${map_version}"`));
  assert.equal(anchors.size,graph.nodes.length);
  const scene = new Scene();
  const modelFloor = {floor,building_id,map_version,coordinate_system_id,draft_transform:record.floors[0].draft_transform};
  const layer = createRouteLayer(scene,modelFloor,()=>{});
  const overlay = scene.getObjectByName('navigation-route');
  let maxError=0, reachable=0, unreachable=0;
  const checkPoint = (mesh, x, id) => {
    const v = mesh.localToWorld(new Vector3(x,0,0));
    const [u,w] = anchors.get(id);
    maxError = Math.max(maxError,Math.hypot(v.x-u,v.z-w));
    assert.ok(maxError<0.001, `Floor ${floor}, anchor ${id}: ${maxError}`);
  };
  for (const {node_id} of destinations.locations.filter(d => d.public_navigation !== false)) {
    const route = findDraftRoute(publicGraph,start,node_id);
    if (!route) {
      assert.equal(layer.render(null,graph).status,'success');
      assert.equal(overlay.children.length,0);
      unreachable++;
      continue;
    }
    const result=layer.render({...modelFloor,...route,mode:'any',floors:[floor],transitions:[]},graph,{active_floor:floor});
    assert.equal(result.status,'success',JSON.stringify(result.error));
    for (let i=1;i<route.path.length;i++) {
      const mesh = overlay.children[i-1];
      const half = mesh.geometry.parameters.width/2;
      checkPoint(mesh,-half,route.path[i-1].id);
      checkPoint(mesh,half,route.path[i].id);
    }
    checkPoint(overlay.children.at(-1),0,node_id);
    reachable++;
  }
  assert.ok(reachable>0);
  if (floor===5) {
    assert.ok(unreachable>0);
    assert.equal(findDraftRoute(publicGraph,start,'F5-STAIR-A-EAST'),null);
    const east=findDraftRoute(publicGraph,'F5-STAIR-A-EAST','F5-STAIR-A-EAST');
    const eastRoute = {...modelFloor,...east,mode:'any',floors:[5],transitions:[]};
    assert.equal(layer.render(eastRoute,graph).status,'success');
    const wrongOrigin = {...graph.draft_transform,origin_u_svg:0};
    assert.equal(layer.render(eastRoute,{...graph,draft_transform:wrongOrigin}).error.code,'MAP_MISMATCH');
    assert.equal(layer.render(eastRoute,graph,{active_floor:4}).error.code,'FLOOR_NOT_LOADED');
    checkPoint(overlay.children.at(-1),0,'F5-STAIR-A-EAST');
  }
  console.log(`${floor}F: ${reachable} reachable, ${unreachable} unreachable, max endpoint error ${maxError.toExponential(3)} SVG units`);
  layer.dispose();
}
