"""Export the public access contract used by RouteJson to JVM checks."""
import json
from pathlib import Path

READER = Path(__file__).with_name('RouteFixture.kt')


def export_fixture(bundle, target):
    graph, places = [json.loads((bundle / name).read_text(encoding='utf-8-sig'))
                     for name in ('graph.json', 'destinations.json')]
    access = graph['site_access']
    if access['profile'] != 'conservative_public':
        raise ValueError('Review the new access profile before testing')

    def public(item):
        flag = item.get('public_navigation', True)
        if not isinstance(flag, bool):
            raise ValueError('Invalid public_navigation')
        return str(flag).lower()

    def edge(tag, item):
        return [tag, item['a'], item['b'], item['w'], item['kind']]

    rows = [['G', graph['building_id'], graph['map_version'], graph['coordinate_system_id'],
             graph['unit'], graph['status'], access['profile']],
            ['C', places['building_id'], places['map_version']]]
    for floor in access['floors']:
        rows.extend(edge('X', e) for e in floor['excluded_edges'])
        rows.extend(['B', rule['node_id']] for rule in floor['node_rules'] if public(rule) == 'false')
    rows.extend(['N', n['id'], n['x'], n['z'], n['floor'], n['type'], public(n)] for n in graph['nodes'])
    rows.extend(edge('E', e) for e in graph['edges'])
    rows.extend(['D', p['id'], p['name'], p['floor'], p['node_id'], p['category'], public(p)]
                for p in places['locations'])
    if any(c in str(v) for row in rows for v in row for c in '\t\r\n'):
        raise ValueError('Unsupported TSV character')
    target.write_text(''.join('\t'.join(map(str, row)) + '\n' for row in rows), encoding='utf-8')
