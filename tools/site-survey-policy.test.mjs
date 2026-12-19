import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { loadBuildingInputs, assembleBuilding, validateBuildingDocuments } from './build-building-graph.mjs';
import { findBuildingDraftRoute } from './building-route-check.mjs';
import { buildGraph } from './build-floor1-graph.mjs';

const input=loadBuildingInputs(), bundle=assembleBuilding(input.config,input.sources);
const read=p=>fs.readFileSync(new URL('../'+p,import.meta.url),'utf8');

test('five field diagrams retain all 66 observations, uncertainty distinctions and provenance',()=>{
  const survey=JSON.parse(read('data/site-surveys/eng5/2026-12-11/findings.json'));
  assert.equal(survey.reported_by,'金昊');
  assert.equal(survey.baseline_revision,'ba3599c');
  assert.deepEqual(survey.floors.map(f=>f.observations.length),[22,8,12,12,12]);
  const records=new Map(survey.floors.flatMap(f=>f.observations.map(o=>[`F${f.floor}-${o.marker}`,o])));
  assert.equal(records.size,66);
  for(const floor of survey.floors)for(const finding of floor.observations)for(const id of finding.svg_ids){
    const tag=input.sources[floor.floor-1].svg.match(new RegExp(`<[^>]+\\bid="${id}"[^>]*>`))?.[0];
    assert.ok(tag,`F${floor.floor}-${finding.marker}: ${id}`);
    assert.ok(tag.includes(`data-survey-ref="F${floor.floor}-${finding.marker}"`),id);
    assert.ok(tag.includes(`data-site-status="${finding.status}"`),id);
  }
  for(const source of input.sources)for(const rule of source.graph.site_access.node_rules){
    for(const ref of rule.evidence){
      const finding=records.get(ref.split('#')[1]);
      assert.ok(finding?.node_ids.includes(rule.node_id));
      assert.equal(rule.status,finding.status);
    }
    assert.ok(source.svg.includes(`data-access-status="${rule.status}"`));
  }
  assert.equal(records.get('F1-R2').status,'confirmed_with_inference');
  assert.equal(records.get('F4-E3').status,'not_reported');
  assert.equal(records.get('F5-R19').status,'unconfirmed_on_site');
});

test('11 public cross-floor pairs work in all three routing modes with explicit provisional costs',()=>{
  const enabled=bundle.manifest.enabled_connections;
  assert.equal(enabled.length,11);
  assert.equal(enabled.filter(c=>c.kind==='stair').length,8);
  assert.equal(enabled.filter(c=>c.kind==='elev').length,3);
  for(const pair of enabled){
    assert.equal(pair.w,100);assert.match(pair.weight_basis,/provisional/);
    assert.equal(pair.reviewed_by,'金昊');assert.equal(pair.evidence.length,2);
  }
  for(const mode of ['any','stair','elev']){
    const route=findBuildingDraftRoute(bundle.graph,'A111','A417',mode);
    assert.ok(route,mode);assert.deepEqual(route.floors,[1,2,3,4]);
    assert.equal(route.transitions.length,3);
    if(mode!=='any')assert.ok(route.transitions.every(t=>t.kind===mode));
  }
  assert.ok(bundle.manifest.pending_connections.some(c=>c.id==='PAIR-STAIR-B-WEST-F3-F4'));
  assert.equal(enabled.some(c=>c.id.includes('ELEV-A-WEST')),false);
});

test('locked entrances, freight lifts and non-public interiors cannot be reached via a detour',()=>{
  const blocked=['ENTRANCE-A-W','ENTRANCE-A-SW','F1-STAIR-WEST-ANNEX','TEMP-A119-S','B103',
    'A304','F3-MACHINE-A304-ACCESS',...Array.from({length:4},(_,i)=>`F${i+1}-ELEV-A-WEST`)];
  for(const id of blocked){
    assert.equal(bundle.graph.nodes.find(n=>n.id===id).public_navigation,false,id);
    assert.ok(!bundle.graph.edges.some(e=>e.a===id||e.b===id),id);
    assert.equal(findBuildingDraftRoute(bundle.graph,'A111',id),null,id);
  }
  assert.equal(bundle.graph.nodes.some(n=>n.id==='A302'),false);
  assert.equal(bundle.destinations.locations.find(l=>l.id==='L_A124-1').node_id,'A124');
  assert.equal(bundle.destinations.locations.find(l=>l.id==='L_A306-1').node_id,'A306');
});

