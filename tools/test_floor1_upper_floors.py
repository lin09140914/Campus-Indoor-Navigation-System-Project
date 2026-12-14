"""4F / RF draft-specific regressions for declared topology and reference evidence."""
import copy
import json
import math
from pathlib import Path
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

from coordinate_reference import validate_reference
from validate_floor1_contract import validate_contract, formal_pending

ROOT = Path(__file__).resolve().parents[1]


class UpperFloorTests(unittest.TestCase):
    def docs(self, floor):
        directory = ROOT / f'data/drafts/floor-{floor}'
        return [json.loads((directory / file).read_text(encoding='utf-8')) for file in
                ('graph.json', 'node_map.json', 'destinations.json', 'floors.pending.json')]

    def test_both_registrations_pass_but_measurement_and_rf_access_remain_pending(self):
        for floor in (4, 5):
            graph, mapping, destinations, floors = self.docs(floor)
            self.assertTrue(validate_contract(graph, mapping, destinations, floors))
            self.assertTrue(formal_pending(graph, floors))
            validate_reference(ROOT, ET.parse(ROOT / f'data/svg/floor-{floor}.svg').getroot(), graph, floors)
        graph, _, _, floors = self.docs(5)
        self.assertTrue(any('分離導航' in item for item in formal_pending(graph, floors)))

    def test_rf_component_declaration_rejects_forged_membership_and_shortcuts(self):
        docs = self.docs(5)
        docs[0]['navigation_components']['groups'][0]['node_ids'].pop()
        with self.assertRaisesRegex(ValueError, '導航分區'):
            validate_contract(*docs)
        docs = self.docs(5)
        a, b = 'F5-STAIR-A-WEST', 'F5-STAIR-A-EAST'
        nodes = {n['id']: n for n in docs[0]['nodes']}
        docs[0]['edges'].append(dict(a=a, b=b, w=math.hypot(nodes[a]['x']-nodes[b]['x'], nodes[a]['z']-nodes[b]['z']), kind='walk'))
        with self.assertRaisesRegex(ValueError, '導航分區'):
            validate_contract(*docs)

    def test_missing_reference_document_is_rejected(self):
        graph, _, _, floors = self.docs(4)
        graph['coordinate_reference']['definition_path'] = 'docs/maps/nonexistent-reference.md'
        with self.assertRaisesRegex(ValueError, '說明文件不存在'):
            validate_reference(ROOT, ET.parse(ROOT / 'data/svg/floor-4.svg').getroot(), graph, floors)

    def test_same_floor_duplicate_coordinate_is_rejected_even_with_unique_ids_and_anchors(self):
        docs = self.docs(4)
        original = docs[0]['nodes'][0]
        duplicate = dict(original, id='DUPLICATE-POSITION')
        docs[0]['nodes'].append(duplicate)
        docs[1]['entries'].append(dict(node_id=duplicate['id'], floor=4, svg_anchor_id='anchor-unique-duplicate'))
        with self.assertRaisesRegex(ValueError, '同樓層節點座標重複'):
            validate_contract(*docs)

    def test_equal_xz_on_different_floors_is_allowed(self):
        docs = self.docs(4)
        duplicate = dict(docs[0]['nodes'][0], id='OTHER-FLOOR-SAME-XZ', floor=3)
        docs[0]['nodes'].append(duplicate)
        docs[1]['entries'].append(dict(node_id=duplicate['id'], floor=3, svg_anchor_id='anchor-other-floor-same-xz'))
        docs[3]['floors'].append(dict(docs[3]['floors'][0], floor=3, label='3F'))
        docs[0]['navigation_components']['groups'].append(dict(id='OTHER-FLOOR', node_ids=[duplicate['id']], terminal_ids=[]))
        self.assertTrue(validate_contract(*docs))

    def test_rf_pending_status_blocks_both_stair_and_elevator_cross_floor_edges(self):
        for kind in ('stair', 'elev'):
            docs = self.docs(5)
            original = next(n for n in docs[0]['nodes'] if n['id'] == 'F5-STAIR-A-EAST')
            below = dict(original, id='F4-CROSS-FLOOR-CANDIDATE', floor=4)
            docs[0]['nodes'].append(below)
            docs[0]['edges'].append(dict(a=original['id'], b=below['id'], w=3, kind=kind))
            with self.subTest(kind=kind), self.assertRaisesRegex(ValueError, 'RF 待現勘，禁止跨層接入'):
                validate_contract(*docs)
        docs = self.docs(5)
        docs[0]['nodes'][0]['type'] = 'elev'
        with self.assertRaisesRegex(ValueError, 'RF 電梯停靠尚未確認'):
            validate_contract(*docs)

    def test_rf_pending_status_cannot_be_enabled_without_site_review(self):
        docs = self.docs(5)
        docs[0]['vertical_access']['cross_floor_enabled'] = True
        with self.assertRaisesRegex(ValueError, 'RF 待現勘通行狀態無效'):
            validate_contract(*docs)
        docs = self.docs(5)
        del docs[0]['vertical_access']
        with self.assertRaisesRegex(ValueError, 'RF 必須保留'):
            validate_contract(*docs)

    def test_rf_tolerance_cannot_hide_a_fabricated_source_floor_corner(self):
        graph, _, _, floors = self.docs(5)
        registry = json.loads((ROOT / graph['coordinate_reference']['registry_path']).read_text(encoding='utf-8'))
        # A .02 error fits RF's .1 registration tolerance, but is not a real 1F corner.
        fabricated = copy.deepcopy(registry)
        p = next(p for p in fabricated['floors'][0]['control_points'] if p['id'] == 'RF-east-shaft-NW')
        p['svg'][0] += .02
        with patch('coordinate_reference.json.loads', return_value=fabricated):
            with self.assertRaisesRegex(ValueError, '來源 1F 控制點'):
                validate_reference(ROOT, ET.parse(ROOT / 'data/svg/floor-5.svg').getroot(), graph, floors)


if __name__ == '__main__':
    unittest.main()
