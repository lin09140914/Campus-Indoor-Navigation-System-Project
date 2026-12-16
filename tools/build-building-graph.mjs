// Compose independently validated floor drafts; no measurement, coordinate or Android changes.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { normalizeText } from './build-floor1-graph.mjs';
import { findBuildingDraftRoute } from './building-route-check.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
export const inputPath = 'data/drafts/building/assembly.json';
export const outputDir = 'data/drafts/building/bundle';
const json = value => JSON.stringify(value, null, 2) + '\n';
const hash = value => crypto.createHash('sha256').update(value).digest('hex');
const pair = (a, b) => JSON.stringify([a, b].sort());
const finite = value => typeof value === 'number' && Number.isFinite(value);
const text = value => typeof value === 'string' && Boolean(value.trim());
const require = (ok, message) => { if (!ok) throw new Error(message); };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

function attributes(source) {
  return Object.fromEntries([...source.matchAll(/([\w:.-]+)\s*=\s*"([^"]*)"/g)].map(m => [m[1],
    m[2].replace(/&(amp|quot|lt|gt|apos);/g, (_, entity) => ({ amp: '&', quot: '"', lt: '<', gt: '>', apos: "'" }[entity]))]));
}

export function loadBuildingInputs(workspace = root) {
  const config = JSON.parse(fs.readFileSync(path.join(workspace, inputPath), 'utf8'));
  const sources = config.floors.map(floor => {
    const directory = `data/drafts/floor-${floor}`;
    const read = name => JSON.parse(fs.readFileSync(path.join(workspace, directory, name), 'utf8'));
    const graph = read('graph.json');
    return { graph, mapping: read('node_map.json'), destinations: read('destinations.json'),
      floors: read('floors.pending.json'), svg: normalizeText(fs.readFileSync(path.join(workspace, graph.source.path), 'utf8')),
      source_paths: ['graph.json', 'node_map.json', 'destinations.json', 'floors.pending.json'].map(name => `${directory}/${name}`) };
  });
  return { config, sources };
}

