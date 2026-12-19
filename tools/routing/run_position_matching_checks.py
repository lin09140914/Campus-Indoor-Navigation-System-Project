"""Generate isolated test graph using actual map builder, then run production Kotlin against Dijkstra."""
import argparse,json,shutil,subprocess,tempfile
from pathlib import Path
CORE = 'app/src/main/java/com/example/campusindoornavigation/routing/'

HERE=Path(__file__).resolve().parent

def export(bundle):
    g=json.loads((bundle/'graph.json').read_text(encoding='utf-8'))
    d=json.loads((bundle/'destinations.json').read_text(encoding='utf-8'))
    rows=[['G',g['building_id'],g['map_version'],g['coordinate_system_id'],g['unit'],g['status']],['C',d['building_id'],d['map_version']]]
    rows += [['N',*(n[k] for k in ('id','x','z','floor','type'))] for n in g['nodes']]
    rows += [['E',*(e[k] for k in ('a','b','w','kind'))] for e in g['edges']]
    rows += [['D',*(x[k] for k in ('id','name','floor','node_id','category'))] for x in d['locations']]
    if any(any(c in str(v) for c in '\t\n\r') for r in rows for v in r):raise ValueError('Unexpected TSV special character')
    (bundle/'fixture.tsv').write_text('\n'.join('\t'.join(map(str,r)) for r in rows)+'\n',encoding='utf-8')

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--repo',type=Path,default=Path.cwd());p.add_argument('--synthetic-only',action='store_true');a=p.parse_args()
    repo=a.repo.resolve(); core=repo/CORE
    kotlin=shutil.which('kotlinc') or shutil.which('kotlinc.bat');java=shutil.which('java');node=shutil.which('node')
    if not kotlin or not java or not node and not a.synthetic_only:p.error('Install kotlinc, JDK and Node on PATH')
    with tempfile.TemporaryDirectory(prefix='eng5-route-local-test-') as temp:
        tmp=Path(temp);jar=tmp/'route.jar';args=[]
        if not a.synthetic_only:
            subprocess.run([node,str(HERE/'build_test_bundle.mjs'),str(repo),str(tmp)],check=True)
            for n in ('official','hypothetical'):
                bundle=tmp/n;export(bundle);args.append(str(bundle))
        cmd=[kotlin,*[str(core/f) for f in ('RoutePlanner.kt','RouteGeometry.kt','RouteValidator.kt')],str(HERE/'RouteBuildingCheck.kt'),'-include-runtime','-d',str(jar)]
        subprocess.run(cmd,check=True)
        subprocess.run([java,'-Xmx768m','-jar',str(jar),*args],check=True)
    print('Temporary fixtures removed; no repository graph/SVG/assembly files modified.')

if __name__=='__main__':main()
