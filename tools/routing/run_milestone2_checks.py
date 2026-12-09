"""Pure Kotlin/JVM milestone 2 checks, optional real draft fixtures from a local checkout.
Run: python tools/routing/run_milestone2_checks.py [--floors 1 2 3]
"""
import argparse
import json
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / 'app/src/main/java/com/example/campusindoornavigation/routing'


def export_fixture(graph_path, destinations_path, target):
    g = json.loads(graph_path.read_text(encoding='utf-8'))
    d = json.loads(destinations_path.read_text(encoding='utf-8'))
    rows = [['G', g['building_id'], g['map_version'], g['coordinate_system_id'], g['unit'], g['status']],
            ['C', d['building_id'], d['map_version']]]
    rows += [['N', *(n[k] for k in ('id', 'x', 'z', 'floor', 'type'))] for n in g['nodes']]
    rows += [['E', *(e[k] for k in ('a', 'b', 'w', 'kind'))] for e in g['edges']]
    rows += [['D', *(x[k] for k in ('id', 'name', 'floor', 'node_id', 'category'))] for x in d['locations']]
    if any(any(ch in str(v) for ch in '\t\r\n') for row in rows for v in row):
        raise ValueError('Unsupported tab/newline in fixture')
    target.write_text('\n'.join('\t'.join(map(str, row)) for row in rows)+'\n', encoding='utf-8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--floors', nargs='+', type=int, choices=[1, 2, 3], default=[])
    args = parser.parse_args()
    compiler = shutil.which('kotlinc') or shutil.which('kotlinc.bat')
    java = shutil.which('java')
    if not compiler or not java:
        parser.error('JDK and kotlinc must be on PATH')
    with tempfile.TemporaryDirectory() as temp:
        jar = Path(temp)/'route-m2.jar'
        subprocess.run([compiler, *(str(CORE/x) for x in ('RoutePlanner.kt','RouteGeometry.kt','RouteDataset.kt','RouteValidator.kt')),
                        str(Path(__file__).with_name('RouteMilestone2Check.kt')), '-include-runtime','-d',str(jar)],check=True)
        cmd = [java,'-Xmx512m','-jar',str(jar)]
        for f in args.floors:
            data = ROOT/'data'/'drafts'/f'floor-{f}'
            tsv = Path(temp)/f'floor-{f}.tsv'
            export_fixture(data/'graph.json',data/'destinations.json',tsv)
            cmd += [str(tsv),str(ROOT/'data'/'svg'/f'floor-{f}.svg')]
        subprocess.run(cmd,check=True)


if __name__ == '__main__':
    main()
