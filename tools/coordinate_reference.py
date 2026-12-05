"""Validate the settled world datum and separate architectural registration controls."""
import json
import math
import xml.etree.ElementTree as ET
from floor1_geometry import segments

S = '{http://www.w3.org/2000/svg}'


def project(point, transform):
    u, v = point
    angle = math.radians(transform['rotation_deg'])
    du, dv = u - transform['origin_u_svg'], v - transform['origin_v_svg']
    return du * math.cos(angle) - dv * math.sin(angle), du * math.sin(angle) + dv * math.cos(angle)


def distance(point, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]
    den = dx * dx + dy * dy
    t = max(0, min(1, ((point[0] - a[0]) * dx + (point[1] - a[1]) * dy) / den)) if den else 0
    return math.hypot(point[0] - a[0] - t * dx, point[1] - a[1] - t * dy)


def validate_reference(root_path, svg, graph, floors):
    def require(ok, message):
        if not ok:
            raise ValueError(message)
    ref = graph.get('coordinate_reference')
    if not ref:
        return
    require((root_path / ref['definition_path']).is_file(), '共用座標基準說明文件不存在。')
    registry = json.loads((root_path / ref['registry_path']).read_text(encoding='utf-8'))
    for key in ('building_id', 'map_version', 'coordinate_system_id'):
        require(registry[key] == graph[key], f'共用基準登記與 Graph 的 {key} 不同。')
    require(registry['reference_id'] == ref['reference_id'] and registry['status'] == ref['status'], '共用原點 ID／狀態不同。')
    require(registry['world_origin_m'] == dict(x=0, y=0, z=0), '正式原點應定義為 (0,0,0)。')
    require(registry['reference_id'] == 'ENG5_ORIGIN_F1_VIEWBOX_TOP_LEFT', '不得以房間控制點取代已定案的 1F viewBox 原點。')
    require(registry['axes'] == dict(up='+y', svg_right_at_zero_rotation='+x', svg_down_at_zero_rotation='+z'), '座標軸方向不符共用規格。')
    floor = next(f for f in registry['floors'] if f['floor'] == graph['floor'])
    require(floor['draft_transform'] == graph['draft_transform'], '樓層登記的草稿轉換不一致。')
    require(floor['elevation_m'] == floors['floors'][0]['elevation_m'], '樓層高度基準不一致。')
    require(svg.get('data-origin-reference') == ref['reference_id'], 'SVG 未標明共用原點。')
    fixtures = svg.find(S + 'g[@id="fixtures"]')
    marker = fixtures.find(S + 'g[@id="' + floor['svg_marker_id'] + '"]')
    require(marker is not None and marker.get('data-reference-id') == ref['reference_id'], '缺少獨立的共用原點標記。')
    uv = [float(marker.get('data-origin-u')), float(marker.get('data-origin-v'))]
    require(math.hypot(*project(uv, graph['draft_transform'])) < 1e-8, '本層基準標記未對應草稿 (0,0)。')
    require(math.dist(uv, [floor['draft_transform']['origin_u_svg'], floor['draft_transform']['origin_v_svg']]) < 1e-8, 'SVG 原點標記座標不同。')
    if graph['floor'] == 1:
        require(uv == graph['source']['view_box'][:2], '1F 原點必須是 viewBox 左上角。')
        require(graph['svg_transform']['origin_x_m'] == 0 and graph['svg_transform']['origin_z_m'] == 0 and graph['svg_transform']['rotation_deg'] == 0, '1F 已定案的原點偏移與旋轉須為零。')
    control = fixtures.find(S + 'g[@id="' + floor['registration_marker_id'] + '"]')
    require(control is not None and control.get('data-role') == 'registration-control-point', 'A129 對應點須獨立標為控制點。')
    # Verify several architectural wall corners; matching page bounds alone is insufficient.
    walls = [seg for el in svg.find(S + 'g[@id="walls"]').iter(S + 'path') for seg in segments(el.get('data-source-centerline'))]
    source_floor = next(f for f in registry['floors'] if f['floor'] == registry['source_floor'])
    source_points = {p['id']: project(p['svg'], source_floor['draft_transform']) for p in source_floor['control_points']}
    source_svg = ET.parse(root_path / registry['source_svg']).getroot()
    source_walls = [seg for el in source_svg.find(S + 'g[@id="walls"]').iter(S + 'path') for seg in segments(el.get('data-source-centerline'))]
    tolerance = floor.get('control_point_tolerance_svg', registry['control_point_tolerance_svg'])
    require(isinstance(tolerance, (int, float)) and not isinstance(tolerance, bool) and math.isfinite(tolerance) and tolerance > 0, '圖面控制點容差必須為有限正數。')
    for point in floor['control_points']:
        touching = [(a, b) for a, b in walls if distance(point['svg'], a, b) <= tolerance]
        require(any(abs(a[0] - b[0]) < 1e-6 for a, b in touching) and any(abs(a[1] - b[1]) < 1e-6 for a, b in touching), f'控制點不是交付牆線轉角：{point["id"]}')
        require(math.dist(project(point['svg'], floor['draft_transform']), source_points[point['id']]) <= tolerance, f'樓層控制點未對齊 1F：{point["id"]}')
        original = next(p['svg'] for p in source_floor['control_points'] if p['id'] == point['id'])
        source_touching = [(a, b) for a, b in source_walls if distance(original, a, b) <= .001]
        require(any(abs(a[0] - b[0]) < 1e-6 for a, b in source_touching) and any(abs(a[1] - b[1]) < 1e-6 for a, b in source_touching), f'來源 1F 控制點不是實際牆線轉角：{point["id"]}')
    if graph['unit'] == 'm':
        t = graph['svg_transform']; vb = graph['source']['view_box']; angle = math.radians(t['rotation_deg'])
        du, dv = uv[0] - vb[0], uv[1] - vb[1]
        x = t['origin_x_m'] + t['scale_m_per_svg_unit'] * (du * math.cos(angle) - dv * math.sin(angle))
        z = t['origin_z_m'] + t['scale_m_per_svg_unit'] * (du * math.sin(angle) + dv * math.cos(angle))
        require(math.hypot(x, z) <= .05, '公尺轉換未將選定基準點轉成世界 (0,0)。')
