import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { loadBuildingInputs, assembleBuilding, validateBuildingDocuments, renderBuildingOutputs, buildingReport, requireVersionBump } from './build-building-graph.mjs';
import { findBuildingDraftRoute } from './building-route-check.mjs';
import { buildGraph, renderOutputs } from './build-floor1-graph.mjs';

const baseline=loadBuildingInputs();
// Original unrestricted geometry and hypothetical confirmations are fixtures only.
// Actual published public routes are tested against the real baseline separately.
const fresh=()=>{
  const input=structuredClone(baseline);
  for(const c of input.config.connections)if(c.status!=='blocked')Object.assign(c,{status:'pending',shaft_id:null,same_shaft_confirmed:false,access_confirmed:false,w:null,weight_basis:null});
  for(const source of input.sources){
    const annotations=JSON.parse(fs.readFileSync(new URL(`../data/drafts/floor-${source.graph.floor}/annotations.json`,import.meta.url),'utf8'));
    annotations.siteSurvey=null;
    source.graph=buildGraph(annotations,source.svg);
    const output=renderOutputs(annotations,source.graph);
    source.destinations=JSON.parse(output['destinations.json']);
  }
  return input;
};
function confirm(config, predicate=()=>true){
  for(const connection of config.connections.filter(c=>c.status==='pending'&&predicate(c))){
    // Synthetic confirmation and costs exist only in memory for tests, never in the real pairing table.
    Object.assign(connection,{status:'confirmed',shaft_id:'TEST-'+connection.id.split('-F')[0],same_shaft_confirmed:true,access_confirmed:true,
      w:connection.kind==='stair'?100:50,weight_basis:'synthetic integration fixture; not measured',reviewed_by:'test fixture',reviewed_at:'2026-12-05T00:00:00Z',evidence:['SYNTHETIC TEST ONLY']});
  }
}
const build=input=>assembleBuilding(input.config,input.sources);
function distances(graph,from,mode){
  const adj=new Map(graph.nodes.map(n=>[n.id,[]]));
  for(const e of graph.edges){
    if(mode==='stair'&&e.kind==='elev'||mode==='elev'&&e.kind==='stair')continue;
    adj.get(e.a).push([e.b,e.w]);adj.get(e.b).push([e.a,e.w]);
  }
  const distance=new Map(graph.nodes.map(n=>[n.id,Infinity]));distance.set(from,0);
  const remaining=new Set(distance.keys());
  while(remaining.size){
    const next=[...remaining].reduce((a,b)=>distance.get(a)<=distance.get(b)?a:b);
    remaining.delete(next);if(!Number.isFinite(distance.get(next)))break;
    for(const [id,w]of adj.get(next))if(distance.get(next)+w<distance.get(id))distance.set(id,distance.get(next)+w);
  }
  return distance;
}

test('real surveyed bundle enables only confirmed public pairs and preserves dimensions',()=>{
  const input=structuredClone(baseline),before=structuredClone(input.sources),bundle=build(input),report=buildingReport(bundle);
  assert.equal(bundle.graph.nodes.length,540);assert.equal(bundle.graph.edges.length,516);
  assert.equal(bundle.mapping.entries.length,540);assert.equal(bundle.destinations.locations.length,184);
  assert.equal(bundle.manifest.enabled_connections.length,11);assert.equal(bundle.manifest.pending_connections.length,4);assert.equal(bundle.manifest.blocked_connections.length,3);
  assert.ok(report.connected_components.length>6);assert.equal(report.cross_floor_readiness,'partial');
  assert.ok(report.representative_floor_reachability.some(r=>r.reachable));
  assert.ok(!report.representative_floor_reachability.some(r=>(r.from_floor===5||r.to_floor===5)&&r.reachable));
  assert.deepEqual(input.sources,before);
  for(let i=0;i<5;i++){
    const source=before[i].floors.floors[0],floor=bundle.floors.floors[i];
    assert.deepEqual(floor,{...source,svg:`svg/floor-${i+1}.svg`});
    const expected=before[i].svg.replace(/data-map-version="[^"]+"/,`data-map-version="${input.config.map_version}"`).replace(/data-graph="[^"]+"/,'data-graph="../graph.json"');
    assert.equal(bundle.svgs[floor.svg],expected);
  }
  for(const [file,content]of Object.entries(renderBuildingOutputs(bundle)))assert.equal(fs.readFileSync(new URL('../data/drafts/building/bundle/'+file,import.meta.url),'utf8').replace(/\r\n?/g,'\n'),content);
});

