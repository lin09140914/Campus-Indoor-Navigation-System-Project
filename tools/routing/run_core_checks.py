"""Compile the pure Kotlin core, then compare it against independent Dijkstra.
Run from any directory with Python 3, JDK and kotlinc available on PATH.
This does not compile the Android JSON adapter or build an APK.
"""
import argparse
from route_fixture import READER, export_fixture
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / 'app/src/main/java/com/example/campusindoornavigation/routing/RoutePlanner.kt'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--synthetic-only', action='store_true')
    args = parser.parse_args()
    compiler = shutil.which('kotlinc') or shutil.which('kotlinc.bat')
    java = shutil.which('java')
    if not compiler or not java:
        parser.error('kotlinc and java must be installed and on PATH')
    with tempfile.TemporaryDirectory() as tmp:
        jar = Path(tmp) / 'route-check.jar'
        subprocess.run([compiler, str(READER), str(CORE), str(CORE.with_name('RouteGeometry.kt')), str(CORE.with_name('RouteValidator.kt')), str(Path(__file__).with_name('RouteCoreCheck.kt')), '-include-runtime', '-d', str(jar)], check=True)
        command = [java, '-Xmx512m', '-jar', str(jar)]
        if not args.synthetic_only:
            fixture = Path(tmp) / 'building.tsv'
            export_fixture(ROOT / 'app/src/main/assets/navigation', fixture)
            command.append(str(fixture))
        subprocess.run(command, check=True)


if __name__ == '__main__':
    main()
