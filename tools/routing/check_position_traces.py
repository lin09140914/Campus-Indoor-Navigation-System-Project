"""Read-only field position replay against the existing routing implementation."""
import csv
import json
import math
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

CORE = 'app/src/main/java/com/example/campusindoornavigation/routing'
KOTLIN = r'''package com.example.campusindoornavigation.routing
import java.io.File
fun main(args:Array<String>) {
    val dir=File(args[0]); val rows=File(args[1]).readLines().map{it.split('\t')}
    val m=rows.single{it[0]=="G"}; val d=rows.single{it[0]=="C"}
    val graph=RouteGraph(m[1],m[2],m[3],rows.filter{it[0]=="N"}.map{RouteNode(it[1],it[2].toDouble(),it[3].toDouble(),it[4].toInt(),it[5])},rows.filter{it[0]=="E"}.map{RouteEdge(it[1],it[2],it[3].toDouble(),it[4])},m[4],m[5])
    val places=RouteDestinations(d[1],d[2],rows.filter{it[0]=="D"}.map{RouteLocation(it[1],it[2],it[3].toInt(),it[4],it[5])})
    val geometry=RouteGeometry.fromSvg(graph,graph.nodes.map{it.floor}.distinct().map{RouteFloorSvg(it,File(dir,"svg/floor-$it.svg").readText())})
    val planner=RoutePlanner(places,true,geometry)
    val targets=places.locations.filter{it.floor==1}; check(targets.isNotEmpty())
    var matched=0;var invalid=0;var noSafe=0;var noRoute=0
    for(row in File(args[2]).readLines().map{it.split('\t')}){
        val (label,u,v,timestamp)=row
        val pos=RoutePosition(u.toDouble(),v.toDouble(),1)
        // CSV contains only SVG coordinates, not confidence; 0 is a test placeholder.
        val old=RouteStart(graph.buildingId,args[3],graph.coordinateSystemId,pos,0.0,timestamp)
        val rejected=runCatching{planner.findRouteDetailed(graph,old,targets.first().id,"any")}.exceptionOrNull()
        check(rejected is IllegalArgumentException && rejected.message=="Start / Graph metadata mismatch")
        // Test-only metadata adaptation, allowed by the checked equivalence of 1F source geometry.
        val start=old.copy(mapVersion=graph.mapVersion)
        val result=planner.findRouteDetailed(graph,start,targets.first().id,"any")
        val status=when(result){
            is RouteSearchResult.PositionFailure -> {
                if(result.reason==RoutePositionError.INVALID_AREA) invalid++ else noSafe++
                "POSITION_FAILURE ${result.reason}"
            }
            else -> {
                var success=result as? RouteSearchResult.Success
                if(success==null) for(goal in targets.drop(1)){
                    val next=planner.findRouteDetailed(graph,start,goal.id,"any")
                    if(next is RouteSearchResult.Success){success=next;break}
                }
                if(success!=null){matched++; "${success.matchKind} node=${success.route.path.first().id} goal=${success.route.path.last().id}"}
                else{noRoute++;"NO_ROUTE to all 1F destinations"}
            }
        }
        println("$label ($u, $v): $status")
    }
    println("SUMMARY matched_and_routable=$matched invalid_area=$invalid no_safe_match_or_ambiguous=$noSafe no_route=$noRoute")
    println("Original-version rejection checked for each trace. No production metadata changed.")
}
'''

def read(path): return path.read_text(encoding='utf-8-sig')
def load(path): return json.loads(read(path))
def require(condition, message):
    if not condition: raise SystemExit(message)
def tsv(path, rows):
    require(not any(any(c in str(v) for c in '\t\r\n') for row in rows for v in row),'Unexpected TSV character')
    path.write_text('\n'.join('\t'.join(map(str,row)) for row in rows)+'\n', encoding='utf-8')