// Shared by the assembler and the separate bundle validator; all transforms stay per-floor.
export function validateBuildingDocuments({ graph, mapping, destinations, floors }, svgs) {
  for (const document of [graph, mapping, destinations, floors]) {
    require(document.building_id === graph.building_id && document.map_version === graph.map_version, '全棟資料版本／建築 ID 不一致。');
  }
  require(graph.status === 'draft' && graph.unit === 'svg-unit' && floors.coordinate_system_id === graph.coordinate_system_id,
    '整合包必須保留原圖面單位、草稿狀態及共同座標系統。');
  require(!('svg_transform' in graph) && !('draft_transform' in graph), '全棟 Graph 不可誤用單一樓層轉換。');
  const floorMap = new Map(), nodes = new Map(), positions = new Set(), edges = new Set();
  for (const floor of floors.floors) {
    require(Number.isInteger(floor.floor) && !floorMap.has(floor.floor), '全棟 Floor ID 重複／無效。');
    require(floor.svg === `svg/floor-${floor.floor}.svg`, '整合包 SVG 必須使用相對包內路徑。');
    const svg = svgs[floor.svg]; require(typeof svg === 'string', `整合包缺少 SVG：${floor.svg}`);
    const attrs = attributes(svg.match(/<svg\b([^>]*)>/)?.[1] ?? '');
    require(attrs['data-building-id'] === graph.building_id && attrs['data-map-version'] === graph.map_version && Number(attrs['data-floor']) === floor.floor,
      '整合包 SVG 根屬性與資料不符。');
    require(attrs['data-origin-reference'] === 'ENG5_ORIGIN_F1_VIEWBOX_TOP_LEFT', '不得另設世界原點。');
    floorMap.set(floor.floor, { ...floor, svg_source: svg });
  }
  for (const node of graph.nodes) {
    require(text(node.id) && !nodes.has(node.id) && floorMap.has(node.floor) && finite(node.x) && finite(node.z) && ['walk','door','stair','elev'].includes(node.type), '全棟 Node ID、座標、樓層或類型無效。');
    const coordinate = JSON.stringify([node.floor, node.x, node.z]);
    require(!positions.has(coordinate), '全棟同樓層節點座標重複。'); positions.add(coordinate); nodes.set(node.id, node);
  }
  require(nodes.size > 0, '全棟 Graph 不可空白。');
  for (const edge of graph.edges) {
    const a = nodes.get(edge.a), b = nodes.get(edge.b), key = pair(edge.a, edge.b);
    require(a && b && a !== b && !edges.has(key), '全棟 Edge 端點不存在、自連線或重複。'); edges.add(key);
    require(a.public_navigation!==false && b.public_navigation!==false, 'Edge 不可連到現勘封鎖／非公開通行節點。');
    require(finite(edge.w) && edge.w > 0 && edge.w + 1e-8 >= Math.hypot(a.x-b.x, a.z-b.z), 'Edge 權重須為有限正值，且不小於 XZ 直線距離。');
    require(['walk','stair','elev'].includes(edge.kind), 'Edge 類型無效。');
    if (a.floor !== b.floor) {
      require(['stair','elev'].includes(edge.kind) && a.type === edge.kind && b.type === edge.kind, '跨層 Edge 必須連到同類樓梯／電梯節點。');
      require(![a,b].some(n => floorMap.get(n.floor).vertical_access?.cross_floor_enabled === false), 'RF 待現勘，禁止跨層接入。');
      require(edge.kind !== 'stair' || Math.abs(a.floor-b.floor) === 1, '樓梯配對須逐層登記。');
    } else require(edge.kind === 'walk', '單層來源連線應為 walk。');
  }
  const rf = floorMap.get(5);
  require(rf?.vertical_access?.cross_floor_enabled === false && ['unknown','not_served'].includes(rf.vertical_access.elevator_reachability), '整合包必須保留 RF 通行限制。');
  require(same(graph.vertical_access, rf.vertical_access), 'RF Graph／Floor 通行狀態不同。');
  require(!graph.nodes.some(n => n.floor === 5 && n.type === 'elev'), '不得補造 RF 電梯節點。');
  const mapped = new Set(), anchors = new Set();
  const circles = new Map([...floorMap].map(([id, floor]) => [id,
    new Map([...floor.svg_source.matchAll(/<circle\b([^>]*)\/?\s*>/g)].map(m => { const a=attributes(m[1]); return [a.id,a]; }))]));
  for (const entry of mapping.entries) {
    const node = nodes.get(entry.node_id), floor = floorMap.get(entry.floor);
    require(node && floor && node.floor === entry.floor && !mapped.has(node.id), '全棟 Mapping 節點／樓層重複或不符。');
    const scoped = JSON.stringify([entry.floor, entry.svg_anchor_id]);
    require(!anchors.has(scoped), '同層錨點重複；不同 SVG 可使用相同局部 ID。'); anchors.add(scoped); mapped.add(node.id);
    const anchor = circles.get(entry.floor).get(entry.svg_anchor_id);
    require(anchor?.['data-node-id'] === node.id && finite(Number(anchor.cx)) && finite(Number(anchor.cy)), 'Mapping 缺少正確 SVG 錨點。');
    const t=floor.draft_transform, u=Number(anchor.cx),v=Number(anchor.cy),angle=t.rotation_deg*Math.PI/180;
    require(finite(t.origin_u_svg) && finite(t.origin_v_svg) && finite(t.rotation_deg) && t.unit === 'svg-unit', '每層須保留有限的草稿轉換。');
    const du=u-t.origin_u_svg,dv=v-t.origin_v_svg;
    require(Math.hypot(du*Math.cos(angle)-dv*Math.sin(angle)-node.x,du*Math.sin(angle)+dv*Math.cos(angle)-node.z)<1e-4, '錨點反向對應與 Graph 不符。');
  }
  require(mapped.size === nodes.size, 'Mapping 未涵蓋全部節點。');
  const locations = new Set();
  for (const location of destinations.locations) {
    const node = nodes.get(location.node_id);
    require(text(location.id) && !locations.has(location.id) && text(location.name) && node?.floor === location.floor && ['room','entrance','facility','stair','elev','other'].includes(location.category), 'Destination ID、類型或節點引用無效。');
    locations.add(location.id);
  }
  return nodes;
}

