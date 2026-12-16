"""Compare the app bundle with Dijkstra without opening unconfirmed connections."""
import argparse, shutil, subprocess, tempfile
from route_fixture import READER, export_fixture
from pathlib import Path
CORE = 'app/src/main/java/com/example/campusindoornavigation/routing/'

HERE=Path(__file__).resolve().parent

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--repo',type=Path,default=Path.cwd());p.add_argument('--synthetic-only',action='store_true');a=p.parse_args()
    repo=a.repo.resolve(); core=repo/CORE
    kotlin=shutil.which('kotlinc') or shutil.which('kotlinc.bat');java=shutil.which('java')
    if not kotlin or not java:p.error('Install kotlinc and JDK on PATH')
    with tempfile.TemporaryDirectory(prefix='eng5-route-local-test-') as temp:
        tmp=Path(temp);jar=tmp/'route.jar';args=[]
        if not a.synthetic_only:
            bundle=repo/'app/src/main/assets/navigation'
            export_fixture(bundle, tmp/'fixture.tsv')
            args=[str(bundle),str(tmp/'fixture.tsv')]
        cmd=[kotlin,str(READER),*[str(core/f) for f in ('RoutePlanner.kt','RouteGeometry.kt','RouteValidator.kt')],str(HERE/'RouteBuildingCheck.kt'),'-include-runtime','-d',str(jar)]
        subprocess.run(cmd,check=True)
        subprocess.run([java,'-Xmx768m','-jar',str(jar),*args],check=True)
    print('Temporary fixtures removed; no repository graph/SVG/assembly files modified.')

if __name__=='__main__':main()
