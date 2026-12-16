// 從人工對照 SVG 的標記產生 1F 草稿；不覆蓋 data/graph.json。
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { svgToDraft } from './map-coordinate-transform.mjs';
import { applySiteSurvey } from './site-survey-policy.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
export const draftDir = path.join(root, 'data/drafts/floor-1');
export const readAnnotations = () => JSON.parse(fs.readFileSync(path.join(draftDir, 'annotations.json'), 'utf8'));
const key = p => p.join(',');
export const normalizeText = text => text.replace(/\r\n?/g, '\n');
export const anchorId = id => `anchor-${id.replace(/[^A-Za-z0-9_-]/g, '-')}`;
const csvCell = s => /[",\r\n]/.test(String(s)) ? `"${String(s).replaceAll('"', '""')}"` : String(s);

// Explicit authoring step after reviewing the annotations against the SVG.
// Return raw SVG-coordinate anchors even when world calibration is available.
export function synchronizeAnchors(input, sourceText) {
  let source = normalizeText(sourceText);
  const sha256 = value => crypto.createHash('sha256').update(value).digest('hex');
  const svgInput = structuredClone(input);
  svgInput.source.sha256 = sha256(source);
  svgInput.svgTransform = Object.fromEntries(Object.keys(input.svgTransform).map(k => [k, null]));
  svgInput.draftTransform = null;
  const graph = buildGraph(svgInput, source);
  const escape = value => String(value).replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;');
  const anchors = graph.nodes.map(n => `    <circle id="${anchorId(n.id)}" data-node-id="${escape(n.id)}" cx="${n.x}" cy="${n.z}" r="0.8"${n.access_status ? ` data-access-status="${escape(n.access_status)}" data-public-navigation="${n.public_navigation}"` : ''} />`).join('\n');
  const pattern = /  <g id="nav-anchors"[^>]*?\/>|  <g id="nav-anchors"[^>]*>[\s\S]*?<\/g>/;
  if (!pattern.test(source)) throw new Error('找不到 nav-anchors 圖層。');
  source = source.replace(pattern, `  <g id="nav-anchors" xmlns:inkscape="http://www.inkscape.org/namespaces/inkscape" inkscape:groupmode="layer" inkscape:label="08 導航錨點（Graph 對應）" display="none" data-graph="../drafts/floor-${input.floor ?? 1}/graph.json">\n${anchors}\n  </g>`);
  return { source, sha256: sha256(source) };
}

export function buildGraph(input, sourceText) {
  const floor = input.floor ?? 1;
  if (!Number.isInteger(floor)) throw new Error('floor 必須是整數。');
  if (floor === 5 && input.floorLabel?.startsWith('RF') && !input.verticalAccess) throw new Error('RF 必須保留停靠待現勘與跨層通行狀態。');
  const hash = crypto.createHash('sha256').update(normalizeText(sourceText)).digest('hex');
  if (hash !== input.source.sha256) throw new Error('SVG 已改變，請重新核對 annotations.json 的座標與連通關係，再更新來源 SHA256。');
  const transform = input.svgTransform;
  const keys = ['scale_m_per_svg_unit', 'rotation_deg', 'origin_x_m', 'origin_z_m'];
  if (!transform || keys.some(k => !(k in transform))) throw new Error('svgTransform 必須包含新版規格的四個轉換欄位。');
  const calibrated = keys.every(k => Number.isFinite(transform[k]));
  const pendingScale = transform.scale_m_per_svg_unit === null && keys.filter(k => k !== 'scale_m_per_svg_unit').every(k => transform[k] === null || Number.isFinite(transform[k]));
  if (!calibrated && !pendingScale) throw new Error('svgTransform 須為有效完整轉換，或比例 null 並保留已知的有限原點／旋轉。');
  if (calibrated && transform.scale_m_per_svg_unit <= 0) throw new Error('scale_m_per_svg_unit 必須大於 0。');
  const toCoordinates = ([u, v]) => {
    if (!calibrated) return input.draftTransform ? svgToDraft([u, v], input.draftTransform) : [u, v];
    const s = transform.scale_m_per_svg_unit, angle = transform.rotation_deg * Math.PI / 180;
    const du = u - input.source.viewBox[0], dv = v - input.source.viewBox[1];
    return [transform.origin_x_m + s * (du * Math.cos(angle) - dv * Math.sin(angle)),
      transform.origin_z_m + s * (du * Math.sin(angle) + dv * Math.cos(angle))];
  };
  const graph = {
    building_id: input.buildingId, map_version: input.mapVersion,
    coordinate_system_id: input.coordinateSystemId,
    building_id_status: 'provisional', unit: calibrated ? 'm' : 'svg-unit',
    status: 'draft', floor,
    measurement_policy: input.measurementPolicy,
    source: { path: input.source.path, sha256: input.source.sha256, layers: input.source.layers, view_box: input.source.viewBox },
    svg_transform: transform,
    ...(input.draftTransform ? { draft_transform: input.draftTransform } : {}),
    ...(input.coordinateReference ? { coordinate_reference: input.coordinateReference } : {}),
    ...(input.verticalAccess ? { vertical_access: structuredClone(input.verticalAccess) } : {}),
    review: { status: 'needs-site-review', issues: input.issues, omitted: input.omitted },
    nodes: [], edges: [],
  };
  const nodes = new Map(), points = new Map(), pairs = new Set(), svgPositions = new Map();
  function addNode(id, at, type, label, extra = {}) {
    if (nodes.has(id)) throw new Error(`重複節點：${id}`);
    if (!Array.isArray(at) || at.length !== 2 || !at.every(Number.isFinite)) throw new Error(`無效座標：${id}`);
    const [x0, z0, width, height] = input.source.viewBox;
    if (at[0] < x0 || at[0] > x0 + width || at[1] < z0 || at[1] > z0 + height) throw new Error(`超出圖面：${id}`);
    const [x, z] = toCoordinates(at);
    const standardType = type === 'room' || type === 'corridor' ? 'walk' : type === 'entrance' ? 'door' : type;
    const node = { id, x, z, floor, type: standardType, role: type, label, ...extra };
    graph.nodes.push(node); nodes.set(id, node); svgPositions.set(id, at);
    return id;
  }
  function corridor(at) {
    if (!points.has(key(at))) {
      const id = `F${floor}-C-${String(points.size + 1).padStart(3, '0')}`;
      points.set(key(at), addNode(id, at, 'corridor', '走廊轉折／投影點'));
    }
    return points.get(key(at));
  }
  function edge(a, b) {
    if (a === b) return;
    const pair = [a, b].sort().join('|');
    if (pairs.has(pair)) return;
    const na = nodes.get(a), nb = nodes.get(b);
    if (!na || !nb) throw new Error(`找不到連線端點：${a} / ${b}`);
    const w = Math.hypot(na.x - nb.x, na.z - nb.z);
    // 同一 SVG 接點稍後會合併；不先建立零長度邊，也不因重合的 via 而失敗。
    if (w === 0 && key(svgPositions.get(a)) === key(svgPositions.get(b))) return;
    if (!(w > 0)) throw new Error(`零長度邊：${a} / ${b}`);
    graph.edges.push({ a, b, w, kind: 'walk' }); pairs.add(pair);
  }
  // 先加入所有走廊與房間的投影點，之後在主幹線上依順序切邊，避免近旁點未接上。
  for (const line of input.corridors) for (const at of line.points) corridor(at);
  for (const room of input.rooms) for (const at of room.via ?? []) corridor(at);
  for (const entrance of input.entrances) corridor(entrance.connectAt);
  for (const facility of input.facilities ?? []) for (const at of facility.via) corridor(at);
  for (const line of input.corridors) {
    for (let i = 1; i < line.points.length; i++) {
      const a = line.points[i - 1], b = line.points[i];
      const dx = b[0] - a[0], dz = b[1] - a[1], l2 = dx * dx + dz * dz;
      if (!l2) throw new Error(`重複走廊端點：${line.name}`);
      const onSegment = [...points].map(([k, id]) => {
        const p = k.split(',').map(Number);
        const t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dz) / l2;
        const cross = (p[0] - a[0]) * dz - (p[1] - a[1]) * dx;
        return { id, t, cross };
      }).filter(p => Math.abs(p.cross) < 1e-7 && p.t >= -1e-9 && p.t <= 1 + 1e-9).sort((p, q) => p.t - q.t);
      for (let j = 1; j < onSegment.length; j++) edge(onSegment[j - 1].id, onSegment[j].id);
    }
  }
  for (const room of input.rooms) {
    addNode(room.id, room.at, 'room', room.label, {
      source_label: room.sourceLabel ?? room.id,
      temporary_id: room.temporaryId ?? false,
      ...(room.note ? { note: room.note } : {}),
    });
    addNode(`${room.id}#door`, room.door, 'door', `${room.label} 門口`);
    edge(room.id, `${room.id}#door`);
  }
  for (const room of input.rooms) {
    let prev = `${room.id}#door`;
    if (room.viaRoom) {
      edge(prev, room.viaRoom);
    } else {
      if (!room.via?.length) throw new Error(`房間缺少連接點：${room.id}`);
      for (const at of room.via) { const next = corridor(at); edge(prev, next); prev = next; }
    }
  }
  for (const e of input.entrances) {
    addNode(e.id, e.at, 'entrance', e.label, { note: '依圖面門扇判讀的出入口，開放狀態待現勘。' });
    edge(e.id, corridor(e.connectAt));
  }
  for (const facility of input.facilities ?? []) {
    if (!['stair', 'elev'].includes(facility.type) || !facility.via?.length) throw new Error(`設施類型／接點無效：${facility.id}`);
    addNode(facility.id, facility.at, facility.type, facility.label, { note: facility.note, connector_status: 'same-shaft-and-site-access-unconfirmed' });
    let prev = facility.id;
    for (const at of facility.via) { const next = corridor(at); edge(prev, next); prev = next; }
    if (facility.viaNode) edge(prev, facility.viaNode);
  }
  // 合併同一原始 SVG 位置的走廊／語意接點，不移動座標或任意保留一般 walk。
  // 兩個不同語意物件重合時停止，避免默默刪掉房號、門或不同設施。
  const positions = new Map(), canonical = new Map();
  for (const node of graph.nodes) {
    const position = JSON.stringify([node.floor, ...svgPositions.get(node.id)]);
    if (!positions.has(position)) positions.set(position, []);
    positions.get(position).push(node);
  }
  for (const group of positions.values()) {
    const semantic = group.filter(n => n.role !== 'corridor');
    if (semantic.length > 1) throw new Error(`語意節點座標重複，需人工確認：${semantic.map(n => n.id).join(', ')}`);
    const kept = semantic[0] ?? group[0];
    for (const node of group) canonical.set(node.id, kept.id);
  }
  graph.nodes = graph.nodes.filter(n => canonical.get(n.id) === n.id);
  const uniqueEdges = new Map();
  for (const original of graph.edges) {
    const a = canonical.get(original.a), b = canonical.get(original.b);
    if (a === b) continue;
    const pair = [a, b].sort().join('|'), previous = uniqueEdges.get(pair);
    if (previous && (previous.kind !== original.kind || Math.abs(previous.w - original.w) > 1e-8)) throw new Error(`合併後連線成本／類型衝突：${pair}`);
    if (!previous) uniqueEdges.set(pair, { ...original, a, b });
  }
  graph.edges = [...uniqueEdges.values()];
  const outputPositions = new Set();
  for (const n of graph.nodes) {
    const position = JSON.stringify([n.floor, n.x, n.z]);
    if (outputPositions.has(position)) throw new Error(`轉換後同樓層節點座標重複：${n.id}`);
    outputPositions.add(position);
  }
  if (graph.vertical_access) {
    const access = graph.vertical_access;
    const validStatus = (access.status === 'pending_site_confirmation' && access.elevator_reachability === 'unknown') ||
      (access.status === 'site_confirmed_restricted' && access.elevator_reachability === 'not_served' && access.evidence?.length);
    if (floor !== 5 || access.floor !== floor || access.cross_floor_enabled !== false || !validStatus) throw new Error('待確認跨層通行狀態無效；須經現勘審查才能啟用。');
    if (graph.nodes.some(n => n.type === 'elev')) throw new Error('RF 電梯停靠尚未確認，不得建立電梯導航節點。');
  }
  // 預設要求連通；原圖分離的屋頂區域須明列目的地分區，不能為通過檢查而補造通道。
  const adjacency = new Map(graph.nodes.map(n => [n.id, []]));
  for (const e of graph.edges) { adjacency.get(e.a).push(e.b); adjacency.get(e.b).push(e.a); }
  const remaining = new Set(graph.nodes.map(n => n.id)), components = [];
  while (remaining.size) {
    const queue = [remaining.values().next().value]; remaining.delete(queue[0]);
    for (let i = 0; i < queue.length; i++) for (const id of adjacency.get(queue[i])) if (remaining.delete(id)) queue.push(id);
    components.push(queue.sort());
  }
  if (input.navigationComponents) {
    const expected = input.navigationComponents;
    const terminals = [...input.rooms, ...input.entrances, ...(input.facilities ?? [])].map(n => n.id).sort();
    const listed = expected.groups.flatMap(g => g.terminalIds).sort();
    if (!expected.reason?.trim() || new Set(expected.groups.map(g => g.id)).size !== expected.groups.length ||
        JSON.stringify(listed) !== JSON.stringify(terminals) || components.length !== expected.groups.length) {
      throw new Error('導航分區必須完整且不重複地列出所有目的地，並符合實際連通區數。');
    }
    const matched = new Set();
    const groups = expected.groups.map(group => {
      const index = components.findIndex(ids => group.terminalIds.every(id => ids.includes(id)));
      if (index < 0 || matched.has(index)) throw new Error(`導航分區連通關係已改變：${group.id}`);
      matched.add(index);
      return { id: group.id, terminal_ids: group.terminalIds, node_ids: components[index] };
    });
    graph.navigation_components = { status: 'drawing-separated-access-unconfirmed', reason: expected.reason, groups };
  } else if (components.length !== 1) {
    throw new Error(`不連通的節點：${components.slice(1).flat().join(', ')}`);
  }
  return applySiteSurvey(graph, input.siteSurvey, svgPositions);
}