for(const kind of ['stair','elev'])test(`one confirmed ${kind} pair can be integrated while the rest remain pending`,()=>{
  const input=fresh();confirm(input.config,c=>c.kind===kind&&c.a===`F1-${kind==='stair'?'STAIR':'ELEV'}-A-EAST`);
  const bundle=build(input),graph=bundle.graph;
  assert.equal(bundle.manifest.enabled_connections.length,1);
  for(const mode of ['any','stair','elev']){
    const route=findBuildingDraftRoute(graph,'A125','A211',mode);
    if(mode!=='any'&&mode!==kind){assert.equal(route,null);continue;}
    assert.ok(route);assert.deepEqual(route.floors,[1,2]);assert.equal(route.mode,mode);
    assert.equal(route.transitions.length,1);assert.equal(route.transitions[0].kind,kind);
    assert.ok(Math.abs(route.length-distances(graph,'A125',mode).get('A211'))<1e-7);
  }
  assert.equal(findBuildingDraftRoute(graph,'A125','A417'),null);
  assert.equal(findBuildingDraftRoute(graph,'A125','F5-STAIR-A-EAST'),null);
});

test('synthetic full pairing: every 1F-4F destination pair matches independent Dijkstra',()=>{
  const input=fresh();confirm(input.config);
  const {graph,destinations}=build(input),locations=destinations.locations.filter(l=>l.floor!==5);
  assert.equal(graph.edges.filter(e=>e.kind!=='walk').length,15);
  const edgeIndex=new Map(graph.edges.map(e=>[JSON.stringify([e.a,e.b].sort()),e]));
  for(const from of locations){
    const expected=distances(graph,from.node_id,'any');
    for(const to of locations){
      const route=findBuildingDraftRoute(graph,from.node_id,to.node_id);
      assert.ok(route,`${from.node_id} -> ${to.node_id}`);
      assert.ok(Math.abs(route.length-expected.get(to.node_id))<1e-7);
      let total=0;
      for(let i=1;i<route.path.length;i++)total+=edgeIndex.get(JSON.stringify([route.path[i-1].id,route.path[i].id].sort())).w;
      assert.ok(Math.abs(total-route.length)<1e-7);
      assert.equal(route.transitions.length,route.path.slice(1).filter((n,i)=>n.floor!==route.path[i].floor).length);
    }
  }
  for(const mode of ['stair','elev'])for(const from of ['A125','A211','A309','A417']){
    const expected=distances(graph,from,mode);
    for(const to of ['B101','B201','B301','B401']){
      const route=findBuildingDraftRoute(graph,from,to,mode);
      assert.ok(route);assert.ok(Math.abs(route.length-expected.get(to))<1e-7);
      assert.ok(route.transitions.every(t=>t.kind===mode));
    }
  }
  assert.equal(findBuildingDraftRoute(graph,'A125','F5-RF-MACHINE'),null);
  assert.equal(findBuildingDraftRoute(graph,'F5-STAIR-A-WEST','F5-STAIR-A-EAST'),null);
});

test('confirmed flags cannot substitute for access evidence, explicit test costs or RF policy',()=>{
  for(const property of ['same_shaft_confirmed','access_confirmed','shaft_id','reviewed_by','reviewed_at','evidence','w','weight_basis']){
    const input=fresh();confirm(input.config,c=>c.id===input.config.connections[0].id);
    input.config.connections[0][property]=property==='evidence'?[]:null;
    assert.throws(()=>build(input),/確認|成本/,property);
  }
  for(const w of [0,-1,NaN,Infinity,'100']){
    const input=fresh();confirm(input.config,c=>c.id===input.config.connections[0].id);input.config.connections[0].w=w;
    assert.throws(()=>build(input),/成本/);
  }
  const rf=fresh();Object.assign(rf.config.connections.find(c=>c.status==='blocked'),{status:'confirmed',same_shaft_confirmed:true,access_confirmed:true,w:100});
  assert.throws(()=>build(rf),/RF/);
  const pending=fresh();pending.config.connections[0].w=100;assert.throws(()=>build(pending),/假權重/);
});