test('conditional gates are not interpreted as always open and RF stops at the locked lobby door',()=>{
  const f1=input.sources[0].graph, rf=input.sources[4].graph;
  assert.ok(f1.site_access.excluded_edges.some(e=>e.evidence.some(r=>r.endsWith('#F1-G1'))));
  assert.ok(f1.site_access.excluded_edges.some(e=>e.evidence.some(r=>r.endsWith('#F1-G2'))));
  assert.equal(findBuildingDraftRoute(f1,'A125','A111'),null);
  assert.equal(rf.vertical_access.elevator_reachability,'not_served');
  assert.equal(rf.vertical_access.cross_floor_enabled,false);
  assert.ok(!rf.nodes.some(n=>n.type==='elev'));
  assert.equal(findBuildingDraftRoute(rf,'F5-STAIR-A-EAST','F5-STAIR-B-WEST'),null);
  assert.equal(findBuildingDraftRoute(rf,'F5-STAIR-A-WEST','F5-STAIR-A-EAST'),null);
  for(const node of rf.nodes)assert.equal(findBuildingDraftRoute(bundle.graph,'A111',node.id),null);
});

test('real bundle A* agrees with independent Dijkstra for every destination pair and mode',()=>{
  const {graph,destinations}=bundle;
  for(const mode of ['any','stair','elev']){
    const adj=new Map(graph.nodes.map(n=>[n.id,[]]));
    for(const e of graph.edges){
      if(mode==='stair'&&e.kind==='elev'||mode==='elev'&&e.kind==='stair')continue;
      adj.get(e.a).push([e.b,e.w]);adj.get(e.b).push([e.a,e.w]);
    }
    for(const from of destinations.locations){
      const distances=new Map([[from.node_id,0]]),visited=new Set();
      while(true){
        let next=null,best=Infinity;
        for(const [id,value]of distances)if(!visited.has(id)&&value<best){next=id;best=value;}
        if(next===null)break;visited.add(next);
        for(const [id,w]of adj.get(next))if(best+w<(distances.get(id)??Infinity))distances.set(id,best+w);
      }
      for(const to of destinations.locations){
        const route=findBuildingDraftRoute(graph,from.node_id,to.node_id,mode),distance=distances.get(to.node_id);
        if(distance===undefined)assert.equal(route,null,`${mode}: ${from.node_id} -> ${to.node_id}`);
        else{assert.ok(route);assert.ok(Math.abs(route.length-distance)<1e-7);}
      }
    }
  }
});

test('re-enabling a freight pair, a blocked public node or an unsupported profile is rejected',()=>{
  const changed=structuredClone(input),c=changed.config.connections.find(c=>c.id==='PAIR-ELEV-A-WEST-F1-F2');
  Object.assign(c,{status:'confirmed',shaft_id:'ENG5-ELEV-A-WEST',same_shaft_confirmed:true,access_confirmed:true,w:100,weight_basis:'test'});
  assert.throws(()=>assembleBuilding(changed.config,changed.sources),/公開通行/);
  const forged=structuredClone(bundle);
  forged.graph.edges.push({a:'A111',b:'B103',w:10000,kind:'walk'});
  assert.throws(()=>validateBuildingDocuments(forged,forged.svgs),/公開通行/);
  const a=JSON.parse(read('data/drafts/floor-1/annotations.json'));
  a.siteSurvey.profile='assume_always_open';
  assert.throws(()=>buildGraph(a,read(a.source.path)),/公開通行設定/);
});
