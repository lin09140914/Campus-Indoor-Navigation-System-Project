// With the team debug APK installed: node android/verify-main-route.mjs <serial> [adb-path]
import assert from 'node:assert/strict';
import {execFile} from 'node:child_process';
import {writeFile} from 'node:fs/promises';
import {promisify} from 'node:util';
import {setTimeout as delay} from 'node:timers/promises';

const [serial, adb = 'adb'] = process.argv.slice(2);
assert(serial, 'Pass an Android device serial');
const exec = promisify(execFile);
const run = async (...args) => (await exec(adb,['-s',serial,...args],{encoding:'buffer',maxBuffer:12e6,windowsHide:true})).stdout;
const app = 'com.example.campusindoornavigation';
async function waitFor(fn, description) {
  for (let i=0; i<90; i++) {
    const value = await fn();
    if (value) return value;
    await delay(500);
  }
  throw Error('Timed out: ' + description);
}
async function tapText(pattern, scroll, activate = true) {
  const file = '/data/local/tmp/eng5-route-test.xml';
  const bounds = await waitFor(async () => {
    // The accessibility process may restart while a newly booted emulator settles.
    const dump = await run('shell','uiautomator','dump',file).catch(()=>null);
    if (!dump || !String(dump).includes(file)) return null;
    const xml = String(await run('shell','cat',file));
    const tags = xml.match(/<node\b[^>]*>/g) ?? [];
    const boundsOf = tag => tag?.match(/ bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)?.slice(1).map(Number);
    for (const tag of tags) {
      if (!pattern.test(tag.match(/ text="([^"]*)"/)?.[1] ?? '')) continue;
      return boundsOf(tag);
    }
    const list = boundsOf(tags.find(tag=>tag.includes('scrollable="true"')));
    if (scroll && list) {
      const [left,top,right,bottom] = list;
      const x = String(Math.round((left+right)/2));
      const high = String(Math.round(top+(bottom-top)*0.2)), low = String(Math.round(bottom-(bottom-top)*0.2));
      const [from,to] = scroll==='down' ? [low,high] : [high,low];
      await run('shell','input','swipe',x,from,x,to,'650');
    }
  }, String(pattern));
  if (!activate) return;
  const [x,y,right,bottom] = bounds;
  await run('shell','input','tap',String(Math.round((x+right)/2)),String(Math.round((y+bottom)/2)));
  console.log('Selected',String(pattern));
}
await run('shell','am','force-stop',app);
await run('shell','am','start','-n',app+'/.MainActivity');
const pid = await waitFor(async () => String(await run('shell','pidof',app).catch(()=>'' )).trim(),'app process');
const port = String(await run('forward','tcp:0','localabstract:webview_devtools_remote_'+pid)).trim();
let socket;
try {
  async function connect() {
    socket?.close();
    const page = await waitFor(async () => {
      try {
        const list = await (await fetch('http://127.0.0.1:'+port+'/json/list')).json();
        return list.find(p=>p.url.includes('viewer.html'));
      } catch { return false; }
    },'map WebView');
    socket = new WebSocket(page.webSocketDebuggerUrl);
    await new Promise((resolve,reject)=>{socket.onopen=resolve; socket.onerror=reject;});
  }
  await connect();
  let id = 0;
  async function js(expression) {
    const current = ++id;
    return new Promise((resolve,reject) => {
      const receive = event => {
        const data = JSON.parse(event.data);
        if (data.id !== current) return;
        socket.removeEventListener('message',receive);
        if (data.error || data.result.exceptionDetails) reject(Error(JSON.stringify(data)));
        else resolve(data.result.result.value);
      };
      socket.addEventListener('message',receive);
      socket.send(JSON.stringify({id:current,method:'Runtime.evaluate',params:{expression,awaitPromise:true,returnByValue:true}}));
    });
  }
  await waitFor(()=>js("!!window.floorScene?.getObjectByName('navigation-route')"),'native renderMap');
  await js("window.testScene=window.floorScene;window.testCanvas=document.querySelector('canvas');true");
  const overlay = "window.floorScene.getObjectByName('navigation-route')";
  const destination = id => js(overlay+".children.at(-1)?.name === "+JSON.stringify(id));
  await tapText(/選擇目的地/);
  await tapText(/^1F\s+A125\b/);
  await waitFor(()=>destination('A125'),'A125 destination');
  await js("document.getElementById('plus').click();true");
  await waitFor(()=>js("document.getElementById('zoom').textContent==='130%'"),'non-default zoom');
  await js("window.testMarker="+overlay+".children.at(-1);true");
  await tapText(/^電梯$/);
  await waitFor(()=>js(overlay+".children.at(-1)?.name==='A125' && "+overlay+".children.at(-1)!==window.testMarker"),'travel-mode update');
  await tapText(/^1F\s+A125\b/);
  await tapText(/^1F\s+A118\b/,'down');
  await waitFor(()=>destination('A118'),'A118 destination');
  assert.equal(await js("document.getElementById('zoom').textContent"),'130%');
  assert.equal(await js(overlay+".children.some(n=>n.name==='A125')"),false);
  assert.equal(await js(overlay+".children.some(n=>n.name==='ENTRANCE-A-W')"),true);
  await js("document.getElementById('minus').click();true");
  await delay(700);
  await writeFile(new URL('./acceptance/main-route-1f.png',import.meta.url),await run('exec-out','screencap','-p'));
  await tapText(/^1F\s+A118\b/);
  await tapText(/清除路線/,'up');
  await waitFor(()=>js(overlay+'.children.length===0'),'cleared overlay');
  assert.equal(await js("window.testScene===window.floorScene && window.testCanvas===document.querySelector('canvas') && !!window.floorScene.getObjectByName('wall-A-001')"),true);
  assert.equal(await js("window.renderRoute(null,null,{}).error.code"),'INVALID_SCENE');
  console.log('Main app passed: A125 → elevator mode → A118 → clear; west entrance, same zoom/model/canvas, stale scene rejected.');

  async function currentFloor(floor) {
    await waitFor(async () => {
      try {
        await connect();
        return await js("!!window.floorScene?.getObjectByName('floor-"+floor+"')");
      } catch { return false; }
    }, 'native map '+floor);
  }
  for (const [floor, goal] of [[2,'A211'],[3,'A309'],[4,'A417'],[5,'F5-RF-A-WEST-ROOM']]) {
    const label = floor === 5 ? 'RF（5F）' : floor+'F';
    await tapText(new RegExp('^'+label+'$'));
    await currentFloor(floor);
    assert.equal(await js(overlay+'.children.length'),0);
    // The previous destination stays selected when the visible floor changes.
    const previousButton = {2:/選擇目的地/,3:/^2F\s+A211\b/,4:/^3F\s+A309\b/,5:/^4F\s+A417\b/};
    await tapText(previousButton[floor]);
    const menuEntry = floor === 5 ? /RF 西側未命名房間/ : new RegExp('^'+label+'\\s+'+goal);
    await tapText(menuEntry);
    await waitFor(()=>destination(goal),'route to '+goal);
    const error = await js(`(async()=>{
      const svg = new DOMParser().parseFromString(await (await fetch(document.querySelector('#source-image').src)).text(),'image/svg+xml');
      const anchor=svg.querySelector('circle[data-node-id="${goal}"]');
      const marker=${overlay}.children.at(-1);
      const v=marker.getWorldPosition(marker.position.clone());
      return Math.hypot(v.x-Number(anchor.getAttribute('cx')),v.z-Number(anchor.getAttribute('cy')));
    })()`);
    assert.ok(error < 0.001, 'destination offset '+error);
    console.log(floor+'F '+goal+' endpoint offset '+error+' SVG units');
    if (floor === 4 || floor === 5) {
      await writeFile(new URL('./acceptance/main-route-'+floor+'f.png', import.meta.url),await run('exec-out','screencap','-p'));
    }
  }
  await tapText(/RF 西側未命名房間/);
  await tapText(/RF 電梯機房/);
  await waitFor(()=>js(overlay+'.children.length===0'),'unreachable roof component');
  await tapText(/^RF 西側起點到此目的地無可達路線/,null,false);
  await writeFile(new URL('./acceptance/main-rf-unreachable.png', import.meta.url),await run('exec-out','screencap','-p'));
  // Use an actual failed asset request to exercise the native error bridge and Retry.
  assert.equal(await js(`(async()=>{
    const r=await window.renderMap('missing-floor.svg');
    mapBridge.postMessage(JSON.stringify({status:r.status,code:r.error.code}));
    return r.error.code;
  })()`),'SVG_LOAD_FAILED');
  await tapText(/重試 Retry/);
  await currentFloor(5);
  await tapText(/^1F$/);
  await currentFloor(1);
  assert.equal(await js(overlay+'.children.length'),0);
  console.log('Five-floor UI passed, including RF no-route, missing map and native retry.');
} finally {
  socket?.close();
  await run('forward','--remove','tcp:'+port);
}