export function assembleBuilding(config, sources) {
  require(config.version === 1 && text(config.map_version) && /^[A-Za-z0-9._-]+$/.test(config.map_version) && text(config.building_id) && text(config.coordinate_system_id), '整合設定缺少必要識別欄位或版本格式無效。');
  require(same(config.floors, [1,2,3,4,5]) && sources.length === 5, '整合範圍須完整涵蓋 1F～RF。');
  require(config.cost_policy?.unit === 'svg-unit' && config.cost_policy.status === 'integration_test_only', '目前整合只沿用 SVG 單位，不得冒填公尺比例。');
  require(Array.isArray(config.connections), '整合設定缺少跨層配對清單。');
  const common={building_id:config.building_id,map_version:config.map_version};
  const graph={...common,coordinate_system_id:config.coordinate_system_id,status:'draft',unit:'svg-unit',
    integration_status:'awaiting_confirmed_connections',cost_policy:config.cost_policy,nodes:[],edges:[]};
  const mapping={...common,entries:[]},destinations={...common,locations:[]};
  const floors={...common,coordinate_system_id:config.coordinate_system_id,status:'integration-test-draft',floors:[]};
  const manifest={...common,status:'draft',assembly_sha256:hash(json(config)),input_hash_format:'canonical_json_utf8_lf_two_space_indent',sources:[],enabled_connections:[],pending_connections:[],blocked_connections:[]};
  const svgs={},sourceVersions=new Set();
  for (const [index,source] of sources.entries()) {
    const g=source.graph, floor=config.floors[index];
    require(g.floor === floor && g.building_id === config.building_id && g.coordinate_system_id === config.coordinate_system_id && g.unit === 'svg-unit', '單層來源樓層／單位／座標系統不相容。');
    require(hash(source.svg) === g.source.sha256, '單層 SVG 來源雜湊不符，請先同步原始圖資。');
    require(source.floors.floors.length === 1 && source.floors.floors[0].floor === floor, '單層 Floor 模板不符。');
    require(g.nodes.every(n=>n.floor===floor) && source.floors.coordinate_system_id === g.coordinate_system_id, '單層來源含其他樓層節點或不同座標系統。');
    require(same(source.floors.floors[0].draft_transform,g.draft_transform) && same(source.floors.floors[0].svg_transform,g.svg_transform), '單層 Floor 與 Graph 轉換不同。');
    for (const doc of [source.mapping,source.destinations,source.floors]) require(doc.map_version === g.map_version && doc.building_id === g.building_id, '單層來源跨資料版本不同。');
    const attrs=attributes(source.svg.match(/<svg\b([^>]*)>/)?.[1]??'');
    require(attrs['data-map-version'] === g.map_version && Number(attrs['data-floor']) === floor && attrs['data-building-id'] === g.building_id, '單層 SVG 版本／樓層不符。');
    require(!g.edges.some(e => !g.nodes.some(n => n.id===e.a) || !g.nodes.some(n => n.id===e.b) || e.kind!=='walk'), '單層來源含未知端點或非 walk 邊。');
    sourceVersions.add(g.map_version);
    graph.nodes.push(...structuredClone(g.nodes));graph.edges.push(...structuredClone(g.edges));
    mapping.entries.push(...structuredClone(source.mapping.entries));destinations.locations.push(...structuredClone(source.destinations.locations));
    const row=structuredClone(source.floors.floors[0]);row.svg=`svg/floor-${floor}.svg`;floors.floors.push(row);
    if(floor===5)graph.vertical_access=structuredClone(g.vertical_access);
    // Only delivery metadata changes in these copies; source geometry, transforms and elevations stay intact.
    svgs[row.svg]=source.svg.replace(/data-map-version="[^"]+"/,`data-map-version="${config.map_version}"`).replace(/data-graph="[^"]+"/,'data-graph="../graph.json"');
    manifest.sources.push({floor,source_map_version:g.map_version,source_svg:g.source.path,source_svg_sha256:g.source.sha256,
      input_sha256:source.source_paths.map((p,i)=>({path:p,sha256:hash(json([g,source.mapping,source.destinations,source.floors][i]))})),
      bundle_svg:row.svg,bundle_svg_sha256:hash(svgs[row.svg])});
  }
  require(sourceVersions.size===1, '目前單層批次版本不同，請先同步資料來源。');
  const nodes=new Map(graph.nodes.map(n=>[n.id,n])),ids=new Set(),declaredPairs=new Set(),shaftKinds=new Map(),nodeShafts=new Map();
  for(const connection of config.connections){
    const a=nodes.get(connection.a),b=nodes.get(connection.b),key=pair(connection.a,connection.b);
    require(text(connection.id)&&!ids.has(connection.id)&&!declaredPairs.has(key),'跨層配對 ID／端點組合重複。');ids.add(connection.id);declaredPairs.add(key);
    require(a&&b&&a.floor!==b.floor&&['stair','elev'].includes(connection.kind)&&a.type===connection.kind&&b.type===connection.kind,'跨層配對端點樓層／設施類型無效。');
    require(connection.kind!=='stair'||Math.abs(a.floor-b.floor)===1,'樓梯配對須逐層登記。');
    require(['pending','confirmed','blocked'].includes(connection.status),'跨層配對狀態無效。');
    const blocked=[a,b].some(n=>floors.floors.find(f=>f.floor===n.floor).vertical_access?.cross_floor_enabled===false);
    if(blocked){require(connection.status==='blocked','RF 只能登記為 blocked，不得啟用或列為可啟用候選。');}
    if(connection.status!=='confirmed'){
      require(connection.w===null && connection.same_shaft_confirmed===false && connection.access_confirmed===false,'待確認／封鎖配對不得夾帶啟用標記或假權重。');
      require(text(connection.note),'未啟用配對須說明待確認／封鎖原因。');
      manifest[connection.status==='blocked'?'blocked_connections':'pending_connections'].push({id:connection.id,a:connection.a,b:connection.b,kind:connection.kind,reason:connection.note});continue;
    }
    require(!blocked&&a.public_navigation!==false&&b.public_navigation!==false&&connection.same_shaft_confirmed===true&&connection.access_confirmed===true&&text(connection.shaft_id)&&text(connection.reviewed_by)&&text(connection.reviewed_at)&&!Number.isNaN(Date.parse(connection.reviewed_at))&&Array.isArray(connection.evidence)&&connection.evidence.some(text),'啟用跨層邊須有同座／通行確認、設施 ID、確認人、時間及證據，且不可連到非公開通行設施。');
    require(finite(connection.w)&&connection.w>0&&connection.w+1e-8>=Math.hypot(a.x-b.x,a.z-b.z)&&text(connection.weight_basis),'跨層測試成本須明確指定為有限正值、不低於 XZ 距離，並記錄依據。');
    require(!shaftKinds.has(connection.shaft_id)||shaftKinds.get(connection.shaft_id)===connection.kind,'同一設施 ID 不可混用樓梯與電梯。');shaftKinds.set(connection.shaft_id,connection.kind);
    for(const n of [a,b]){require(!nodeShafts.has(n.id)||nodeShafts.get(n.id)===connection.shaft_id,'同一節點被配到不同設施。');nodeShafts.set(n.id,connection.shaft_id);}
    graph.edges.push({a:a.id,b:b.id,w:connection.w,kind:connection.kind});
    manifest.enabled_connections.push(structuredClone(connection));
  }
  if(manifest.enabled_connections.length)graph.integration_status='partially_connected_draft';
  graph.site_access={profile:'conservative_public',floors:sources.filter(s=>s.graph.site_access).map(s=>({floor:s.graph.floor,...structuredClone(s.graph.site_access)}))};
  validateBuildingDocuments({graph,mapping,destinations,floors},svgs);
  return {graph,mapping,destinations,floors,manifest,svgs};
}

