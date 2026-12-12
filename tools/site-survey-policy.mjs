// Static public-navigation profile: conditional passages stay closed until a runtime policy exists.
const require = (ok, message) => { if (!ok) throw new Error(message); };

export function applySiteSurvey(graph, survey, svgPositions) {
  if (!survey) return graph;
  require(survey.profile === 'conservative_public' && survey.evidence?.length && survey.reviewed_by && survey.reviewed_at,
    '現勘政策須有確認人、日期、證據與明確的公開通行設定。');
  const nodes = new Map(graph.nodes.map(n => [n.id, n]));
  const blocked = new Map(), seen = new Set();
  for (const rule of survey.node_rules) {
    require(nodes.has(rule.node_id) && !seen.has(rule.node_id) && typeof rule.public_navigation === 'boolean' && rule.status && rule.reason && Array.isArray(rule.evidence) && rule.evidence.length,
      `現勘節點規則缺少端點／狀態／原因／證據：${rule.node_id}`);
    seen.add(rule.node_id);
    const node = nodes.get(rule.node_id);
    Object.assign(node, { access_status: rule.status, public_navigation: rule.public_navigation,
      survey_evidence: rule.evidence });
    if (rule.shaft_id) node.shaft_id = rule.shaft_id;
    if (rule.connector_status) node.connector_status = rule.connector_status;
    if (rule.public_navigation === false) {
      blocked.set(node.id, rule);
      if (nodes.has(`${node.id}#door`)) {
        blocked.set(`${node.id}#door`, rule);
        Object.assign(nodes.get(`${node.id}#door`), { access_status: rule.status, public_navigation: false, survey_evidence: rule.evidence });
      }
    }
  }
  const gates = survey.conditional_passages ?? [];
  for (const gate of gates) require(gate.axis === 0 && [gate.fixed,gate.min,gate.max].every(Number.isFinite) && gate.min < gate.max && gate.reason && gate.evidence?.length,
    '限時通道缺少有效圖面邊界／原因／證據。');
  const crosses = (edge, gate) => {
    const a = svgPositions.get(edge.a), b = svgPositions.get(edge.b);
    if (a[0] === b[0]) return a[0] === gate.fixed && Math.max(a[1],b[1]) >= gate.min && Math.min(a[1],b[1]) <= gate.max;
    const t = (gate.fixed-a[0])/(b[0]-a[0]);
    const y = a[1]+t*(b[1]-a[1]);
    return t >= 0 && t <= 1 && y >= gate.min && y <= gate.max;
  };
  const excluded = [];
  graph.edges = graph.edges.filter(edge => {
    const rule = blocked.get(edge.a) ?? blocked.get(edge.b);
    const gate = gates.find(g => crosses(edge,g));
    if (!rule && !gate) return true;
    excluded.push({ ...edge, reason: (rule ?? gate).reason, evidence: (rule ?? gate).evidence });
    return false;
  });
  // Preserve every semantic node/anchor, including restricted destinations, without a traversable edge.
  const adjacent = new Map(graph.nodes.map(n => [n.id, []]));
  for (const e of graph.edges) { adjacent.get(e.a).push(e.b); adjacent.get(e.b).push(e.a); }
  const remaining = new Set(nodes.keys()), groups = [];
  while (remaining.size) {
    const queue = [remaining.values().next().value]; remaining.delete(queue[0]);
    for (let i=0;i<queue.length;i++) for (const id of adjacent.get(queue[i])) if (remaining.delete(id)) queue.push(id);
    groups.push({ id: `F${graph.floor}-PUBLIC-${groups.length+1}`, node_ids: queue.sort(),
      terminal_ids: queue.filter(id => ['room','entrance','stair','elev'].includes(nodes.get(id).role)) });
  }
  graph.site_access = { ...structuredClone(survey), excluded_edges: excluded };
  graph.navigation_components = { status: 'site-restricted-public-draft',
    reason: '依現勘採保守公開通行設定；上鎖、非一般通行、未回報及限時通道不作靜態可通行邊。', groups };
  return graph;
}
