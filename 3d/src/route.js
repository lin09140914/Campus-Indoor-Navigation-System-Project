import * as THREE from 'three';

function reject(code, message) {
  throw Object.assign(new Error(message), {code});
}

function edgeKey(a, b) {
  return JSON.stringify(a < b ? [a, b] : [b, a]);
}

function verifyRoute(route, graph, floor) {
  for (const key of ['building_id', 'map_version', 'coordinate_system_id']) {
    if (!floor[key] || graph?.[key] !== floor[key] || route[key] !== floor[key])
      reject('MAP_MISMATCH', '路線、圖資與場景的識別資訊不符：' + key);
  }
  const draft = !floor.svg_transform;
  if (draft ? graph.unit !== 'svg-unit' || graph.status !== 'draft' : graph.unit && graph.unit !== 'm')
    reject('MAP_MISMATCH', '路網與底圖的座標單位不符。');
  if (draft) {
    if (graph.integration_status && !floor.draft_transform)
      reject('MAP_MISMATCH', '全棟草稿路網需要目前 Floor 的座標轉換。');
    const registration = graph.draft_transform ?? floor.draft_transform;
    if ((floor.draft_transform || registration) &&
        (registration?.unit !== 'svg-unit' ||
         !['origin_u_svg','origin_v_svg','rotation_deg'].every(key =>
           Number.isFinite(registration[key]) && (!floor.draft_transform || floor.draft_transform[key] === registration[key]))))
      reject('MAP_MISMATCH', '路網與底圖的草稿座標轉換不符。');
  }
  if (!Array.isArray(graph.nodes) || !Array.isArray(graph.edges) ||
      !Array.isArray(route.path) || !route.path.length || !Array.isArray(route.transitions) ||
      !Array.isArray(route.floors) || !['any','stair','elev'].includes(route.mode))
    reject('INVALID_ROUTE', '路線或路網格式無效。');
  const nodes = new Map(graph.nodes.map(n => [n.id, n]));
  const edges = new Map(graph.edges.map(e => [edgeKey(e.a,e.b), e]));
  if (nodes.size !== graph.nodes.length || edges.size !== graph.edges.length)
    reject('INVALID_GRAPH', '路網有重複節點或邊。');
  const transitions = [];
  let length = 0;
  for (const [i, point] of route.path.entries()) {
    const node = nodes.get(point?.id);
    if (!node || !Number.isFinite(node.x) || !Number.isFinite(node.z) ||
        ['floor','x','z','type'].some(key => node[key] !== point[key]))
      reject('INVALID_NODE', '路線節點與路網不符。');
    if (i === 0) continue;
    const edge = edges.get(edgeKey(route.path[i-1].id, node.id));
    if (!edge || !Number.isFinite(edge.w) || edge.w <= 0 ||
        !['walk','stair','elev'].includes(edge.kind) ||
        (edge.kind !== 'walk' && route.mode !== 'any' && edge.kind !== route.mode))
      reject('INVALID_EDGE', '相鄰節點之間沒有符合通行模式的邊。');
    const previous = route.path[i-1];
    if (previous.floor !== node.floor) {
      if (edge.kind === 'walk' || ![previous.floor, node.floor].every(n => Number.isInteger(n) && n >= 1 && n <= 4))
        reject('INVALID_EDGE', '跨層邊僅支援 1F 至 4F 的樓梯及電梯。');
      transitions.push({from: previous.id, to: node.id, kind: edge.kind});
    }
    length += edge.w;
  }
  const floors = [...new Set(route.path.map(node => node.floor))];
  if (floors.length !== route.floors.length || floors.some((n, i) => n !== route.floors[i]) ||
      transitions.length !== route.transitions.length || transitions.some((step, i) =>
        ['from', 'to', 'kind'].some(key => step[key] !== route.transitions[i]?.[key])) ||
      !Number.isFinite(route.length) || route.length < 0 || Math.abs(length-route.length) > 1e-8*Math.max(1,length))
    reject('INVALID_ROUTE', '路線的樓層、轉層資訊或總權重與路網不符。');
}