export function buildingReport(bundle){
  const {graph,manifest,destinations}=bundle;
  const adjacency=new Map(graph.nodes.map(n=>[n.id,[]]));
  for(const e of graph.edges){adjacency.get(e.a).push(e.b);adjacency.get(e.b).push(e.a);}
  const remaining=new Set(adjacency.keys()),components=[],nodes=new Map(graph.nodes.map(n=>[n.id,n]));
  while(remaining.size){const queue=[remaining.values().next().value];remaining.delete(queue[0]);for(let i=0;i<queue.length;i++)for(const id of adjacency.get(queue[i]))if(remaining.delete(id))queue.push(id);components.push({floors:[...new Set(queue.map(id=>nodes.get(id).floor))].sort(),node_count:queue.length});}
  const routes=[];
  for(const mode of ['any','stair','elev'])for(const from of [1,2,3,4,5])for(const to of [1,2,3,4,5])if(from!==to){
    const a=graph.nodes.find(n=>n.floor===from),b=graph.nodes.find(n=>n.floor===to);
    const result=findBuildingDraftRoute(graph,a.id,b.id,mode);routes.push({from_floor:from,to_floor:to,mode,reachable:Boolean(result)});
  }
  return {building_id:graph.building_id,map_version:graph.map_version,structure:'pass',
    cross_floor_readiness:routes.some(r=>r.from_floor!==5&&r.to_floor!==5&&r.reachable)?'partial':'awaiting_confirmation',
    rf_cross_floor_access:'blocked',unit:graph.unit,counts:{nodes:graph.nodes.length,edges:graph.edges.length,mapping:bundle.mapping.entries.length,destinations:destinations.locations.length,
      enabled_cross_floor_edges:manifest.enabled_connections.length,pending_pairs:manifest.pending_connections.length,blocked_pairs:manifest.blocked_connections.length},
    connected_components:components,representative_floor_reachability:routes,
    notes:['僅啟用現勘確認的公開通行配對；貨梯乘客權限、丙梯 3F→4F 待確認。','尺寸、比例、牆厚及樓高維持來源設定；每層 100 SVG 單位為使用者同意的暫定功能測試成本，非公尺。','靜態公開 Graph 封鎖限時閘門；未回報入口、上鎖及非一般通行區不可導航。','樓層矩陣只抽查每層代表節點；RF 仍禁止跨層接入，兩座電梯已確認不到 RF。']};
}

