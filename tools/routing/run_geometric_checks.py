"""Exercise production geometry with the reviewed Engineering 5 bundle."""
from pathlib import Path
import shutil
import subprocess
import tempfile

from route_fixture import READER, export_fixture


def main():
    root = Path(__file__).resolve().parents[2]
    bundle = root / 'app/src/main/assets/navigation'
    core = root / 'app/src/main/java/com/example/campusindoornavigation/routing'
    compiler = shutil.which('kotlinc') or shutil.which('kotlinc.bat')
    if not compiler or not shutil.which('java'):
        raise SystemExit('Add kotlinc and java to PATH.')
    with tempfile.TemporaryDirectory() as tmp:
        fixture = Path(tmp) / 'graph.tsv'
        jar = Path(tmp) / 'geometry.jar'
        export_fixture(bundle, fixture)
        sources = [READER, Path(__file__).with_name('RouteGeometricCheck.kt'),
                   core / 'RouteGeometry.kt', core / 'RoutePlanner.kt', core / 'RouteValidator.kt']
        subprocess.run([compiler, *map(str, sources), '-include-runtime', '-d', str(jar)], check=True)
        subprocess.run(['java', '-Xmx768m', '-jar', str(jar), str(bundle), str(fixture)], check=True)
    print('Geometric matching checks passed.')


if __name__ == '__main__':
    main()