export function renderRoomsCsv(input) {
  return ['room_id,floor,name,type,node_id', ...input.rooms.map(r => [r.id, input.floor ?? 1, r.label, r.type ?? 'other', r.id].map(csvCell).join(',')),
    ...(input.roomAliases ?? []).map(r => [r.id, input.floor ?? 1, r.label, 'other', r.nodeId].map(csvCell).join(','))].join('\n') + '\n';
}

export function renderOutputs(input, graph) {
  const floor = input.floor ?? 1;
  const common = { building_id: graph.building_id, map_version: graph.map_version };
  const nodeMap = { ...common, entries: graph.nodes.map(n => ({ node_id: n.id, floor: n.floor, svg_anchor_id: anchorId(n.id) })) };
  if (new Set(nodeMap.entries.map(e => e.svg_anchor_id)).size !== graph.nodes.length) throw new Error('錨點 ID 正規化後重複。');
  const destinations = { ...common, locations: [...input.rooms.map(r => ({ id: `L_${r.id}`, name: r.label, floor, node_id: r.id, category: 'room' })),
    ...input.entrances.map(e => ({ id: `L_${e.id}`, name: e.label, floor, node_id: e.id, category: 'entrance' })),
    ...(input.facilities ?? []).map(f => ({ id: `L_${f.id}`, name: f.label, floor, node_id: f.id, category: f.type })),
    ...(input.roomAliases ?? []).map(r => ({ id: `L_${r.id}`, name: r.label, floor, node_id: r.nodeId, category: 'room' }))] };
  if (graph.site_access) for (const location of destinations.locations) {
    const node = graph.nodes.find(n => n.id === location.node_id);
    if (node.access_status) Object.assign(location, { access_status: node.access_status,
      public_navigation: node.public_navigation, survey_evidence: node.survey_evidence });
  }
  // 未測量／未定案的 Floor 只能作為 pending 模板，不冒充正式 floors.json。
  const floors = { ...common, coordinate_system_id: graph.coordinate_system_id, status: 'pending-measurement-and-integration',
    ...(graph.coordinate_reference ? { coordinate_reference: graph.coordinate_reference } : {}),
    floors: [{ floor, label: input.floorLabel ?? `${floor}F`, elevation_m: input.elevationDatumM ?? null, svg: `../../svg/floor-${floor}.svg`, svg_transform: graph.svg_transform,
      ...(graph.vertical_access ? { vertical_access: graph.vertical_access } : {}),
      ...(graph.draft_transform ? { draft_transform: graph.draft_transform } : {}) }] };
  const json = obj => JSON.stringify(obj, null, 2) + '\n';
  return { 'graph.json': json(graph), 'rooms.csv': renderRoomsCsv(input), 'node_map.json': json(nodeMap),
    'destinations.json': json(destinations), 'floors.pending.json': json(floors) };
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const args = process.argv.slice(2);
    if (args.some(a => !['--check', '--sync-anchors'].includes(a)) || (args.includes('--check') && args.includes('--sync-anchors'))) throw new Error('用法：node tools/build-floor1-graph.mjs [--check | --sync-anchors]；座標轉換請填入 annotations.json 的 svgTransform。');
    const input = readAnnotations();
    const sourcePath = path.join(root, input.source.path);
    let sourceText = fs.readFileSync(sourcePath, 'utf8');
    if (args.includes('--sync-anchors')) {
      const synced = synchronizeAnchors(input, sourceText);
      sourceText = synced.source; input.source.sha256 = synced.sha256;
      fs.writeFileSync(sourcePath, sourceText);
      fs.writeFileSync(path.join(draftDir, 'annotations.json'), JSON.stringify(input, null, 2) + '\n');
    }
    const graph = buildGraph(input, sourceText);
    const outputs = renderOutputs(input, graph);
    for (const [name, content] of Object.entries(outputs)) {
      const file = path.join(draftDir, name);
      if (args.includes('--check')) {
        if (!fs.existsSync(file) || normalizeText(fs.readFileSync(file, 'utf8')) !== content) throw new Error(`${name} 與標記資料不同，請重新執行產生器。`);
      } else fs.writeFileSync(file, content);
    }
    console.log(`${args.includes('--check') ? '檢查通過' : '已產生 1F 草稿'}：${graph.nodes.length} 節點、${graph.edges.length} 邊、${input.rooms.length} 個房間；單位 ${graph.unit}。`);
  } catch (e) { console.error(e.message); process.exitCode = 1; }
}