export function renderBuildingOutputs(bundle){
  return {'graph.json':json(bundle.graph),'node_map.json':json(bundle.mapping),'destinations.json':json(bundle.destinations),
    'floors.pending.json':json(bundle.floors),'manifest.json':json(bundle.manifest),'validation-report.json':json(buildingReport(bundle)),...bundle.svgs};
}

export function requireVersionBump(previous, next) {
  require(!previous?.assembly_sha256 || previous.assembly_sha256 === next.assembly_sha256 || previous.map_version !== next.map_version,
    '配對、成本或整合設定變更後，須先遞增 assembly.json 的 map_version 再重建。');
}

export function runBuilding(args=process.argv.slice(2)){
  require(args.length===0||(args.length===1&&args[0]==='--check'),'用法：node tools/build-building-graph.mjs [--check]');
  const {config,sources}=loadBuildingInputs(),bundle=assembleBuilding(config,sources),outputs=renderBuildingOutputs(bundle);
  const previousManifest=path.join(root,outputDir,'manifest.json');
  if(!args.includes('--check')&&fs.existsSync(previousManifest))requireVersionBump(JSON.parse(fs.readFileSync(previousManifest,'utf8')),bundle.manifest);
  for(const [name,content]of Object.entries(outputs)){
    const filename=path.join(root,outputDir,name);
    if(args.includes('--check'))require(fs.existsSync(filename)&&normalizeText(fs.readFileSync(filename,'utf8'))===content,`整合輸出不同步：${name}`);
    else{fs.mkdirSync(path.dirname(filename),{recursive:true});fs.writeFileSync(filename,content);}
  }
  console.log(`全棟草稿${args.includes('--check')?'檢查通過':'已產生'}：${bundle.graph.nodes.length} 節點、${bundle.graph.edges.length} 邊、${bundle.manifest.enabled_connections.length} 條已啟用跨層邊；RF 禁止跨層接入。`);
}
if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url))try{runBuilding();}catch(error){console.error(error.message);process.exitCode=1;}
