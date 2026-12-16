"""Read-only local SVG/Kotlin matching lab. Run from the repository root."""
import argparse, csv, json, math, shutil, subprocess, tempfile, webbrowser
from pathlib import Path
from route_fixture import READER, export_fixture
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlparse, parse_qs

CORE = 'app/src/main/java/com/example/campusindoornavigation/routing'
ASSETS = 'app/src/main/assets/navigation'
KOTLIN = r'''package com.example.campusindoornavigation.routing
import java.io.File
fun main(args:Array<String>) {
    val dir=File(args[0])
    val (graph,places)=readFixture(File(args[1]))
    val open=graph.openIds()
    val geometry=RouteGeometry.fromSvg(graph,graph.nodes.map{it.floor}.distinct().map{RouteFloorSvg(it,File(dir,"svg/floor-$it.svg").readText())})
    val planner=RoutePlanner(places,true,geometry)
    println("READY"); System.out.flush()
    while(true){
        val line=readlnOrNull() ?: break
        try {
            val a=line.split('\t'); val p=RoutePosition(a[0].toDouble(),a[1].toDouble(),a[2].toInt())
            val start=RouteStart(graph.buildingId,graph.mapVersion,graph.coordinateSystemId,p,0.0,"2026-12-09T00:00:00Z")
            // Ask the actual planner. A self-contained same-floor target normally suffices;
            // if unreachable, try all same-floor targets to distinguish no route from no match.
            val targets=places.locations.filter{it.floor==p.floor && it.publicNavigation && it.nodeId in open}
            var result=planner.findRouteDetailed(graph,start,targets.first().id,"any")
            if(result is RouteSearchResult.NoRoute) for(goal in targets.drop(1)) {
                result=planner.findRouteDetailed(graph,start,goal.id,"any")
                if(result !is RouteSearchResult.NoRoute) break
            }
            when(val r=result){
                is RouteSearchResult.Success -> {
                    val access = r.approach
                    val points = access?.points?.joinToString(";") { "${it.x},${it.z}" }.orEmpty()
                    val length = access?.length?.toString().orEmpty()
                    println("${r.matchKind}\t${r.route.path.first().id}\t$length\t$points")
                }
                is RouteSearchResult.PositionFailure -> println("${r.reason}\t")
                is RouteSearchResult.NoRoute -> println("NO_ROUTE\t")
            }
        } catch(e:Exception){println("ERROR\t"+(e.message?:e.javaClass.simpleName).replace('\t',' ').replace('\n',' '))}
        System.out.flush()
    }
}
'''
def decode_match(line):
    kind, _, value = line.rstrip('\r\n').partition('\t')
    if not kind:
        raise RuntimeError('Kotlin process stopped.')
    if kind == 'ERROR':
        return dict(kind=kind, node='', error=value, points=[], length=None)
    node, _, detail = value.partition('\t')
    length, _, coords = detail.partition('\t')
    points = [list(map(float, pair.split(','))) for pair in coords.split(';') if pair]
    return dict(kind=kind, node=node, error='', points=points,
                length=float(length) if length else None)