def main():
    root=Path.cwd(); bundle=root/'app/src/main/assets/navigation'; core=root/CORE
    require((core/'RoutePlanner.kt').is_file(),'Run from the repository root')
    g=load(bundle/'graph.json'); d=load(bundle/'destinations.json'); manifest=load(bundle/'manifest.json')
    old=load(root/'data/drafts/floor-1/graph.json')
    posfile=root/'sensor-team/fingerprint-localization/src/main/java/com/example/fingerprintlocalization/Position.kt'
    match=re.search(r'const val MAP_VERSION\s*=\s*"([^"]+)"',read(posfile))
    require(match and match.group(1)==old['map_version'],'Localization version differs from reviewed 1F source; stop')
    require(g['map_version']!=old['map_version'],'Versions already equal; update this diagnostic')
    require(all(old[k]==g[k] for k in ('building_id','coordinate_system_id','unit')),'Coordinate system differs; stop')
    entry=next(x for x in manifest['sources'] if x['floor']==1)
    require(manifest['map_version']==g['map_version'] and entry['source_map_version']==old['map_version'],'Manifest mismatch; stop')
    require(old['nodes']==[n for n in g['nodes'] if n['floor']==1],'1F nodes differ; stop')
    ids={n['id'] for n in old['nodes']}
    require(old['edges']==[e for e in g['edges'] if e['a'] in ids and e['b'] in ids],'1F edges differ; stop')
    expected=re.sub(r'data-map-version="[^"]+"',lambda _: 'data-map-version="'+g['map_version']+'"',read(root/entry['source_svg']),count=1)
    expected=re.sub(r'data-graph="[^"]+"','data-graph="../graph.json"',expected,count=1)
    require(expected==read(bundle/entry['bundle_svg']),'1F SVG differs beyond bundle metadata; stop')
    print('PASS: 1F source/bundle nodes, edges, coordinate system and SVG equivalence',flush=True)
    files=sorted((root/'sensor-data/position-traces/2026-12-08').glob('*.csv'))
    require(len(files)==11,f'Expected 11 traces, found {len(files)}')
    traces=[]
    for i,p in enumerate(files,1):
        with p.open(encoding='utf-8-sig',newline='') as f: results=[r for r in csv.DictReader(f) if r['row_type']=='result']
        require(len(results)==1 and results[0]['status']=='success',f'{p.name}: expected one successful result')
        r=results[0];u,v=float(r['u']),float(r['v'])
        require(math.isfinite(u) and math.isfinite(v),f'{p.name}: non-finite coordinates')
        traces.append([f'{i:02d}:{p.stem[9:17]}',u,v,r['started_at_utc']])
    compiler=shutil.which('kotlinc') or shutil.which('kotlinc.bat'); java=shutil.which('java')
    require(compiler and java,'Set kotlinc and Java on PATH first')
    with tempfile.TemporaryDirectory(prefix='eng5-trace-check-') as tmp:
        temp=Path(tmp); src=temp/'RoutePositionTraceCheck.kt'; src.write_text(KOTLIN,encoding='utf-8')
        rows=[['G',g['building_id'],g['map_version'],g['coordinate_system_id'],g['unit'],g['status']],['C',d['building_id'],d['map_version']]]
        rows += [['N',*(n[k] for k in ('id','x','z','floor','type'))] for n in g['nodes']]
        rows += [['E',*(e[k] for k in ('a','b','w','kind'))] for e in g['edges']]
        rows += [['D',*(p[k] for k in ('id','name','floor','node_id','category'))] for p in d['locations']]
        tsv(temp/'graph.tsv',rows);tsv(temp/'traces.tsv',traces)
        jar=temp/'trace.jar'
        subprocess.run([compiler,*[str(core/f) for f in ('RoutePlanner.kt','RouteGeometry.kt','RouteValidator.kt')],str(src),'-include-runtime','-d',str(jar)],check=True)
        subprocess.run([java,'-Xmx768m','-jar',str(jar),str(bundle),str(temp/'graph.tsv'),str(temp/'traces.tsv'),old['map_version']],check=True)
    print('Diagnostic complete. No repository files modified; not a positioning-accuracy evaluation.')

if __name__=='__main__': main()
