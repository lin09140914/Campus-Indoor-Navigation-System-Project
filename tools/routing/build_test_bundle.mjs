// Only writes to the external temp directory supplied by run_position_matching_checks.py.
import fs from 'node:fs';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
const [repoArg,outArg]=process.argv.slice(2);
if(!repoArg||!outArg)throw new Error('usage: node build_test_bundle.mjs REPO TEMP_DIR');
const repo=fs.realpathSync(repoArg),out=fs.realpathSync(outArg);
const rel=path.relative(repo,out);
if(!rel||(!rel.startsWith('..'+path.sep)&&rel!=='..'&&!path.isAbsolute(rel)))throw new Error('Output must be outside checkout');
const {loadBuildingInputs,assembleBuilding,renderBuildingOutputs,requireVersionBump}=await import(pathToFileURL(path.join(repo,'tools/build-building-graph.mjs')).href);
const {config,sources}=loadBuildingInputs(repo);
const original=assembleBuilding(config,sources);
function save(bundle,folder){for(const [name,content] of Object.entries(renderBuildingOutputs(bundle))){const dest=path.join(out,folder,name);fs.mkdirSync(path.dirname(dest),{recursive:true});fs.writeFileSync(dest,content)}}
const test=structuredClone(config);
test.map_version=config.map_version+'-LOCAL-SIMULATION';
const nodes=new Map(original.graph.nodes.map(n=>[n.id,n]));
let added=0;
for(const c of test.connections){
 const a=nodes.get(c.a),b=nodes.get(c.b);
 if(!a||!b)throw Error('Unknown endpoints: '+c.id);
 if(a.floor===5||b.floor===5){if(c.status!=='blocked')throw Error('RF not blocked');continue;}
 if(c.status!=='pending')continue;
 const shaft=c.id.replace(/-F\d+-F\d+$/,'');
 if(shaft===c.id)throw Error('Cannot infer hypothetical shaft ID: '+c.id);
 Object.assign(c,{status:'confirmed',shaft_id:'LOCAL-SIM-'+shaft,same_shaft_confirmed:true,access_confirmed:true,
 w:Math.hypot(a.x-b.x,a.z-b.z)+(c.kind==='stair'?40:20),weight_basis:'SIMULATION ONLY: XZ distance + 40 stair / 20 elevator; SVG units, not measurements',
 reviewed_by:'LOCAL SIMULATION (not field reviewer)',reviewed_at:'2026-12-09T00:00:00Z',evidence:['HYPOTHETICAL TEST ONLY; no field evidence'],note:'LOCAL SIMULATION ONLY; never commit or use in production'});added++;
}
if(!added)throw Error('No pending 1F–4F pairs to test');
const hypothetical=assembleBuilding(test,sources);
requireVersionBump(original.manifest,hypothetical.manifest);
if(hypothetical.graph.edges.length!==original.graph.edges.length+added)throw Error('Unexpected edge count');
for(const e of hypothetical.graph.edges){const a=nodes.get(e.a),b=nodes.get(e.b);if(a.floor!==b.floor&&(a.floor===5||b.floor===5))throw Error('RF connected');}
save(original,'official');save(hypothetical,'hypothetical');
fs.writeFileSync(path.join(out,'assembly.LOCAL-SIMULATION.json'),JSON.stringify(test,null,2)+'\n');
console.log(`Actual builder: ${original.graph.nodes.length} nodes, ${original.graph.edges.length} official edges, ${added} newly simulated edges, ${hypothetical.graph.edges.length} total; RF blocked.`);