HTML = r'''<!doctype html><html lang="zh-Hant"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>工程五館｜定位匹配實驗室</title><style>
*{box-sizing:border-box}body{margin:0;background:#f4f6f8;color:#19232d;font:15px system-ui,sans-serif}header{padding:15px 20px;background:white;border-bottom:1px solid #d9e0e7}h1{font-size:21px;margin:0 0 6px}p{margin:6px 0}main{display:grid;grid-template-columns:minmax(0,1fr) 310px;gap:12px;padding:12px;height:calc(100dvh - 90px)}section,aside{background:white;border:1px solid #d9e0e7;border-radius:9px;min-width:0;overflow:auto}section{display:flex;flex-direction:column}#tools{display:flex;gap:8px;align-items:center;flex-wrap:wrap;padding:10px;border-bottom:1px solid #d9e0e7}#map{flex:1;min-height:340px;overflow:hidden;background:#fff;touch-action:none}#map>svg{width:100%;height:100%;display:block;cursor:crosshair;user-select:none}aside{padding:14px}button,select,input{font:inherit;padding:6px 8px;border:1px solid #bbc6d2;border-radius:5px;background:white}button{cursor:pointer}input[type=number]{width:103px}label{font-size:13px}small{color:#526270}#result{padding:12px;border:1px solid #cbd5df;border-radius:6px;white-space:pre-wrap;overflow-wrap:anywhere;margin:12px 0;font-weight:600}#history{padding-left:20px;font-size:12px;overflow-wrap:anywhere}#history li{margin:6px 0}h2{font-size:16px;margin:14px 0 8px}.legend{font-size:12px;color:#475569} @media(max-width:850px){main{display:flex;flex-direction:column;height:auto}#map{height:65vh;flex:none}}
</style><header><h1>工程五館｜定位匹配實驗室</h1><small>實際本機 Kotlin RoutePlanner · 原始 SVG · 只讀測試，不修改 Git 或圖資</small></header><main><section><div id="tools"><label>樓層 <select id="floor"></select></label><button id="plus">放大 +</button><button id="minus">縮小 −</button><button id="reset">全圖</button><label><input id="edges" type="checkbox" checked>導航邊</label><label><input id="nodes" type="checkbox" checked>節點</label><label><input id="traces" type="checkbox" checked>定位紀錄</label><label>定位標記 <select id="markerSize"><option value="0.65">極小</option><option value="1" selected>精細</option><option value="1.7">較大</option><option value="0">隱藏</option></select></label><span class="legend">滾輪縮放；拖曳平移；點擊選點</span></div><div id="map"></div></section><aside><h2>1F 繞行案例</h2>
<button id="caseA">A 雙轉角</button> <button id="caseB">B 隔間</button>
<p><label><input type="checkbox" id="chord" checked>顯示直線對照</label></p>
<h2>測試座標</h2><label>X <input type="number" step="any" id="x" value="866"></label> <label>Z <input type="number" step="any" id="z" value="322"></label><p><button id="test">測試此座標</button> <button id="copy">複製結果</button></p><div id="result">載入中</div><p class="legend">藍色十字中心＝輸入；綠點＝匹配節點；橙點＝歷史定位。標記固定螢幕大小，不隨地圖放大。藍線＝Kotlin 接入路徑，紫點＝轉折，紅虛線＝直線對照。</p><h2>定位紀錄</h2><select id="trace"><option value="">選擇 1F 定位紀錄</option></select><h2>歷史測試</h2><button id="clear">清除紀錄</button><ol id="history"></ol><small>此工具測試起點匹配，並嘗試同樓層目的地；不測量 Wi-Fi 定位精度。接入段止於第一個匹配節點。</small></aside></main><script>
const $=id=>document.getElementById(id), NS='http://www.w3.org/2000/svg';let data,svg,base,box,groups={},last=null,seq=0,loading=0,drag=null;
function elem(tag,attrs,parent){const n=document.createElementNS(NS,tag);for(const [k,v] of Object.entries(attrs))n.setAttribute(k,v);parent.append(n);return n}
function updateMarkerSizes(){if(!svg)return;const m=svg.getScreenCTM();if(!m)return;const scale=Math.hypot(m.a,m.b);if(!Number.isFinite(scale)||scale<=0)return;for(const c of svg.querySelectorAll('[data-pixel-radius]'))c.setAttribute('r',Number(c.dataset.pixelRadius)/scale);for(const g of svg.querySelectorAll('[data-pixel-crosshair]')){const k=Number($('markerSize').value);g.style.display=k===0?'none':'';g.setAttribute('transform',`translate(${g.dataset.x} ${g.dataset.z}) scale(${(k||1)/scale})`)}}
function setBox(b){box=b;svg.setAttribute('viewBox',b.join(' '));updateMarkerSizes()}
new ResizeObserver(updateMarkerSizes).observe($('map'));
$('markerSize').onchange=updateMarkerSizes;
function point(e){let p=svg.createSVGPoint();p.x=e.clientX;p.y=e.clientY;return p.matrixTransform(svg.getScreenCTM().inverse())}
function zoom(f,c){if(!svg)return;const [x,y,w,h]=box;c=c||{x:x+w/2,y:y+h/2};if(w*f<base[2]/100||w*f>base[2]*4)return;setBox([c.x+(x-c.x)*f,c.y+(y-c.y)*f,w*f,h*f])}
function visibility(){for(const k of ['nodes','edges','traces'])if(groups[k])groups[k].style.display=$(k).checked?'':'none'}
async function loadFloor(){const token=++loading;++seq;last=null;$('result').textContent='載入樓層…';const f=+$('floor').value;const r=await fetch('/svg?floor='+f);if(!r.ok)throw Error(await r.text());const txt=await r.text();if(token!==loading)return;const doc=new DOMParser().parseFromString(txt,'image/svg+xml');if(doc.querySelector('parsererror'))throw Error('SVG 解析失敗');svg=document.importNode(doc.documentElement,true);svg.querySelectorAll('script,foreignObject').forEach(n=>n.remove());$('map').replaceChildren(svg);base=svg.getAttribute('viewBox').trim().split(/[ ,]+/).map(Number);setBox(base.slice());groups={};for(const k of ['edges','nodes','traces','mark'])groups[k]=elem('g',{'pointer-events':'none'},svg);
 const nodes=data.graph.nodes.filter(n=>n.floor===f),index=new Map(nodes.map(n=>[n.id,n]));for(const e of data.graph.edges){const a=index.get(e.a),b=index.get(e.b);if(a&&b)elem('line',{x1:a.x,y1:a.z,x2:b.x,y2:b.z,stroke:'#263238','stroke-width':1,'vector-effect':'non-scaling-stroke',opacity:.65},groups.edges)}for(const n of nodes){const c=elem('circle',{cx:n.x,cy:n.z,r:2.2,'data-pixel-radius':2.2,fill:n.type==='door'?'#7c3aed':'#20262d'},groups.nodes);elem('title',{},c).textContent=n.id}if(f===1)for(const t of data.traces)elem('circle',{cx:t.x,cy:t.z,r:2.5,'data-pixel-radius':2.5,fill:'#f59e0b',opacity:.7},groups.traces);visibility();updateMarkerSizes();$('result').textContent='請點擊地圖或輸入座標';
 svg.onwheel=e=>{e.preventDefault();zoom(Math.exp(Math.max(-2,Math.min(2,e.deltaY/500))),point(e))};svg.onpointerdown=e=>{if(e.button!==0)return;const p=point(e);drag={id:e.pointerId,sx:e.clientX,sy:e.clientY,p,box:box.slice(),moved:false};svg.setPointerCapture(e.pointerId)};svg.onpointermove=e=>{if(!drag)return;if(Math.hypot(e.clientX-drag.sx,e.clientY-drag.sy)>4)drag.moved=true;if(drag.moved){const p=point(e);setBox([box[0]+drag.p.x-p.x,box[1]+drag.p.y-p.y,box[2],box[3]])}};svg.onpointerup=e=>{if(!drag)return;const d=drag;drag=null;if(!d.moved){const p=point(e);choose(p.x,p.y)}};svg.onpointercancel=()=>drag=null;
}
function toggleChord(){
  const line=groups.mark?.querySelector('.chord');
  if(line) line.style.display=$('chord').checked?'':'none';
}
$('chord').onchange=toggleChord;
async function example(x,z){
  if(!data)return;
  $('floor').value='1';
  const expected=loading+1;
  await loadFloor();
  if(expected!==loading)return;
  setBox([535,165,170,135]);
  await choose(x,z);
}
$('caseA').onclick=()=>example(609.2764119217082,233.30230665829149);
$('caseB').onclick=()=>example(589.3001361209965,237.29038027638194);
function mark(x,z,n,points=[]){
  const g=groups.mark;
  g.replaceChildren();
  if(n){
    if(points.length>2){
      elem('line',{class:'chord',x1:x,y1:z,x2:n.x,y2:n.z,stroke:'#c43a31',
        'stroke-width':1.5,'stroke-dasharray':'5 4','vector-effect':'non-scaling-stroke'},g);
      toggleChord();
    }
    if(points.length>=2){
      elem('polyline',{points:points.map(p=>p.join(',')).join(' '),fill:'none',
        stroke:'#165ee2','stroke-linejoin':'round','stroke-width':3,'vector-effect':'non-scaling-stroke'},g);
      for(const [cx,cy] of points.slice(1,-1)){
        elem('circle',{cx,cy,r:3,'data-pixel-radius':3,fill:'#aa17bf',stroke:'white',
          'stroke-width':0.7,'vector-effect':'non-scaling-stroke'},g);
      }
    }
    elem('circle',{cx:n.x,cy:n.z,r:3,'data-pixel-radius':3,fill:'#16a34a',stroke:'white','stroke-width':0.8,'vector-effect':'non-scaling-stroke'},g)}const cursor=elem('g',{'data-pixel-crosshair':'1','data-x':x,'data-z':z},g);const shape='M-7 0 H-2 M2 0 H7 M0 -7 V-2 M0 2 V7';elem('path',{d:shape,stroke:'white','stroke-width':2.5,fill:'none'},cursor);elem('path',{d:shape,stroke:'#2563eb','stroke-width':1,fill:'none'},cursor);elem('circle',{cx:0,cy:0,r:0.85,fill:'#2563eb'},cursor);updateMarkerSizes()}
async function choose(x,z){if(!svg||!Number.isFinite(x)||!Number.isFinite(z))return;const token=++seq,f=+$('floor').value;$('x').value=x.toFixed(6);$('z').value=z.toFixed(6);mark(x,z,null);$('result').textContent='Kotlin 測試中…';try{const r=await fetch('/match?'+new URLSearchParams({x,z,floor:f}));const j=await r.json();if(token!==seq)return;const n=data.graph.nodes.find(n=>n.id===j.node&&n.floor===f);mark(x,z,n,j.points);const msg={EXACT:'剛好位於節點',DIRECT:j.points?.length>2?'繞行接入':j.points?.length===2?'直線接入':'節點匹配',ROOM_DOOR:'房間門口備用匹配',INVALID_AREA:'牆內或非法區域',NO_SAFE_MATCH:'無安全匹配點',AMBIGUOUS_NODE:'座標對應多個節點',NO_ROUTE:'沒有可達的同層目的地',ERROR:'測試錯誤'}[j.kind]||j.kind;last=`${j.kind} — ${msg}\n${f===5?'RF':f+'F'} (${x.toFixed(6)}, ${z.toFixed(6)})${j.node?'\n節點: '+j.node:''}${n?'\n直線距離: '+Math.hypot(x-n.x,z-n.z).toFixed(3)+' SVG-unit':''}${j.length!=null?'\n接入距離: '+j.length.toFixed(3)+' SVG-unit · '+j.points.length+' 點\n'+j.points.map(([u,v])=>'('+u.toFixed(3)+', '+v.toFixed(3)+')').join(' → '):''}${j.error?'\n'+j.error:''}`;$('result').textContent=last;$('result').style.color=['EXACT','DIRECT','ROOM_DOOR'].includes(j.kind)?'#166534':'#9a3412';const li=document.createElement('li');li.textContent=last.replaceAll('\n',' | ');$('history').prepend(li)}catch(e){if(token===seq)$('result').textContent=String(e)}}
$('plus').onclick=()=>zoom(.7);$('minus').onclick=()=>zoom(1/.7);$('reset').onclick=()=>setBox(base.slice());for(const k of ['edges','nodes','traces'])$(k).onchange=visibility;$('floor').onchange=()=>loadFloor().catch(e=>$('result').textContent=e);$('test').onclick=()=>choose(Number($('x').value),Number($('z').value));$('clear').onclick=()=>$('history').replaceChildren();$('copy').onclick=async()=>{if(last)try{await navigator.clipboard.writeText(last)}catch(e){prompt('複製結果',last)}};$('trace').onchange=async()=>{const t=data.traces[Number($('trace').value)];if($('trace').value===''||!t)return;if($('floor').value!=='1'){$('floor').value='1';await loadFloor()}choose(t.x,t.z)};
(async()=>{data=await(await fetch('/data')).json();for(const f of [...new Set(data.graph.nodes.map(n=>n.floor))].sort((a,b)=>a-b))$('floor').add(new Option(f===5?'RF':f+'F',f));data.traces.forEach((t,i)=>$('trace').add(new Option(`${i+1}: ${t.label} (${t.x.toFixed(1)}, ${t.z.toFixed(1)})`,i)));await loadFloor()})().catch(e=>$('result').textContent=String(e));
</script></html>'''

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--repo',type=Path,default=Path.cwd());ap.add_argument('--port',type=int,default=8765);args=ap.parse_args()
    root=args.repo.resolve(); core=root/CORE; bundle=root/ASSETS
    if not (core/'RoutePlanner.kt').exists(): raise SystemExit('Run from repository root.')
    if 'findRouteDetailed' not in (core/'RoutePlanner.kt').read_text(encoding='utf-8-sig'): raise SystemExit('Switch to the new position-matching branch first.')
    compiler=shutil.which('kotlinc') or shutil.which('kotlinc.bat');java=shutil.which('java')
    if not compiler or not java: raise SystemExit('Set kotlinc and Java on PATH first.')
    g=json.loads((bundle/'graph.json').read_text(encoding='utf-8-sig'));floors={n['floor'] for n in g['nodes']}
    traces=[]
    for path in sorted((root/'sensor-data/position-traces/2026-12-08').glob('*.csv')):
        with path.open(encoding='utf-8-sig',newline='') as f:
            for r in csv.DictReader(f):
                if r['row_type']=='result' and r['status']=='success': traces.append(dict(label=path.stem[9:17],x=float(r['u']),z=float(r['v'])))
    with tempfile.TemporaryDirectory(prefix='route-matching-lab-') as tmp:
        temp=Path(tmp);src=temp/'RouteMatchingLab.kt';src.write_text(KOTLIN,encoding='utf-8');tsv=temp/'graph.tsv';export_fixture(bundle,tsv);jar=temp/'lab.jar'
        print('Compiling your current Kotlin files (temporary directory only)...',flush=True)
        subprocess.run([compiler,str(READER),*[str(core/f) for f in ('RoutePlanner.kt','RouteGeometry.kt','RouteValidator.kt')],str(src),'-include-runtime','-d',str(jar)],check=True)
        proc=subprocess.Popen([java,'-Xmx768m','-jar',str(jar),str(bundle),str(tsv)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,encoding='utf-8',bufsize=1)
        try:
            if proc.stdout.readline().strip()!='READY': raise SystemExit('Kotlin geometry initialization failed.')
            class Handler(BaseHTTPRequestHandler):
                def log_message(self,*a): pass
                def send(self,body,typ,status=200):
                    if isinstance(body,str):body=body.encode('utf-8')
                    self.send_response(status);self.send_header('Content-Type',typ);self.send_header('Content-Length',str(len(body)));self.send_header('Cache-Control','no-store');self.end_headers();self.wfile.write(body)
                def js(self,obj,status=200): self.send(json.dumps(obj,ensure_ascii=False),'application/json; charset=utf-8',status)
                def do_GET(self):
                    u=urlparse(self.path);q=parse_qs(u.query)
                    try:
                        if u.path=='/':self.send(HTML,'text/html; charset=utf-8')
                        elif u.path=='/data':self.js(dict(graph=g,traces=traces))
                        elif u.path=='/svg':
                            f=int(q['floor'][0]);assert f in floors
                            self.send((bundle/'svg'/f'floor-{f}.svg').read_bytes(),'image/svg+xml')
                        elif u.path=='/match':
                            x,z,f=float(q['x'][0]),float(q['z'][0]),int(q['floor'][0]);assert math.isfinite(x) and math.isfinite(z) and f in floors
                            proc.stdin.write(f'{x}\t{z}\t{f}\n');proc.stdin.flush();self.js(decode_match(proc.stdout.readline()))
                        else:self.send('Not found','text/plain',404)
                    except (ValueError,KeyError,AssertionError,RuntimeError,OSError) as e:self.js(dict(kind='ERROR',error=str(e) or 'Invalid request'),400)
            with HTTPServer(('127.0.0.1',args.port),Handler) as server:
                url=f'http://127.0.0.1:{args.port}/';print(f'Open {url} — Ctrl+C to stop.',flush=True);webbrowser.open(url)
                try:server.serve_forever()
                except KeyboardInterrupt:pass
        finally:
            proc.terminate();proc.wait(timeout=10)
    print('Closed. No repository files modified.')
if __name__=='__main__':main()