// Graph X/Z are already in scene coordinates (SVG units for draft floors, metres for calibrated floors).
export function createRouteLayer(scene, floor, redraw) {
  const overlay = new THREE.Group();
  overlay.name = 'navigation-route';
  scene.add(overlay);
  const scale = floor.svg_transform?.scale_m_per_svg_unit ?? 1;
  const y = (floor.elevation_m ?? 0) + 0.65 * scale;
  const blue = new THREE.MeshBasicMaterial({color: 0x0766db});
  const green = new THREE.MeshBasicMaterial({color: 0x007745});
  const orange = new THREE.MeshBasicMaterial({color: 0xd24914});

  const stair = new THREE.MeshBasicMaterial({color: 0x8137bf, side: THREE.DoubleSide});
  const elev = new THREE.MeshBasicMaterial({color: 0x008489, side: THREE.DoubleSide});

  function clear() {
    for (const mesh of overlay.children) mesh.geometry.dispose();
    overlay.clear();
  }
  function marker(node, radius, material) {
    const mesh = new THREE.Mesh(new THREE.SphereGeometry(radius*scale, 12, 8), material);
    mesh.name = node.id;
    mesh.position.set(node.x, y, node.z);
    overlay.add(mesh);
  }
  function draw(route) {
    const path = route.path;
    const transfers = [];
    let stepIndex = 0;
    for (let i=1; i<path.length; i++) {
      const a = path[i-1], b = path[i];
      if (a.floor !== b.floor) {
        const step = route.transitions[stepIndex++];
        if (a.floor !== floor.floor && b.floor !== floor.floor) continue;
        const leaving = a.floor === floor.floor;
        const point = leaving ? a : b;
        const byStair = step.kind === 'stair';
        const ring = new THREE.Mesh(new THREE.RingGeometry(4.8*scale, 7*scale, byStair ? 3 : 32), byStair ? stair : elev);
        ring.name = 'transfer-' + point.id;
        ring.position.set(point.x, y + 0.4*scale, point.z);
        ring.rotation.x = -Math.PI / 2;
        overlay.add(ring);
        transfers.push({node_id: point.id, from_floor: a.floor, to_floor: b.floor, kind: step.kind});
        continue;
      }
      if (a.floor !== floor.floor) continue;
      const dx = b.x-a.x, dz = b.z-a.z;
      const length = Math.hypot(dx,dz);
      if (!length) continue;
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(length,0.45*scale,2.8*scale), blue);
      mesh.position.set((a.x+b.x)/2,y,(a.z+b.z)/2);
      mesh.rotation.y = -Math.atan2(dz,dx);
      overlay.add(mesh);
    }
    if (path.length > 1 && path[0].floor === floor.floor) marker(path[0], 3.4, green);
    if (path.at(-1).floor === floor.floor) marker(path.at(-1), 4.2, orange);
    return transfers;
  }
  return {
    render(route, graph, options = {}) {
      const result = {building_id:floor.building_id, map_version:floor.map_version, floor:floor.floor};
      try {
        if (options.active_floor !== undefined && options.active_floor !== floor.floor)
          reject('FLOOR_NOT_LOADED', '指定樓層尚未載入。');
        if (route !== null) verifyRoute(route, graph, floor);
        clear();
        if (route !== null) {
          // The model stays in raw SVG space. Undo the Graph's draft registration once.
          const t = !floor.svg_transform && (floor.draft_transform ?? graph.draft_transform);
          overlay.position.set(t?.origin_u_svg ?? 0, 0, t?.origin_v_svg ?? 0);
          overlay.rotation.y = THREE.MathUtils.degToRad(t?.rotation_deg ?? 0);
          result.transfers = draw(route);
          result.on_route = route.floors.includes(floor.floor);
        }
        redraw();
        return {...result, status:'success'};
      } catch (error) {
        return {...result, status:'error', error:{code:error.code ?? 'INVALID_ROUTE', message:error.message}};
      }
    },
    dispose() {
      clear();
      overlay.removeFromParent();
      for (const material of [blue,green,orange,stair,elev]) material.dispose();
    },
  };
}
