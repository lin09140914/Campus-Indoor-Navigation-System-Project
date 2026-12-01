"""Regressions for proposed origin registration and independent datum markers."""
import json
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET
from coordinate_reference import validate_reference

ROOT = Path(__file__).resolve().parents[1]
S = '{http://www.w3.org/2000/svg}'


class CoordinateReferenceTests(unittest.TestCase):
    def load(self, floor=1):
        svg = ET.parse(ROOT / f'data/svg/floor-{floor}.svg').getroot()
        directory = ROOT / f'data/drafts/floor-{floor}'
        graph = json.loads((directory / 'graph.json').read_text(encoding='utf-8'))
        floors = json.loads((directory / 'floors.pending.json').read_text(encoding='utf-8'))
        return svg, graph, floors

    def test_all_three_floor_registrations_pass(self):
        for floor in (1, 2, 3):
            validate_reference(ROOT, *self.load(floor))

    def test_a129_cannot_replace_settled_svg_page_corner(self):
        svg, graph, floors = self.load()
        svg.find('.//' + S + 'g[@id="reference-origin-eng5"]').set('data-origin-u', '36.08')
        with self.assertRaises(ValueError):
            validate_reference(ROOT, svg, graph, floors)

    def test_independent_floor_shift_is_rejected(self):
        svg, graph, floors = self.load(2)
        graph['draft_transform']['origin_u_svg'] += 10
        with self.assertRaises(ValueError):
            validate_reference(ROOT, svg, graph, floors)

    def test_correspondence_must_match_wall_corners_not_just_page_size(self):
        svg, graph, floors = self.load(3)
        for wall in svg.find(S + 'g[@id="walls"]').iter(S + 'path'):
            wall.set('data-source-centerline', 'M 0,0 L 1,0')
        with self.assertRaises(ValueError):
            validate_reference(ROOT, svg, graph, floors)


if __name__ == '__main__':
    unittest.main()
