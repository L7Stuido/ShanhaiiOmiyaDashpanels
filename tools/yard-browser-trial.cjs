const fs=require('node:fs'), os=require('node:os'), path=require('node:path'), {spawn}=require('node:child_process'), assert=require('node:assert/strict');
const basedir=path.resolve(process.argv[2]||'build/yard131/web');
const {port,accessToken}=JSON.parse(fs.readFileSync(path.join(basedir,'config/omiyasignals.json'),'utf8'));
const profile=fs.mkdtempSync(path.join(basedir,'browser-profile-'));
const proc=spawn('C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    ['--headless','--disable-gpu','--no-first-run','--remote-debugging-port=0','--user-data-dir='+profile,'--window-size=1440,920','about:blank'],{stdio:'ignore',windowsHide:true});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
async function until(f,label) {for(let i=0;i<140;i++){const value=await f();if(value)return value;await sleep(200);}throw Error('Timeout: '+label);}
(async()=>{
  const portFile=path.join(profile,'DevToolsActivePort');
  await until(()=>fs.existsSync(portFile),'debug port');const devport=fs.readFileSync(portFile,'utf8').split(/\s+/)[0];
  const target=await until(async()=>(await(await fetch('http://127.0.0.1:'+devport+'/json/list')).json()).find(x=>x.type==='page'),'page');
  const ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
  let seq=0; const pending=new Map();ws.onmessage=({data})=>{const m=JSON.parse(data);if(m.id && pending.has(m.id)){const f=pending.get(m.id);pending.delete(m.id);m.error?f.j(Error(m.error.message)):f.r(m.result);}};
  const call=(method,params={})=>new Promise((r,j)=>{const id=++seq;pending.set(id,{r,j});ws.send(JSON.stringify({id,method,params}));});
  const evaluate=async(expression)=>{const m=await call('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(m.exceptionDetails)throw Error(m.exceptionDetails.exception?.description||m.exceptionDetails.text);return m.result.value;};
  const ready=()=>until(()=>evaluate("typeof state!=='undefined' && state.session.admin && state.topology?.segments?.length>=3"),'dispatch console');
  const click=async(x,y)=>{await call('Input.dispatchMouseEvent',{type:'mousePressed',x,y,button:'left',clickCount:1});await call('Input.dispatchMouseEvent',{type:'mouseReleased',x,y,button:'left',clickCount:1});};
  const elem=async(sel)=>{const p=await evaluate('(()=>{const e=document.querySelector('+JSON.stringify(sel)+');e.scrollIntoView({block:"nearest"});const r=e.getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})()');await click(...p);};
  try {
    await call('Page.enable');
    await call('Page.navigate',{url:'http://127.0.0.1:'+port+'/#token='+accessToken});
    await ready();
    await until(()=>evaluate('state.live.stations?.some(s=>s.name==="browser-yard")'),'fixture station');
    await until(()=>evaluate('state.topology.junctions.some(j=>j.routes.length===2) && state.live.signalSections?.length>=2'),'turnout with signal intervals');
    if (process.argv.includes("--line-routing")) {
      await require("./line-routing-trial.cjs")({evaluate,until});
      await call("Page.reload",{ignoreCache:true});
      await ready();
    }
    if (process.argv.includes("--station-signs")) {
      await require("./station-signs-trial.cjs")({evaluate,until});
      await call("Page.reload",{ignoreCache:true});
      await ready();
    }
    if (process.argv.includes("--line-overview")) {
      await require("./line-overview-trial.cjs")({evaluate,until,call,basedir});
      await call("Page.reload",{ignoreCache:true});
      await ready();
    }
    await evaluate('setMode("operations")');
    await until(()=>evaluate('!!document.querySelector("#opSteps") && !!RailwayTimetable.overview().snapshot'),'timetable editor with published routes loaded');
    await evaluate('document.querySelector("#opNew").click()');
    const buttons=()=>evaluate('document.querySelectorAll("#opSteps [data-step]").length');
    const pickAt=async(x,expected)=>{
      const coords=await evaluate(`(()=>{centerOn(${x},100,4);const p=worldToScreen(${x},100),r=canvas.getBoundingClientRect();return [r.x+p.x,r.y+p.y]})()`);
      await click(...coords);
      await until(async()=>await buttons()===expected,"click on track at "+x);
    };
    // Capture just the route-number pass on the real canvas, including off-screen pins.
    const pins=()=>evaluate(`(()=>{const numbers=[],write=ctx.fillText;
      ctx.fillText=function(label,...args){if(/^\\d+$/.test(label))numbers.push(Number(label));return write.call(this,label,...args)};
      try{RailwayTimetable.draw();return numbers}finally{ctx.fillText=write}
    })()`);
    await pickAt(85,1);await pickAt(490,2);await pickAt(1055,3);
    assert.deepEqual(await pins(),[1,2,3],"three clicks draw three numbered pins");
    await evaluate('document.querySelector("#opGeometry").click()');
    assert.ok(await buttons()>=78,"long shortest path still has its intermediate track geometry");
    assert.deepEqual(await pins(),[1,2,3],"opening geometry preserves map numbering");
    await evaluate('document.querySelector("#opGeometry").click()');
    await evaluate('document.querySelector("#opSteps [data-step]").click();const s=document.querySelector("#opStation");s.selectedIndex=1;s.dispatchEvent(new Event("change"));document.querySelector("#opPointForm").requestSubmit()');
    const routeName="三点路径"+Date.now();
    await evaluate(`(()=>{const name=document.getElementById("opName");name.value=${JSON.stringify(routeName)};name.dispatchEvent(new Event("input"));document.getElementById("opSave").click()})()`);
    const saved=await until(()=>evaluate(`api("/api/v1/operations").then(v=>v.routes.find(r=>r.name===${JSON.stringify(routeName)} && r.id===document.getElementById("opRoute").value))`),'saved compact itinerary');
    const routeId=saved.id;
    assert.deepEqual(saved.steps.filter(s=>!s.transit).map(s=>s.action),["ORIGIN","PASS","TERMINATE"]);
    assert.ok(saved.steps.length>=78);
    const applySpeed=value=>evaluate(`(()=>{const input=document.querySelector("#opBatchSpeed");input.value=${value};document.querySelector("#opApplyLimit").click()})()`);
    const speedLabels=()=>evaluate('Array.from(document.querySelectorAll("[data-step-speed]"),s=>s.textContent)');
    assert.ok(await evaluate('document.querySelector("#opApplyLimit").disabled'));
    await elem('#opBatchAll');
    assert.equal(await evaluate('document.querySelectorAll("[data-limit-step]:checked").length'),3);
    await applySpeed(401);
    assert.equal(await evaluate('document.querySelector("#opBatchSpeed").validity.rangeOverflow'),true);
    await applySpeed(60);
    assert.deepEqual(await speedLabels(),Array(3).fill("60 km/h"));
    await elem('[aria-label="选择路径点 2"]');
    assert.ok(await evaluate('document.querySelector("#opBatchAll").indeterminate'));
    await applySpeed(42.5);
    assert.deepEqual(await speedLabels(),["42.5 km/h","60 km/h","42.5 km/h"]);
    await elem('#opSave');
    const edited=await until(async()=>{
      const r=await evaluate('api("/api/v1/operations").then(v=>v.routes.find(r=>r.id==='+JSON.stringify(routeId)+'))');
      return r.revision>saved.revision && r;
    },"saved batch speed revision");
    const middle=edited.steps.findIndex(s=>s.action==="PASS" && !s.transit);
    assert.ok(middle>1 && middle<edited.steps.length-2);
    assert.deepEqual(edited.steps.map(s=>s.speedLimit),edited.steps.map((_,i)=>i===0 || i>middle?42.5:60));
    assert.deepEqual(edited.steps.map(({speedLimit,...s})=>s),saved.steps.map(({speedLimit,...s})=>s));
    await call('Page.reload',{ignoreCache:true});await ready();
    await evaluate('setMode("operations")');
    await until(()=>evaluate('Array.from(document.querySelector("#opRoute")?.options||[]).some(o=>o.value==='+JSON.stringify(routeId)+')'),'saved route is loaded from server');
    await evaluate('(()=>{const sel=document.querySelector("#opRoute");sel.value='+JSON.stringify(routeId)+';sel.dispatchEvent(new Event("change"))})()');
    assert.equal(await buttons(),3);assert.deepEqual(await pins(),[1,2,3]);
    assert.deepEqual(await speedLabels(),["42.5 km/h","60 km/h","42.5 km/h"]);
    assert.ok(await evaluate('document.querySelector("#opApplyLimit").disabled'));
    console.log("TIMETABLE_BATCH_SPEED_ALL_PARTIAL_REOPEN_OK railSteps="+edited.steps.length);
    await evaluate('document.querySelector("#opSteps [data-step]").click();document.querySelector("#opInsert").click()');
    await pickAt(190,4);
    await evaluate('document.querySelectorAll("#opSteps [data-step]")[1].click();document.querySelector("#opRemove").click()');
    await until(async()=>await buttons()===3,'reconnect endpoints after removing via');
    assert.deepEqual(await pins(),[1,2,3]);
    console.log("TIMETABLE_THREE_CLICKS_SAVE_REOPEN_INSERT_REMOVE_OK railSteps="+saved.steps.length);
    await evaluate('document.querySelectorAll("#opSteps [data-step]")[1].click();document.querySelector("#opInsertBefore").click()');
    await pickAt(195,4);
    await evaluate('document.querySelectorAll("#opSteps [data-step]")[1].click();document.querySelector("#opRemove").click()');
    await until(async()=>await buttons()===3,'remove inserted previous point');
    await evaluate('document.querySelector("#opSteps [data-step]").click();document.querySelector("#opInsertBefore").click()');
    await pickAt(70,4);
    const prepended=await evaluate('RailwayTimetable.overview().draft.steps.filter(s=>!s.transit)');
    assert.deepEqual(prepended.map(s=>s.action),["ORIGIN","STOP","PASS","TERMINATE"]);
    assert.equal(prepended[0].offsetSeconds,0);
    assert.ok(prepended[1].offsetSeconds>0);
    assert.equal(prepended[1].stationId,saved.steps[0].stationId);
    await evaluate('document.querySelector("#opSteps [data-step]").click();document.querySelector("#opRemove").click()');
    await until(async()=>await buttons()===3,'restore original origin');
    await evaluate(`(()=>{
      document.querySelectorAll("#opSteps [data-step]")[1].click();
      const action=document.querySelector("#opAction");
      action.value="REVERSE";action.dispatchEvent(new Event("change"));
      const door=document.querySelector("#opDoorSide");
      if(door.closest(".field").hidden)throw Error("turnback door side is hidden");
      door.value="RIGHT";document.querySelector("#opPointForm").requestSubmit();
    })()`);
    await until(()=>evaluate('RailwayTimetable.overview().draft.steps.some(s=>s.action==="REVERSE"&&s.doorSide==="RIGHT")'),'turnback door choice');
    await call('Page.reload',{ignoreCache:true});await ready();
    await evaluate('setMode("operations")');
    await until(()=>evaluate('Array.from(document.querySelector("#opRoute")?.options||[]).some(o=>o.value==='+JSON.stringify(routeId)+')'),'reload original route');
    await evaluate('(()=>{const sel=document.querySelector("#opRoute");sel.value='+JSON.stringify(routeId)+';sel.dispatchEvent(new Event("change"))})()');
    console.log("TIMETABLE_INSERT_BEFORE_ORIGIN_VIA_AND_REVERSAL_DOORS_OK");
    await evaluate('(()=>{const mode=document.querySelector("#opTiming");mode.value="untimed";mode.dispatchEvent(new Event("change"))})()');
    for(const [at,side] of [[0,"LEFT"],[2,"RIGHT"]]){
      await evaluate(`(()=>{document.querySelectorAll("#opSteps [data-step]")[${at}].click();
        const q=s=>document.querySelector(s);q("#opStation").selectedIndex=1;q("#opStation").dispatchEvent(new Event("change"));
        if(q("#opDoorSide").closest(".field").hidden || !q("#opArrival").closest(".field").hidden)throw Error("incorrect untimed fields");
        q("#opDoorSide").value="${side}";
        const real=q("#opRealDwell"),operating=q("#opDwell"),day=Number(real.dataset.day);
        operating.value="25";operating.dispatchEvent(new Event("input"));
        if(Math.abs(Number(real.value)-25*day/86400)>1e-8)throw Error("operating to real dwell");
        real.value="10";real.dispatchEvent(new Event("input"));
        if(Number(operating.value)!==Math.ceil(10*86400/day))throw Error("real to operating dwell");
        q("#opPointForm").requestSubmit()})()`);
    }
    await elem('#opPublish');
    await until(()=>evaluate('api("/api/v1/operations").then(s=>s.routes.some(r=>r.id==='+JSON.stringify(routeId)+' && r.untimed && r.published))'),"published untimed route");
    await call('Page.reload',{ignoreCache:true});await ready();await evaluate('setMode("operations")');
    await until(()=>evaluate('Array.from(document.querySelector("#opRoute")?.options||[]).some(o=>o.value==='+JSON.stringify(routeId)+')'),'reopen untimed route');
    await evaluate('(()=>{const r=document.querySelector("#opRoute");r.value='+JSON.stringify(routeId)+';r.dispatchEvent(new Event("change"))})()');
    for(const [at,side] of [[0,"LEFT"],[2,"RIGHT"]]){
      assert.deepEqual(await evaluate(`(()=>{document.querySelectorAll("#opSteps [data-step]")[${at}].click();return ["#opTiming","#opDoorSide","#opDwell"].map(s=>document.querySelector(s).value)})()`),["untimed",side,String(await evaluate('Math.ceil(10*86400/Number(document.querySelector("#opRealDwell").dataset.day))'))]);
    }
    console.log("TIMETABLE_UNTIMED_ORIGIN_TERMINAL_PUBLISH_REOPEN_OK");
    await evaluate('setMode("inspect")');
    await evaluate('(()=>{const j=state.topology.junctions.filter(j=>j.routes.length===2).sort((a,b)=>b.x-a.x)[0];select("junction",j);centerOn(j.x+10,j.z+5,6.8);})()');
    // Sample the signal centre, the route rim and its outer glow away from the midpoint arrows.
    const pixels=()=>evaluate(`(() => {
      const dpr=ctx.getTransform().a;
      return state.selected.item.routes.map(route=>{
        const edge=[route.firstEdgeId,route.secondEdgeId].find(id=>state.live.signalSections.some(s=>s.name.startsWith("branch-") && s.edgeIds.includes(id)));
        const seg=state.segmentsByEdge.get(edge)[0],a=seg.points[0],b=seg.points.at(-1);
        const p=worldToScreen(.25*a.x+.75*b.x,.25*a.z+.75*b.z);
        const dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
        return [0,5,9].map(offset=>Array.from(ctx.getImageData(Math.floor((p.x-offset*dz/len)*dpr),
                Math.floor((p.y+offset*dx/len)*dpr),1,1).data).slice(0,3));
      });
    })()`);
    await elem('#switchAuto');
    await until(()=>evaluate('document.getElementById("toast").textContent.includes("道岔已恢复自动") && !state.live.switches[state.selected.item.id]'),'initial automatic state');
    const automatic=await pixels();
    for(let i=0;i<2;i++){
      await elem('#routeList .route-button:nth-child('+(i+1)+')');
      await until(()=>evaluate('state.live.switches[state.selected.item.id]===state.selected.item.routes['+i+'].id'),'turnout route '+i);
      const active=await pixels();
      assert.deepEqual(active[i][0],automatic[i][0],'signal aspect remains visible');
      assert.deepEqual(active[i][1],[118,231,161],'green rim visible outside interval');
      assert.ok(active[i][2][1]>automatic[i][2][1]+8,'glow visible outside rim');
      assert.deepEqual(active[1-i],automatic[1-i],'other branch at baseline');
      if(i===1){
        const shot=await call('Page.captureScreenshot',{format:'png'});
        fs.writeFileSync(path.join(basedir,'turnout-route.png'),Buffer.from(shot.data,'base64'));
      }
    }
    await elem('#switchAuto');
    await until(()=>evaluate('!state.live.switches[state.selected.item.id]'),'turnout returned to automatic');
    assert.deepEqual(await pixels(),automatic);
    console.log('TURNOUT_SIGNAL_OVERLAP_BOTH_ROUTES_AND_AUTO_OK');
    await evaluate('select("station",state.live.stations.find(s=>s.name==="browser-yard"))');
    const station=()=>evaluate('state.live.stations.find(s=>s.name==="browser-yard")');
    const mode=async value=>evaluate(`(()=>{const m=document.querySelector("#trackMode");m.value="${value}";m.dispatchEvent(new Event("change"));})()`);
    await mode("points");
    await elem("#trackEdgePicker");
    const points=await evaluate(`(()=>{const station=state.selected.item, edge=station.tracks[0].edgeIds[0];
      focusEdges([edge]);draw();
      const segment=state.segmentsByEdge.get(edge)[0], rect=canvas.getBoundingClientRect();
      return [.25,.75].map(t=>{const w=signalSegmentPoint(segment,segment.startFraction+t*(segment.endFraction-segment.startFraction)),p=worldToScreen(w.x,w.z);return [rect.x+p.x,rect.y+p.y]});})()`);
    for (const point of points) await click(...point);
    await until(()=>evaluate('state.stationEdgeAssignment?.spans?.length===1'),'two interior endpoints previewed');
    await evaluate('document.querySelector("#trackName").value="点选试验道";document.querySelector("#trackForm").requestSubmit()');
    await until(async()=>(await station()).tracks.some(t=>t.name==="点选试验道" && t.endpointIds.length===2 && Math.abs(t.spans[0].end-t.spans[0].start)<1),'partial berth saved');
    await mode("signal");
    await evaluate('(()=>{const s=document.querySelector("#trackSignal");s.selectedIndex=1;s.dispatchEvent(new Event("change"));document.querySelector("#trackName").value="跟随试验道";document.querySelector("#trackForm").requestSubmit()})()');
    await until(async()=>(await station()).tracks.some(t=>t.name==="跟随试验道" && t.sectionId && t.spans.length),'linked berth saved');
    await evaluate('select("station",state.live.stations.find(s=>s.name==="browser-yard"))');
    console.log('BERTH_FREE_ENDPOINTS_AND_STATION_SIGNAL_OK');
    await until(()=>evaluate('!!cachedStationLayout?.layout.handles.size'),'station diagram');
    await elem('#yardEdit');
    const move=async(x,y)=>call('Input.dispatchMouseEvent',{type:'mouseMoved',x,y,buttons:1});
    const at=await evaluate('(()=>{const n=[...cachedStationLayout.layout.handles.values()][0],r=schematicCanvas.getBoundingClientRect();return [r.x+n.x,r.y+n.y,cachedStationLayout.layout.unit]})()');
    await call('Input.dispatchMouseEvent',{type:'mousePressed',x:at[0],y:at[1],button:'left',clickCount:1});
    await move(at[0]+2*at[2],at[1]);
    await call('Input.dispatchMouseEvent',{type:'mouseReleased',x:at[0]+2*at[2],y:at[1],button:'left',clickCount:1});
    assert.ok(await evaluate('Object.values(yardDraft.nodes).some(v=>v!==0)'),'turnout dragged');
    await elem('#yardSave');await until(()=>evaluate('yardDraft===null && Object.values(state.live.layouts||{}).some(l=>l.revision===1)'),'persist diagram');
    assert.equal(await evaluate('api("/api/v1/station-layout",{method:"POST",body:JSON.stringify({...emptyYard(),stationId:yardStation})}).then(()=>200,e=>e.status)'),409);
    await until(()=>evaluate('yardHeads.length===5'),'five visible real masts');
    const exits=await evaluate('currentSelectedStation().approaches');
    const firstTrack='[data-track-route]', firstExit='[data-approach-route="'+exits[0].id+'"]';
    for(const chip of [firstTrack,firstExit]){
      await elem(chip);await elem(chip);
      assert.ok(await evaluate('!yardTrack && !state.stationRouteApproach && !yardPreview && document.querySelector("#yardOpen").hidden'));
    }
    // Hold a successful preview response until after its target has been deselected.
    await evaluate('window.originalApi=api;api=async(...args)=>{const reply=await originalApi(...args);if(args[0].endsWith("/preview"))await new Promise(r=>window.finishPreview=r);return reply;}');
    await elem(firstTrack);await elem(firstExit);
    await until(()=>evaluate('typeof window.finishPreview==="function"'),'pending response');
    await elem(firstExit);
    await evaluate('api=originalApi;window.finishPreview()');
    assert.ok(await evaluate('!!yardTrack && !yardEnd && !yardPreview && document.querySelector("#yardOpen").hidden'));
    await elem(firstTrack);
    for(const [index,exit] of exits.entries()){
      const west=index<2;
      const openHead=west?'X1':'X2', otherHead=west?'X2':'X1';
      await elem('[data-track-route]');
      await elem('[data-approach-route="'+exit.id+'"]');
      await until(()=>evaluate('yardPreview?.departure && yardPreview.approachId==='+JSON.stringify(exit.id)),'departure preview');
      assert.ok(await evaluate('yardPreview.headings.length===yardPreview.path.length && stationRoutes(yardStation).length===0'));
      assert.equal(await evaluate('yardPreview.path.length'),west?3:2);
      assert.equal(await evaluate('yardPreview.path.at(-1)'),exit.edgeId);
      assert.ok(await evaluate('!!document.querySelector("[data-track-route].selected") && !!document.querySelector("[data-approach-route].selected")'));
      await elem('[data-approach-route="'+exit.id+'"]');
      assert.ok(await evaluate('!!yardTrack && !yardEnd && !yardPreview'));
      await elem('[data-approach-route="'+exit.id+'"]');
      await until(()=>evaluate('!!yardPreview'),'reselected terminal');
      assert.ok(await evaluate(`(()=>{
        const panel=stationSchematic,button=document.querySelector("#yardOpen"),range=document.createRange();
        range.selectNodeContents(button);
        const widths=[panel.style.width,"240px"];
        const valid=widths.every(w=>{
          panel.style.width=w;
          const r=range.getBoundingClientRect(),b=button.getBoundingClientRect(),p=panel.getBoundingClientRect();
          return r.left>=b.left && r.right<=b.right && b.left>=p.left && b.right<=p.right && getComputedStyle(button).backgroundColor==="rgb(32, 117, 68)";
        });panel.style.width=widths[0];return valid;})()`));
      await elem('#yardOpen');
      await until(()=>evaluate('stationRoutes(yardStation).some(r=>r.source==="departure")'),'departure reserved');
      await until(()=>evaluate('state.live.waysideHeads.find(h=>h.number==='+JSON.stringify(openHead)+')?.power<9'),'selected exit mast clears');
      const powers=await evaluate('Object.fromEntries(state.live.waysideHeads.map(h=>[h.number,h.power]))');
      assert.ok(await evaluate(`(()=>{
        const original=drawDirectionArrow, drawn=[];
        try{drawDirectionArrow=(pts)=>{if(pts.length>=2)drawn.push(pts)};drawSignalIntervals();}
        finally{drawDirectionArrow=original;}
        const route=stationRoutes(yardStation)[0], sections=state.live.signalSections;
        let checked=0;
        for(const s of sections)for(const span of s.spans){
          if(s.direction!=="both")continue;
          for(const seg of state.segmentsByEdge.get(span.edgeId)||[]){
            const p=seg.points[0],q=seg.points.at(-1),dx=q.x-p.x,dz=q.z-p.z,len=Math.hypot(dx,dz);
            const on=drawn.filter(line=>line.every(v=>Math.abs((v.x-p.x)*dz-(v.z-p.z)*dx)<1e-6 && (v.x-p.x)*dx+(v.z-p.z)*dz>=-1e-6 && (v.x-q.x)*dx+(v.z-q.z)*dz<=1e-6));
            const i=route.pathEdgeIds.indexOf(seg.edgeId);
            if(i<0){if(on.length)return false;continue;}
            if(!on.length)return false;
            const from=on[0][0],to=on[0].at(-1);
            if(((to.x-from.x)*dx+(to.z-from.z)*dz)*(route.headings[i]===seg.toNodeId?1:-1)<=0)return false;
            checked++;
          }
        }
        return checked>0;
      })()`),'rendered interval arrows follow this route only');
      await elem(firstTrack);await elem(firstTrack);
      assert.ok(await evaluate('stationRoutes(yardStation).length===1 && !yardTrack'),'cancel selection preserves the active route');
      assert.equal(powers[otherHead],9);
      assert.equal(powers.X4,9);
      if(west)assert.ok(powers.X3<9,'along-route interval clears toward west');
      else assert.equal(powers.X3,9);
      assert.ok(await evaluate('document.querySelector("[data-release-route]").parentElement.textContent.includes('+JSON.stringify('1道 → '+exit.name)+')'));
      await elem('[data-release-route]');
      await until(()=>evaluate('!stationRoutes(yardStation).length && state.live.waysideHeads.every(h=>h.power===9)'),'released to stop');
    }
    console.log('YARD_BERTH_TWO_ENDS_THREE_EXITS_DIRECTIONAL_LIGHTS_OK');
    const mast=async num=>{
      const p=await evaluate('(()=>{schematicCanvas.scrollIntoView({block:"center"});const h=yardHeads.find(x=>x.head.number==='+JSON.stringify(num)+'),r=schematicCanvas.getBoundingClientRect();return [r.x+yardPan.x+h.x*yardZoom,r.y+yardPan.y+h.y*yardZoom]})()');
      await click(...p);
    };
    await mast('X0');assert.equal(await evaluate('yardOrigin?.number'),'X0');
    await mast('X0');assert.ok(await evaluate('!yardOrigin && !yardPreview'));
    await mast('X0');await mast('X2');await until(()=>evaluate('!!yardPreview'),'mast to mast selection');
    await mast('X2');assert.ok(await evaluate('yardOrigin?.number==="X0" && !yardPreview && !yardEnd'));
    await mast('X2');
    await until(()=>evaluate('!!yardPreview?.path?.length'),'preview route');
    assert.ok(await evaluate('yardPreview.originHead===yardHeads.find(x=>x.head.number==="X0").head.point.block && yardPreview.terminalHead===yardHeads.find(x=>x.head.number==="X2").head.point.block'));
    await elem('#yardOpen');
    console.log('YARD_BROWSER_DRAG_SAVE_REVISION_PREVIEW_OPEN_OK');
  } catch(error){
    console.error(await evaluate('({toast:document.querySelector("#toast")?.textContent,selection:state.selected?.kind,route:yardPreview?.path?.length,pending:yardEnd!=null})').catch(()=>({})));
    throw error;
  } finally {ws.close();proc.kill();}
})().catch(e=>{console.error(e);proc.kill();process.exitCode=1;});
