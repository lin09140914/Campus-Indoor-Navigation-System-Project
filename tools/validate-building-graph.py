"""Independently inspect the building bundle, original floor inputs, pairing decisions and XML anchors."""
from pathlib import Path
import hashlib
import json
import math
import xml.etree.ElementTree as ET

from coordinate_reference import project
from validate_floor1_contract import finite, require, snake_case, text

ROOT = Path(__file__).resolve().parents[1]
BUNDLE = ROOT / 'data/drafts/building/bundle'
S = '{http://www.w3.org/2000/svg}'


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def sha(path):
    return hashlib.sha256(path.read_text(encoding='utf-8').encode('utf-8')).hexdigest()


def validate():
    config = read(ROOT / 'data/drafts/building/assembly.json')
    graph, mapping, destinations, floors, manifest = [read(BUNDLE / name) for name in
        ('graph.json', 'node_map.json', 'destinations.json', 'floors.pending.json', 'manifest.json')]
    for doc in (config, graph, mapping, destinations, floors, manifest):
        snake_case(doc)
        require(doc['building_id'] == config['building_id'] and doc['map_version'] == config['map_version'], '整合版本／建築 ID 不同。')
    require(graph['status'] == 'draft' and graph['unit'] == 'svg-unit', '不得將整合測試資料冒充實測公尺。')
    require(graph['coordinate_system_id'] == config['coordinate_system_id'] == floors['coordinate_system_id'], '共同座標系統不同。')
    require('svg_transform' not in graph and 'draft_transform' not in graph, '全棟 Graph 不得套用單一樓層轉換。')
    require(config['floors'] == [1, 2, 3, 4, 5] and [f['floor'] for f in floors['floors']] == config['floors'], '樓層不完整或重複。')
    nodes = {n['id']: n for n in graph['nodes']}
    require(len(nodes) == len(graph['nodes']), 'Node ID 重複。')
    require(len({(n['floor'], n['x'], n['z']) for n in nodes.values()}) == len(nodes), '同樓層座標重複。')
    source_nodes, source_edges, source_mapping, source_locations = [], [], [], []
    floor_map = {f['floor']: f for f in floors['floors']}
    xmls = {}
    for floor in config['floors']:
        directory = ROOT / f'data/drafts/floor-{floor}'
        source = read(directory / 'graph.json')
        source_nodes.extend(source['nodes'])
        source_edges.extend(source['edges'])
        source_mapping.extend(read(directory / 'node_map.json')['entries'])
        source_locations.extend(read(directory / 'destinations.json')['locations'])
        original_floor = read(directory / 'floors.pending.json')['floors'][0]
        row = floor_map[floor]
        require(row == dict(original_floor, svg=f'svg/floor-{floor}.svg'), '樓層原點、比例、高度或通行狀態遭更動。')
        source_path = ROOT / source['source']['path']
        copied_path = BUNDLE / row['svg']
        record = next(s for s in manifest['sources'] if s['floor'] == floor)
        require(sha(source_path) == source['source']['sha256'] == record['source_svg_sha256'], '來源 SVG 雜湊不同。')
        require(sha(copied_path) == record['bundle_svg_sha256'], '整合 SVG 雜湊不同。')
        original = ET.parse(source_path).getroot()
        copied = ET.parse(copied_path).getroot()
        original.set('data-map-version', config['map_version'])
        original.find(S + 'g[@id="nav-anchors"]').set('data-graph', '../graph.json')
        require(ET.tostring(original) == ET.tostring(copied), '整合 SVG 除交付版本／Graph 路徑外不應改變。')
        require(copied.get('data-map-version') == config['map_version'] and copied.get('data-origin-reference') == 'ENG5_ORIGIN_F1_VIEWBOX_TOP_LEFT', 'SVG 版本／共同原點不同。')
        xmls[floor] = {a.get('id'): a for a in copied.find(S + 'g[@id="nav-anchors"]').findall(S + 'circle')}
    require(graph['nodes'] == source_nodes, '整合節點應逐一保留單層來源，不能掉點、重定位或變更設施。')
    require(mapping['entries'] == source_mapping and destinations['locations'] == source_locations, 'Mapping／目的地未完整合併。')
    mapped = set()
    for entry in mapping['entries']:
        node = nodes[entry['node_id']]
        anchor = xmls[entry['floor']].get(entry['svg_anchor_id'])
        require(anchor is not None and anchor.get('data-node-id') == node['id'] and node['floor'] == entry['floor'] and node['id'] not in mapped, 'SVG 錨點不符或 Mapping 重複。')
        mapped.add(node['id'])
        x, z = project([float(anchor.get('cx')), float(anchor.get('cy'))], floor_map[node['floor']]['draft_transform'])
        require(math.hypot(x-node['x'], z-node['z']) < .0001, '整合錨點／Graph 座標不同。')
    require(mapped == set(nodes), 'Mapping 未涵蓋所有節點。')
    rf = floor_map[5]['vertical_access']
    require(graph['vertical_access'] == rf and rf['cross_floor_enabled'] is False and rf['elevator_reachability'] in ('unknown', 'not_served'), 'RF 禁止跨層接入狀態遺失。')
    enabled, ids, declared_pairs = [], set(), set()
    for connection in config['connections']:
        key = tuple(sorted((connection['a'], connection['b'])))
        require(connection['id'] not in ids and key not in declared_pairs, '配對 ID／節點對重複。')
        ids.add(connection['id'])
        declared_pairs.add(key)
        a, b = nodes[connection['a']], nodes[connection['b']]
        require(a['floor'] != b['floor'] and a['type'] == b['type'] == connection['kind'] and connection['kind'] in ('stair', 'elev'), '配對設施／樓層錯誤。')
        if 5 in (a['floor'], b['floor']):
            require(connection['status'] == 'blocked', 'RF 配對必須封鎖。')
        if connection['status'] == 'confirmed':
            require(a.get('public_navigation') is not False and b.get('public_navigation') is not False and connection['same_shaft_confirmed'] is True and connection['access_confirmed'] is True and text(connection['shaft_id']) and connection['evidence'] and text(connection['reviewed_by']) and text(connection['reviewed_at']), '跨層啟用缺少公開通行確認紀錄。')
            require(finite(connection['w']) and connection['w'] > 0 and text(connection['weight_basis']), '跨層測試成本無效。')
            enabled.append(connection)
        else:
            require(connection['status'] in ('pending', 'blocked') and connection['w'] is None and connection['same_shaft_confirmed'] is False and connection['access_confirmed'] is False, '未確認配對不得啟用。')
    require(manifest['enabled_connections'] == enabled, '啟用配對清單不同。')
    expected = source_edges + [dict(a=c['a'], b=c['b'], w=c['w'], kind=c['kind']) for c in enabled]
    require(graph['edges'] == expected, '出現非來源或未確認的額外連線。')
    pairs = set()
    for edge in graph['edges']:
        a, b = nodes[edge['a']], nodes[edge['b']]
        pair = tuple(sorted((edge['a'], edge['b'])))
        require(a != b and pair not in pairs and finite(edge['w']) and edge['w'] > 0, 'Edge 自連、重複或權重無效。')
        pairs.add(pair)
        require(edge['w'] + 1e-8 >= math.hypot(a['x']-b['x'], a['z']-b['z']), '成本低於 XZ 距離，會破壞 A* 啟發函式。')
        if a['floor'] != b['floor']:
            require(5 not in (a['floor'], b['floor']) and edge['kind'] in ('stair', 'elev'), 'RF 或非法跨層 Edge。')
    print(f'全棟整合驗證通過：{len(nodes)} 節點、{len(pairs)} 邊、{len(enabled)} 條已確認跨層邊；RF 禁止跨層接入。')
    print('比例、牆厚、原點轉換及樓高維持原始草稿設定；未確認配對仍未接線。')


if __name__ == '__main__':
    try:
        validate()
    except (ValueError, KeyError, ET.ParseError) as error:
        raise SystemExit(f'全棟整合驗證失敗：{error}')
