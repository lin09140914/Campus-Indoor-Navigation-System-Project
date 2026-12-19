"""新版資料契約的草稿結構驗證；正式交付還要具備世界座標與量測資料。"""
import math
import re


def require(condition, message):
    if not condition:
        raise ValueError(message)


def finite(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def integer(value):
    return isinstance(value, int) and not isinstance(value, bool)


def text(value):
    return isinstance(value, str) and bool(value.strip())


def snake_case(value):
    if isinstance(value, dict):
        for key, child in value.items():
            require(re.fullmatch(r'[a-z][a-z0-9_]*', key), f'跨組 JSON 欄位未使用 snake_case：{key}')
            snake_case(child)
    elif isinstance(value, list):
        for child in value:
            snake_case(child)


def validate_contract(graph, mapping, destinations, floors):
    for doc in (graph, mapping, destinations, floors):
        snake_case(doc)
        for key in ('building_id', 'map_version'):
            require(text(doc.get(key)) and doc[key] == graph.get(key), f'跨資料 {key} 缺失或不一致。')
    require(text(graph.get('coordinate_system_id')), 'Graph 缺少 coordinate_system_id。')
    require(floors.get('coordinate_system_id') == graph['coordinate_system_id'], 'Floor 與 Graph 座標系統不同。')
    if any(f.get('floor') == 5 and str(f.get('label', '')).startswith('RF') for f in floors['floors']):
        require(graph.get('vertical_access'), 'RF 必須保留停靠待現勘與跨層通行狀態。')
    if graph.get('draft_transform'):
        draft = graph['draft_transform']
        require(all(finite(draft.get(k)) for k in ('origin_u_svg', 'origin_v_svg', 'rotation_deg')), '草稿座標轉換必須使用有限數字。')
        require(draft.get('unit') == 'svg-unit', '草稿座標轉換不可冒用公尺。')
        require(graph.get('coordinate_reference') == floors.get('coordinate_reference'), 'Graph 與 Floor 的共用基準不同。')
    nodes, coordinates = {}, {}
    for node in graph['nodes']:
        require(text(node.get('id')) and node['id'] not in nodes, 'Graph Node ID 缺失或重複。')
        require(finite(node.get('x')) and finite(node.get('z')), f'Node 座標不是有限數字：{node["id"]}')
        require(integer(node.get('floor')) and node['floor'] != 0, 'Node 樓層必須是非零整數。')
        require(node.get('type') in ('walk', 'door', 'stair', 'elev'), f'Node type 不符規格：{node["id"]}')
        coordinate = (node['floor'], node['x'], node['z'])
        require(coordinate not in coordinates, f'同樓層節點座標重複：{coordinates.get(coordinate)} / {node["id"]}')
        coordinates[coordinate] = node['id']
        nodes[node['id']] = node
    require(nodes, 'Graph 不可沒有 Node。')
    pairs = set()
    for edge in graph['edges']:
        a, b = edge.get('a'), edge.get('b')
        require(a in nodes and b in nodes and a != b, 'Edge 端點不存在或自己連自己。')
        require(nodes[a].get('public_navigation') is not False and nodes[b].get('public_navigation') is not False, 'Edge 不可連到現勘封鎖／非公開通行節點。')
        pair = tuple(sorted((a, b)))
        require(pair not in pairs, f'重複無向 Edge：{pair}')
        pairs.add(pair)
        require(finite(edge.get('w')) and edge['w'] > 0, f'Edge 權重必須是有限正數：{pair}')
        require(edge.get('kind') in ('walk', 'stair', 'elev'), f'Edge kind 不符規格：{pair}')
        straight = math.hypot(nodes[a]['x'] - nodes[b]['x'], nodes[a]['z'] - nodes[b]['z'])
        require(edge['w'] + 1e-8 >= straight, f'Edge 權重小於 XZ 直線距離：{pair}')
        require(nodes[a]['floor'] == nodes[b]['floor'] or edge['kind'] in ('stair', 'elev'), '跨層 Edge 不能是 walk。')
    if graph.get('vertical_access'):
        access = graph['vertical_access']
        valid_status = ((access.get('status') == 'pending_site_confirmation' and access.get('elevator_reachability') == 'unknown') or
                        (access.get('status') == 'site_confirmed_restricted' and access.get('elevator_reachability') == 'not_served' and access.get('evidence')))
        require(integer(access.get('floor')) and access['floor'] == 5 and valid_status and access.get('cross_floor_enabled') is False and text(access.get('reason')), 'RF 待現勘通行狀態無效。')
        require(not any(n['floor'] == access['floor'] and n['type'] == 'elev' for n in nodes.values()), 'RF 電梯停靠尚未確認，不得建立電梯導航節點。')
        require(not any(nodes[e['a']]['floor'] != nodes[e['b']]['floor'] and access['floor'] in (nodes[e['a']]['floor'], nodes[e['b']]['floor']) for e in graph['edges']), 'RF 待現勘，禁止跨層接入。')
    if graph.get('navigation_components'):
        declaration = graph['navigation_components']
        require(graph.get('status') == 'draft' and declaration.get('status') in ('drawing-separated-access-unconfirmed', 'site-restricted-public-draft') and text(declaration.get('reason')), '導航分區須明列草稿狀態與原因。')
        groups = declaration.get('groups', [])
        require(len(groups) >= 2, '分離導航分區至少須有兩區。')
        declared, group_ids = set(), set()
        adjacency = {id: set() for id in nodes}
        for edge in graph['edges']:
            adjacency[edge['a']].add(edge['b'])
            adjacency[edge['b']].add(edge['a'])
        for group in groups:
            require(text(group.get('id')) and group['id'] not in group_ids, '導航分區 ID 缺失或重複。')
            group_ids.add(group['id'])
            ids = group.get('node_ids', [])
            require(ids and len(ids) == len(set(ids)) and set(ids) <= nodes.keys() and not declared.intersection(ids), '導航分區節點缺失、重複或無效。')
            declared.update(ids)
            reached, queue = {ids[0]}, [ids[0]]
            for id in queue:
                for other in adjacency[id] - reached:
                    reached.add(other)
                    queue.append(other)
            require(reached == set(ids), '導航分區與實際連通關係不同。')
            terminals = group.get('terminal_ids', [])
            expected = {id for id in ids if nodes[id].get('role') in ('room', 'entrance', 'stair', 'elev')}
            require(len(terminals) == len(set(terminals)) and set(terminals) == expected, '導航分區目的地不完整或重複。')
        require(declared == nodes.keys(), '導航分區未涵蓋全部節點。')
    floor_ids = set()
    for floor in floors['floors']:
        number = floor.get('floor')
        require(integer(number) and number != 0 and number not in floor_ids, 'Floor ID 缺失或重複。')
        floor_ids.add(number)
        require(text(floor.get('label')) and text(floor.get('svg')), 'Floor 缺少 label 或 svg。')
        require(isinstance(floor.get('svg_transform'), dict), 'Floor 缺少 svg_transform。')
        require(floor['svg_transform'] == graph['svg_transform'], 'Floor 與 Graph 使用不同轉換參數。')
        if graph.get('draft_transform'):
            require(floor.get('draft_transform') == graph['draft_transform'], 'Floor 與 Graph 草稿轉換不同。')
        if graph.get('vertical_access') and number == graph['vertical_access']['floor']:
            require(floor.get('vertical_access') == graph['vertical_access'], 'RF Floor 與 Graph 的跨層通行狀態不同。')
    require(all(node['floor'] in floor_ids for node in nodes.values()), 'Graph 引用了不存在的 Floor。')
    mapped_nodes, anchors = set(), set()
    for entry in mapping['entries']:
        id = entry.get('node_id')
        require(id in nodes and id not in mapped_nodes, 'Mapping Node ID 不存在或重複。')
        require(integer(entry.get('floor')) and entry['floor'] == nodes[id]['floor'], 'Mapping 樓層與 Node 不同。')
        anchor = entry.get('svg_anchor_id')
        require(text(anchor) and anchor not in anchors, 'Mapping Anchor ID 缺失或重複。')
        mapped_nodes.add(id)
        anchors.add(anchor)
    require(mapped_nodes == set(nodes), 'Mapping 必須逐一涵蓋全部 Node。')
    location_ids = set()
    for loc in destinations['locations']:
        id = loc.get('id')
        require(text(id) and id not in location_ids and text(loc.get('name')), 'Location ID／名稱缺失或 ID 重複。')
        location_ids.add(id)
        require(loc.get('node_id') in nodes, f'Location 引用不存在的 Node：{id}')
        require(integer(loc.get('floor')) and loc['floor'] == nodes[loc['node_id']]['floor'], 'Location 樓層與 Node 不同。')
        require(loc.get('category') in ('room', 'entrance', 'facility', 'stair', 'elev', 'other'), 'Location category 不符規格。')
    return nodes


def formal_pending(graph, floors, wall_width_pending=True):
    pending = []
    if graph.get('unit') != 'm':
        pending.append('Graph x/z 與 Edge w 仍為 SVG 圖面單位，未符合第 3 節的世界座標／等效公尺。')
    transform = graph['svg_transform']
    keys = ('origin_x_m', 'origin_z_m', 'scale_m_per_svg_unit', 'rotation_deg')
    if not all(finite(transform.get(k)) for k in keys) or not (finite(transform.get('scale_m_per_svg_unit')) and transform['scale_m_per_svg_unit'] > 0):
        pending.append('尚缺完整的實測公尺比例與樓層轉換，未具備第 2、7 節要求的正式 floors.json。')
    if any(not finite(f.get('elevation_m')) for f in floors['floors']):
        pending.append('樓層 elevation_m 尚未確認。')
    if graph.get('building_id_status') == 'provisional' or graph['coordinate_system_id'].endswith('PENDING'):
        pending.append('Building ID 與 coordinate_system_id 尚待整合組定案。')
    if graph.get('coordinate_reference', {}).get('status') == 'origin_defined_scale_pending':
        pending.append('正式原點依 PR #15 已定案；實測比例、上層圖面現場對齊及 A129 控制點實體對應仍待確認。')
    if wall_width_pending:
        pending.append('封閉牆體的寬度僅由原圖線寬展開，實際牆厚尚未確認。')
    if any(n.get('temporary_id') for n in graph['nodes']):
        ids = ', '.join(n['id'] for n in graph['nodes'] if n.get('temporary_id'))
        pending.append('仍有待確認的地點暫名：' + ids + '。')
    if graph.get('navigation_components'):
        pending.append('本層存在分離導航區域：' + graph['navigation_components']['reason'])
    if graph.get('vertical_access'):
        pending.append('RF 電梯已確認不到 RF，屋頂門封鎖；維持禁止跨層接入。' if graph['vertical_access']['elevator_reachability'] == 'not_served' else 'RF 電梯是否停靠仍待現勘；目前禁止跨層接入 RF，不能將未確認解讀為無法抵達。')
    return pending
