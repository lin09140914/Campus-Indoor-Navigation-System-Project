// Building reference math. Draft coordinates remain SVG units until a measured scale exists.
function checkDraft(t) {
  if (!t || !['origin_u_svg', 'origin_v_svg', 'rotation_deg'].every(k => Number.isFinite(t[k]))) throw new Error('draftTransform 的基準點與旋轉必須是有限數字。');
}

export function svgToDraft([u, v], t) {
  checkDraft(t);
  const angle = t.rotation_deg * Math.PI / 180;
  const du = u - t.origin_u_svg, dv = v - t.origin_v_svg;
  return [du * Math.cos(angle) - dv * Math.sin(angle), du * Math.sin(angle) + dv * Math.cos(angle)];
}

export function draftToSvg([x, z], t) {
  checkDraft(t);
  const angle = t.rotation_deg * Math.PI / 180;
  return [t.origin_u_svg + x * Math.cos(angle) + z * Math.sin(angle),
    t.origin_v_svg - x * Math.sin(angle) + z * Math.cos(angle)];
}

export function metricTransformForReference(t, viewBox, scale) {
  checkDraft(t);
  if (!Number.isFinite(scale) || scale <= 0) throw new Error('需要實際量測的有限正比例，不能使用假比例。');
  const [du, dv] = svgToDraft([viewBox[0], viewBox[1]], t);
  return { origin_x_m: du * scale, origin_z_m: dv * scale,
    scale_m_per_svg_unit: scale, rotation_deg: t.rotation_deg };
}