test('duplicate pairs, type mismatches and conflicting shaft assignments are rejected',()=>{
  const duplicate=fresh();duplicate.config.connections.push({...duplicate.config.connections[0],id:'OTHER-ID'});assert.throws(()=>build(duplicate),/重複/);
  const wrong=fresh();wrong.config.connections[0].a='A125';assert.throws(()=>build(wrong),/設施類型/);
  const conflict=fresh();confirm(conflict.config);conflict.config.connections[1].shaft_id='WRONG-SHAFT';assert.throws(()=>build(conflict),/不同設施/);
  const unknown=fresh();unknown.config.connections[0].b='F5-INVENTED-ELEVATOR';assert.throws(()=>build(unknown),/無效/);
});

test('input hash/coordinate drift and output anchor/edge corruption fail validation',()=>{
  const changed=fresh();changed.sources[0].svg+='\n';assert.throws(()=>build(changed),/雜湊/);
  const wrongSystem=fresh();wrongSystem.sources[0].graph.coordinate_system_id='OTHER';assert.throws(()=>build(wrongSystem),/不相容/);
  const stale=fresh();stale.sources[0].mapping.map_version='STALE';assert.throws(()=>build(stale),/版本不同/);
  const shifted=fresh();shifted.sources[1].floors.floors[0].draft_transform.origin_u_svg=10;assert.throws(()=>build(shifted),/轉換不同/);
  const bundle=build(fresh());bundle.mapping.entries[0].floor=2;
  assert.throws(()=>validateBuildingDocuments(bundle,bundle.svgs),/Mapping/);
  const wall=build(fresh());wall.graph.edges.push({a:'A125',b:'A211',w:1000,kind:'walk'});
  assert.throws(()=>validateBuildingDocuments(wall,wall.svgs),/跨層 Edge/);
  const blocked=build(fresh());blocked.graph.edges.push({a:'F4-STAIR-A-EAST',b:'F5-STAIR-A-EAST',w:1000,kind:'stair'});
  assert.throws(()=>validateBuildingDocuments(blocked,blocked.svgs),/RF 待現勘/);
  const duplicate=build(fresh());duplicate.graph.nodes.push({...duplicate.graph.nodes[0],id:'DUPLICATE-COORDINATE'});
  assert.throws(()=>validateBuildingDocuments(duplicate,duplicate.svgs),/座標重複/);
});

test('assembly edits require a new delivery version rather than silently reusing cached metadata',()=>{
  const original=build(fresh()).manifest,input=fresh();input.config.connections[0].note+=' additional evidence pending';
  const next=build(input).manifest;
  assert.throws(()=>requireVersionBump(original,next),/遞增/);
  assert.doesNotThrow(()=>requireVersionBump(original,{...next,map_version:next.map_version+'-next'}));
  assert.doesNotThrow(()=>requireVersionBump(original,original));
});

test('route check output keeps the agreed fields, transitions and start-equals-goal semantics',()=>{
  const {graph}=build(fresh());
  assert.deepEqual(findBuildingDraftRoute(graph,'missing','A125'),null);
  const route=findBuildingDraftRoute(graph,'A125','A125','elev');
  assert.deepEqual(Object.keys(route),['building_id','map_version','coordinate_system_id','mode','path','length','floors','transitions']);
  assert.equal(route.length,0);assert.deepEqual(route.floors,[1]);assert.deepEqual(route.transitions,[]);
  assert.throws(()=>findBuildingDraftRoute(graph,'A125','A125','invalid'),/mode/);
});
