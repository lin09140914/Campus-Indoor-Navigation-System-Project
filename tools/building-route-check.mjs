// Offline map-team check adapter. The Android findRoute implementation remains owned by the route team.
import { findDraftRoute } from '../examples/floor1-draft-route.mjs';

export function findBuildingDraftRoute(graph, from, to, mode = 'any') {
  const result = findDraftRoute(graph, from, to, mode);
  if (!result) return null;
  const floors = [], transitions = [];
  const edges = new Map(graph.edges.map(e => [[e.a, e.b].sort().join('|'), e]));
  for (let i = 0; i < result.path.length; i++) {
    const node = result.path[i];
    if (!floors.includes(node.floor)) floors.push(node.floor);
    if (i && result.path[i - 1].floor !== node.floor) {
      const previous = result.path[i - 1], edge = edges.get([previous.id, node.id].sort().join('|'));
      if (!edge || !['stair', 'elev'].includes(edge.kind)) throw new Error('跨層路線缺少合法轉換邊。');
      transitions.push({ from: previous.id, to: node.id, kind: edge.kind });
    }
  }
  return { building_id: graph.building_id, map_version: graph.map_version,
    coordinate_system_id: graph.coordinate_system_id, mode, path: result.path,
    length: result.length, floors, transitions };
}
