"use strict";

// Uses the existing map, inspector, authentication and component styles.
window.RailwayTimetable = (() => {
  const labels = {ORIGIN:"始发",STOP:"经停",PASS:"通过",REVERSE:"换向",DETACH:"本务解挂",ATTACH:"本务连挂",TERMINATE:"终到",LOOP:"循环"};
  const model = {snapshot:null, draft:null, index:-1, busy:false, dirty:false, recording:null, recordingRequest:0, tab:"route", focusRun:null, validationEdge:null, historyOpen:false};
  const performanceProfile = {acceleration:.5,deceleration:.5,maxKmh:120};
  const el = id => document.getElementById(id);
  const esc = escapeHtml, attr = escapeAttr;
  const writable = () => !state.session.readOnly;
  const field = (id,label,value,type="text") => `<div class="field"><label for="${id}">${label}</label><input id="${id}" type="${type}" value="${attr(String(value ?? ""))}"></div>`;
  const options = (items,value) => items.map(([id,name]) => `<option value="${attr(id)}" ${id===value?"selected":""}>${esc(name)}</option>`).join("");
  const select = (id,label,items,value) => `<div class="field"><label for="${id}">${label}</label><select id="${id}">${options(items,value)}</select></div>`;
  const clock = seconds => { const s=((Math.floor(seconds)%86400)+86400)%86400;return [Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(n=>String(n).padStart(2,"0")).join(":"); };
  const empty = () => ({id:"",revision:0,name:"新运行路径",steps:[],published:false});
  // A route keeps its directed track geometry for driving. Only chosen points are numbered.
  function controlPoints(steps){
    const targeted=new Set(steps.filter(s=>s.action==="LOOP").map(s=>s.loopTo));
    return steps.flatMap((s,i)=>{
      const oldMidpoint=s.transit==null && s.action==="PASS" && s.position===.5 && s.speedLimit===80
        && !s.minimumDwell && s.offsetSeconds===s.departureOffsetSeconds && !s.station && !s.stationId && !s.trackId && !s.approachId && !s.vehicleEndId && !s.targetEndId;
      return i===0 || i===steps.length-1 || targeted.has(i) || !(s.transit===true || oldMidpoint)?[i]:[];
    });
  }
  const selectedForSpeed=new WeakSet();
  let insertion=null,showGeometry=false;
  const preview = {catalog:null, stock:null, id:"", request:0, result:null, error:""};
  let servicePreview=null;
  const serviceRoute=()=>publications(model.snapshot).find(r=>r.id===el("opServiceRoute")?.value);
  const doorActions=new Set(["ORIGIN","STOP","REVERSE","TERMINATE"]);
  const couplingActions=new Set(["ATTACH","DETACH"]);
  const operationStages={
    APPROACH:"低速接近",SECURE:"确认停稳与防溜",MU_CONNECT:"连接重联网络",COCKS_CLOSE:"关闭折角塞门",
    HOSE_CONNECT:"连接制动风管",COCKS_OPEN:"开启折角塞门",CHARGE:"列车管充风与保压",
    HOSE_DISCONNECT:"断开制动风管",MU_DISCONNECT:"断开重联网络",MECHANICAL_DISCONNECT:"摘开车钩",DONE:"作业完成"
  };
  function visiblePoints(steps){return showGeometry?steps.map((_,i)=>i):controlPoints(steps);}
  // A waypoint limit applies from the previous waypoint (exclusive) through this one.
  function setApproachLimit(steps,start,end,limit){
    for(let i=start;i<=end;i++){
      steps[i].speedLimit=limit;
      steps[i].transit=i!==end;
    }
  }
  function bindBatchLimit(draft,indices){
    const form=el("opBatchLimit");
    if(!form)return;
    const all=el("opBatchAll"), count=el("opBatchCount"), boxes=el("opSteps").querySelectorAll("[data-limit-step]");
    function update(){
      const selected=indices.filter(i=>selectedForSpeed.has(draft.steps[i])).length;
      all.checked=selected===indices.length;
      all.indeterminate=selected>0 && !all.checked;
      count.textContent=`已选 ${selected} 点`;
      el("opApplyLimit").disabled=!writable() || !selected;
    }
    el("opSteps").onchange=e=>{
      if(!e.target.hasAttribute("data-limit-step"))return;
      const step=draft.steps[Number(e.target.dataset.limitStep)];
      if(e.target.checked)selectedForSpeed.add(step);else selectedForSpeed.delete(step);
      update();
    };
    all.onchange=()=>{
      for(const box of boxes){
        const step=draft.steps[Number(box.dataset.limitStep)];
        box.checked=all.checked;
        if(all.checked)selectedForSpeed.add(step);else selectedForSpeed.delete(step);
      }
      update();
    };
    form.onsubmit=e=>{
      e.preventDefault();
      if(!writable() || model.busy || model.draft!==draft || !form.reportValidity())return;
      const limit=el("opBatchSpeed").valueAsNumber;
      let changed=0;
      for(const [n,i] of indices.entries()){
        if(!selectedForSpeed.has(draft.steps[i]))continue;
        const start=n===0?0:indices[n-1]+1;
        setApproachLimit(draft.steps,start,i,limit);
        if(model.index>=start && model.index<=i && el("opLimit"))el("opLimit").value=limit;
        changed++;
      }
      if(!changed)return;
      for(const cell of el("opSteps").querySelectorAll("[data-step-speed]")){
        const speed=draft.steps[Number(cell.dataset.stepSpeed)].speedLimit;
        cell.textContent=`${speed} km/h`;
      }
      model.dirty=true;
      notify(`已将 ${changed} 个路径点及其来向自动轨段的限速设为 ${limit} km/h，请保存草稿`);
    };
    update();
  }
  let refreshPending=false, generation=0;
  async function refresh() {
    if (model.busy || refreshPending || state.mode!=="operations" && !window.LineOverview?.active()) return;
    refreshPending=true;const request=generation;
    try {
      const first=!model.snapshot;
      const result=await api("/api/v1/operations");
      if(request!==generation)return;
      model.snapshot=result;
      if (!model.draft) model.draft=empty();
      if(first && state.mode==="operations")render();
      window.LineOverview?.update();
      live();
    } catch(error) {notify(error.message,true);} finally {refreshPending=false;}
  }
  async function post(endpoint,body,silentFailure=false) {
    if (!writable() || model.busy) return null;
    generation++;model.busy=true;
    try {return await api("/api/v1/operations/"+endpoint,{method:"POST",body:JSON.stringify(body)});}
    catch(error){if(silentFailure)return {_requestError:error.message};notify(error.message,true);return null;}
    finally{model.busy=false;}
  }
  async function plannedPath(request,allowTurnback){
    const direct=await post("pathfind",request,true);
    if(!direct)return null;
    if(!direct._requestError)return {result:direct,reverseAtStart:false};
    const reason=direct._requestError;
    const canRetry=allowTurnback && !request.reverse && !request.allowStartReverse
      && reason.includes("按当前行驶方向无法到达所选点");
    if(!canRetry){notify(reason,true);return null;}
    const turned=await post("pathfind",{...request,reverse:true},true);
    if(!turned)return null;
    if(!turned._requestError)return {result:turned,reverseAtStart:true};
    notify(turned._requestError,true);
    return null;
  }
  const elapsed = value => {
    const s=Math.max(0,Math.floor(Number(value)||0));
    return [Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(v=>String(v).padStart(2,"0")).join(":");
  };
  function readElapsed(id) {
    const parts=el(id).value.trim().split(":").map(Number);
    return parts.reduce((seconds,part)=>seconds*60+part,0);
  }
  function showTab(id) {
    model.tab=id;if(model.draft)draw();
    inspector.querySelectorAll("[data-op-pane]").forEach(p=>p.hidden=p.dataset.opPane!==id);
    inspector.querySelectorAll("[data-op-tab]").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.opTab===id)));
  }
  const publications = snap => [...snap?.previousPublications||[],...snap?.routes.filter(r=>r.published)||[]];
  function open() {if(!model.draft)model.draft=empty();render();refresh();}
  function render() {
    const d=model.draft, snapshot=model.snapshot || {routes:[],services:[],runs:[]};
    if(!d)return;
    const displayed=visiblePoints(d.steps);
    const indices=controlPoints(d.steps);
    const numbers=new Map(indices.map((index,n)=>[index,n+1]));
    inspector.innerHTML=`<div class="inspector-content" id="operationEditor">
      <h2>运行时刻表</h2>
      <div class="action-row"><select aria-label="预览线路" id="opOverviewLine"></select><button class="secondary" id="opOverview">预览运行图</button></div>
      <div class="data-grid" id="operationClock"></div>
      <details><summary>主世界时钟</summary>
        <form id="opClockForm">
          <div class="field"><label for="opDayLength">游戏 24 小时对应的现实秒数</label>
            <input id="opDayLength" type="number" min="1" max="2147483647" step="1" placeholder="1200（原版 20 分钟）"></div>
          <div class="field"><label for="opAlignTime">立即对齐至（留空保持当前时刻）</label>
            <input id="opAlignTime" type="time" step="1"></div>
          <button class="action" type="submit">应用服务器时钟</button>
        </form></details>
      <nav class="op-tabs" aria-label="时刻表功能">${[["route","路径编排"],["service","班次排班"],["running","运行监视"]].map(([id,label])=>`<button type="button" data-op-tab="${id}">${label}</button>`).join("")}</nav>
      <section data-op-pane="route">
      ${select("opRoute","已保存路径",[["","新建路径"],...snapshot.routes.map(r=>[r.id,`${r.name} · v${r.revision} · ${r.published?"已发布":"草稿"}`])],d.id)}
      ${field("opName","路径名称",d.name)}
      ${select("opTiming","运行方式",[["timed","按时刻运行"],["untimed","无时刻 · 按经由与停站时长运行"]],d.untimed?"untimed":"timed")}
      <div class="action-row"><button class="secondary" id="opNew">新建</button><button class="secondary" id="opReload">重新载入</button></div>
      <details ${d.untimed?"hidden":""}><summary>车辆性能与建议时刻</summary>
        ${field("opAcceleration","平均加速度 m/s²",performanceProfile.acceleration,"number")}
        ${field("opDeceleration","常用减速度 m/s²",performanceProfile.deceleration,"number")}
        ${field("opMaxKmh","车辆最高速度 km/h",performanceProfile.maxKmh,"number")}
        <button class="secondary" id="opEstimate">按车辆性能重算到发时刻</button></details>
      <section id="opPreview">
        <label for="opPreviewStock">预览编组</label>
        <div class="action-row">
          <select id="opPreviewStock"></select>
          <button type="button" class="secondary" id="opPreviewReload">刷新车辆库</button>
        </div>
        <small role="status" id="opPreviewStatus"></small>
      </section>
      <label><input type="checkbox" id="opGeometry" ${showGeometry?"checked":""}> 显示中间轨段明细</label>
      ${indices.length && writable()?`<form id="opBatchLimit">
        <label><input id="opBatchAll" type="checkbox"> 全选路径点</label><output id="opBatchCount"></output>
        <div class="field"><label for="opBatchSpeed">批量限速（km/h）</label>
          <input id="opBatchSpeed" type="number" min="0" max="400" step="any" required placeholder="0–400"></div>
        <button id="opApplyLimit" class="secondary">应用到所选点</button>
      </form>`:""}
      <div id="opSteps" class="op-step-list">${d.steps.length ? `<div class="op-step-heading"><span>作业 / 站点</span><span>${d.untimed?"停站":"到达"}</span><span>${d.untimed?"":"出发"}</span></div>${displayed.map(i=>{
        const s=d.steps[i],ordinal=numbers.get(i);
        const checkbox=ordinal && writable()?`<input type="checkbox" data-limit-step="${i}" aria-label="选择路径点 ${ordinal}" ${selectedForSpeed.has(s)?"checked":""}>`:"";
        return `<div class="op-step-row">${checkbox}<button type="button" class="op-step" aria-pressed="${i===model.index}" data-step="${i}"><span>${ordinal?ordinal+". "+esc(labels[s.action]):"中间轨段"} · ${esc(s.station||"轨道点")} <small data-step-speed="${i}">${Number(s.speedLimit??80)} km/h</small></span><time>${d.untimed?(s.minimumDwell||0)+" 运营秒":elapsed(s.offsetSeconds)}</time><time>${d.untimed?"":elapsed(s.departureOffsetSeconds??s.offsetSeconds)}</time></button></div>`;
      }).join("")}` : '<p class="list-empty">点选地图上的第一段轨道开始编排。</p>'}</div>
      ${d.steps.length && !d.untimed?'<small>到发时间从本班始发起算（时:分:秒）</small>':''}
      <div class="action-row"><button class="action" id="opSave">保存草稿</button><button class="secondary" id="opValidate">校验</button><button class="action" id="opPublish">发布</button></div>
      <div id="opValidation" class="list-empty"></div><div id="opPoint"></div>
      <details id="opRecordingSection"><summary>行车录制 · 路径里程与操作记录</summary>
      <p class="list-empty">总控 record 输入 1–15 开始录制，回到 0 自动保存草稿。草稿可编辑发布；实录操作用于查看，不逐项重放档位。</p>
      <div id="opRecordings" class="station-config-list"></div><div id="opRecordingDetail"></div></details>
      </section><section data-op-pane="service"><div class="station-section-title"><b>时间排班</b></div>
      <form id="opServiceForm">${select("opServiceRoute","路径",publications(snapshot).map(r=>[r.id,r.name]),d.id)}
      ${field("opTrain","车次（保留前导零）","")}${field("opDeparture","发车时间","06:00","time")}
      <details><summary>运营日与循环</summary>${field("opEffectiveDay","开始运营日（从 1 起）",Math.floor((snapshot.seconds||0)/86400)+1,"number")}
      ${field("opFinalDay","结束运营日（留空不限）","")}${field("opOperatingDays","每周运行日（1–7，逗号分隔）","1,2,3,4,5,6,7")}
      ${field("opCycles","循环次数（0 为持续循环）",0,"number")}${field("opCycleInterval","循环最小周期（运营秒）",0,"number")}
      <div class="field"><label><input id="opDaily" type="checkbox" checked> 按所选运行日重复</label></div></details>
      <div id="opPlacement"></div>
      <div class="action-row"><button id="opServiceSave" class="action">添加班次</button><button type="button" id="opServiceReset" class="secondary">新建班次</button></div></form>
      <div id="opServices" class="station-config-list"></div>
      </section><section data-op-pane="running"><details><summary>停车标管理</summary><div id="opMarkers"></div><div id="opMarkerEdit"></div></details>
      <div class="station-section-title"><b>运行监视</b></div><div id="opRuns" class="station-config-list"></div>
      <details><summary>历史记录管理</summary>
      <button class="secondary wide-action" id="opPrune">清理完成记录，保留最近 256 条</button></details></section></div>`;
    inspector.querySelectorAll("[data-op-tab]").forEach(b=>b.onclick=()=>showTab(b.dataset.opTab));
    const lines=state.live.lines||[];
    el("opOverviewLine").replaceChildren(...lines.map(l=>new Option(l.name,l.id)));
    const routeEdges=new Set(d.steps.map(s=>s.edgeId));
    const match=lines.find(l=>l.edgeIds.some(id=>routeEdges.has(id)));
    if(match)el("opOverviewLine").value=match.id;
    el("opOverview").onclick=()=>{const line=lines.find(l=>l.id===el("opOverviewLine").value);if(line)LineOverview.preview(line);};
    window.LineOverview?.update();
    showTab(model.tab);
    el("opClockForm").onsubmit=async e=>{
      e.preventDefault();
      const changes={}, length=el("opDayLength"), time=el("opAlignTime");
      if(length.value!=="") changes.realSecondsPerDay=length.valueAsNumber;
      if(time.value!=="") changes.alignSecond=time.valueAsNumber/1000;
      if(!Object.keys(changes).length){notify("请输入日长或对齐时刻",true);return;}
      const result=await post("clock",changes);
      if(result){model.snapshot=result;length.value="";time.value="";live();notify("服务器时钟已更新");}
    };
    el("opGeometry").onchange=()=>{showGeometry=el("opGeometry").checked;insertion=null;model.index=-1;render();draw();};
    el("opRoute").onchange=()=>load(el("opRoute").value);
    el("opNew").onclick=()=>load("");el("opReload").onclick=async()=>{await refresh();load(d.id);};
    el("opTiming").onchange=async()=>{
      d.untimed=el("opTiming").value==="untimed";
      model.dirty=true;
      render();draw();
      if(!d.untimed && d.steps.length)await estimateTimes();
    };
    el("opName").oninput=()=>{d.name=el("opName").value;model.dirty=true;};
    inspector.querySelectorAll("[data-step]").forEach(b=>b.onclick=()=>selectPoint(Number(b.dataset.step)));
    bindPreview();
    bindBatchLimit(d,indices);
    el("opSave").onclick=save;
    el("opValidate").onclick=()=>validate(false);el("opPublish").onclick=()=>validate(true);
    function selectServiceTiming(){
      const untimed=publications(model.snapshot).find(r=>r.id===el("opServiceRoute").value)?.untimed;
      el("opDeparture").required=!untimed;
      el("opDeparture").value=untimed?"":"06:00";
      el("opDeparture").labels[0].textContent=untimed?"启动时间（留空由调度发车）":"发车时间";
    }
    el("opDeparture").step="1";
    el("opServiceRoute").onchange=()=>{selectServiceTiming();segmentEditor();refreshServicePoints();};
    el("opServiceReset").onclick=()=>editService();
    placementEditor();
    el("opServiceForm").onsubmit=async e=>{
      e.preventDefault(); const parts=el("opDeparture").value.split(":").map(Number);
      const placement=readPlacement();
      if(!placement)return;
      const result=await post("services",{id:el("opServiceForm").dataset.service||"",route:el("opServiceRoute").value,trainNumber:el("opTrain").value,placement,
        departureSecond:el("opDeparture").value?parts[0]*3600+parts[1]*60+(parts[2]||0):-1,daily:el("opDaily").checked,
        effectiveDay:Number(el("opEffectiveDay").value)-1,finalDay:el("opFinalDay").value?Number(el("opFinalDay").value)-1:9007199254740991,
        operatingDays:el("opOperatingDays").value.split(",").reduce((mask,v)=>{const n=Number(v.trim());return n>=1&&n<=7?mask|(1<<(n-1)):mask;},0),
        maxCycles:Number(el("opCycles").value),minimumCycleInterval:Number(el("opCycleInterval").value),requiredVehicle:el("opRequiredVehicle").value||null});
      if(result){model.snapshot=result;live();editService();notify("排班已保存，已提交放车的作业沿用原计划");}
    };
    el("opPrune").onclick=async()=>{const r=await post("prune",{keep:256});if(r){model.snapshot=r;live();}};
    for(const [id,key] of [["opAcceleration","acceleration"],["opDeceleration","deceleration"],["opMaxKmh","maxKmh"]]){
      el(id).step="any";el(id).min=".01";el(id).onchange=()=>{performanceProfile[key]=Number(el(id).value);};
    }
    el("opEstimate").onclick=()=>estimateTimes();
    pointEditor();live();selectServiceTiming();recordingDetail();permissions();
  }
  const sources={existing:"指定现车",blueprint:"服务器蓝图库",consist:"服务器编组库",continue:"接续上一班"};
  const modes={cab:"跟随现有驾驶台",manual:"手动按表",auto:"自动驾驶"};
  const placementAxes={x:"X",y:"Y",z:"Z",dx:"方向 X",dz:"方向 Z"};
  function servicePoint(step){
    if(!step)return null;
    return StopPreview.coordinatesOnEdge(trackIndex().get(step.edgeId)||[],step.fromNodeId,step.position??.5,true);
  }
  function refreshServicePoints(){
    const box=el("opPointName");
    if(!box)return;
    const steps=serviceRoute()?.steps||[];
    const group=document.createElement("optgroup");
    group.label="时刻表位置";
    for(const [n,i] of controlPoints(steps).entries()){
      const s=steps[i];
      group.append(new Option(`${n+1} · ${labels[s.action]||"节点"} ${s.station||""}`, "step:"+i));
    }
    if(box.value.startsWith("step:")){
      for(const key of ["x","y","z"])el("opCoord"+key).value="";
      box.value="";
    }
    box.querySelector("optgroup")?.remove();
    box.options[0].after(group);
    servicePreview=null;
    el("opPlacementStatus").textContent="";
    draw();
  }
  function editService(service){
    const s=service||{}, form=el("opServiceForm"), snap=model.snapshot;
    form.dataset.service=s.id||"";
    el("opServiceSave").textContent=s.id?"保存班次":"添加班次";
    if(s.route)el("opServiceRoute").value=s.route;
    el("opServiceRoute").onchange();
    if(service)el("opDeparture").value=s.departureSecond>=0?clock(s.departureSecond):"";
    el("opTrain").value=s.trainNumber||"";
    el("opEffectiveDay").value=(s.effectiveDay??Math.floor(snap.seconds/86400))+1;
    el("opFinalDay").value=s.finalDay<Number.MAX_SAFE_INTEGER?s.finalDay+1:"";
    el("opOperatingDays").value=[1,2,3,4,5,6,7].filter(n=>(s.operatingDays??127)&(1<<(n-1))).join(",");
    el("opDaily").checked=s.daily??true;
    el("opCycles").value=s.maxCycles||0;
    el("opCycleInterval").value=s.minimumCycleInterval||0;
    placementEditor(s);
    permissions();
    form.scrollIntoView({block:"start"});
  }
  function journeyEnds(route) {
    const zones=new Map((state.live.stations||[]).map(s=>[s.id,s]));
    const result=[];
    for (const [index,step] of (route?.steps||[]).entries()) {
      if (!["LOOP","TERMINATE"].includes(step.action) &&
          !(step.action==="REVERSE" && step.doorSide && step.doorSide!=="NONE")) continue;
      const endpoint=step.action+"/"+(step.stationId||step.station||"");
      const origin=route.steps[step.loopTo];
      const station=zones.get(step.stationId);
      const names=station?.passenger?.names;
      let local=names?.local || station?.name || step.station || "", latin=names?.latin || "";
      if (step.action==="LOOP") {
        const zone=station||zones.get(origin?.stationId);
        const dir=zone?.passenger?.faces?.find(f=>f.trackId && f.trackId===(step.trackId||origin?.trackId) && f.direction)?.direction;
        const name=dir?.local||dir?.ja||dir?.zh;
        local=name||route.name||step.station||"环行";
        latin=name?dir.en||"":"";
      }
      result.push({index,endpoint,step,local,latin});
    }
    return result;
  }

  function segmentEditor(overrides) {
    const box=el("opSegments");
    if (!box) return;
    const route=serviceRoute(), ends=journeyEnds(route);
    const signature=JSON.stringify([route?.id,route?.revision,ends.map(e=>[e.index,e.endpoint])]);
    if (overrides===undefined && box.dataset.signature===signature) return;
    const saved=overrides||{};
    if (!overrides && box.dataset.route===route?.id) {
      const previous=[...box.querySelectorAll("[data-segment]")];
      for (const old of previous) {
        const matches=ends.filter(e=>e.endpoint===old.dataset.endpoint);
        if (matches.length!==1 || previous.filter(s=>s.dataset.endpoint===old.dataset.endpoint).length!==1) continue;
        const i=old.dataset.segment;
        saved[matches[0].index]={endpoint:old.dataset.endpoint,destination:el("opText"+i).value,latin:el("opLatin"+i).value};
      }
    }
    box.dataset.signature=signature;
    box.dataset.route=route?.id||"";
    box.innerHTML=ends.map(({index:i,step,endpoint},n)=>{
      const value=saved[i]?.endpoint===endpoint?saved[i]:{};
      return `<div data-endpoint="${attr(endpoint)}" data-segment="${i}">
        <div class="dest-head"><span>${n+1} · ${labels[step.action]}</span><strong>${esc(step.station||"环线")}</strong></div>
        <output class="dest-board"></output>
        <div class="op-pair">${field("opText"+i,"本段主文",value.destination)}${field("opLatin"+i,"本段拉丁",value.latin)}</div>
      </div>`;
    }).join("");
    for (const input of box.querySelectorAll("input")) resetButton(input);
    previewDestinations();
  }

  function resetButton(input) {
    input.maxLength=128;
    const reset=document.createElement("button");
    reset.type="button";
    reset.textContent="恢复自动";
    reset.className="dest-reset";
    reset.onclick=()=>{ input.value="";input.dispatchEvent(new Event("input",{bubbles:true})); };
    input.previousElementSibling.after(reset);
  }

  function previewDestinations() {
    if (!el("opSegments")) return;
    const full=el("opDestination").value.trim(), latin=el("opLatin").value.trim();
    const loop=el("opLoopDirection").value.trim();
    for (const {index:i,step,local,latin:translation} of journeyEnds(serviceRoute())) {
      const text=el("opText"+i),other=el("opLatin"+i);
      if (!text || !other) continue;
      const fallback=full || (step.action==="LOOP"?loop:"") || local;
      text.placeholder=fallback||"未设置站名";
      other.placeholder=latin||translation||"未设置拉丁文";
      const board=text.closest("[data-segment]").querySelector("output");
      const main=text.value.trim()||fallback, sub=other.value.trim()||latin||translation;
      const name=main+"\n"+sub;
      if (board.dataset.display!==name) {
        board.dataset.display=name;
        board.innerHTML=`<b>${esc(main||"—")}</b><span>${esc(sub)}</span>`;
      }
    }
    for (const reset of el("opPlacement").querySelectorAll(".dest-reset"))
      reset.hidden=!reset.nextElementSibling.value.trim();
  }
  function placementEditor(service={}){
    servicePreview=null;
    const plan=service.placement||{}, source=plan.source||"existing";
    const unattendedDefault=plan.unattended??(plan.mode==="auto");
    const choices=(model.snapshot?.services||[]).filter(s=>s.id!==service.id).map(s=>[s.id,
      s.trainNumber+" · "+(s.departureSecond<0?"调度发车":clock(s.departureSecond))+" · "+(publications(model.snapshot).find(r=>r.id===s.route)?.name||"")]);
    const panel=el("opPlacement");
    panel.innerHTML=`<div class="station-section-title"><b>车辆与放车</b></div>
      ${select("opSource","车辆来源",Object.entries(sources),source)}
      <div id="opExisting">${field("opRequiredVehicle","本务物理体 UUID（留空按车次匹配）",service.requiredVehicle)}</div>
      <div id="opContinuation">${select("opPrevious","终到后接续这班列车",[["","选择上一班"],...choices],plan.previousService)}
        <small>复用上班整列，始发方向按本班路径对齐。终到默认留车。</small></div>
      <div id="opLibrary">
        ${field("opSearch","搜索车名、作者或车型","","search")}
        <div class="action-row"><button type="button" class="secondary" id="opRefreshLibrary">刷新库与点位</button></div>
        ${select("opCatalog","固定版本",[],"")}<div id="opStock"></div>
        ${select("opLead","本务车位",[],"")}
        ${select("opPointName","首车前架放车点",[["","手动录入坐标"]],"")}
        <div class="action-row">
          <button type="button" class="secondary" id="opFlip">反转车首方向</button>
          <button type="button" class="secondary" id="opPlacementFit">定位整列</button>
        </div>
        <small id="opPlacementStatus" aria-live="polite"></small>
        ${field("opDimension","维度",plan.dimension||"minecraft:overworld")}
        <label class="op-remove"><input type="checkbox" id="opRemoveAfter" ${plan.removeOnComplete?"checked":""}> 完成后移除本班列车</label>
        <small>仅移除本班生成的车辆。有接续时优先留车。</small>
        <div class="op-coordinates">${Object.entries(placementAxes).map(([key,name])=>field("opCoord"+key,name,plan.catalogId?plan[key]:key==="dx"?0:key==="dz"?1:"","number")).join("")}</div>
      </div>
      ${select("opMode","驾驶方式",Object.entries(modes),plan.mode||"cab")}
      <label id="opUnattendedRow"><input type="checkbox" id="opUnattended" ${unattendedDefault?"checked":""}> 允许无人值守自动驾驶</label>
      <div id="opPreparation">
        <div class="op-pair">${field("opAdvance","提前量（运营秒）",plan.advanceSeconds??300,"number")}${field("opRetry","重试窗口（游戏刻）",plan.retryTicks??2400,"number")}</div>
        <div class="op-pair">${field("opExpiry","允许迟到（运营秒）",plan.expirySeconds??300,"number")}${select("opExpired","错过放车窗口",[["manual","转人工"],["skip","跳过"]],plan.expired)}</div>
        <small>运营时钟决定放车与发车，准备过程按服务器游戏刻计时。</small>
      </div>
      <details><summary>运行显示号与行先</summary>
        ${field("opDisplayCode","运行显示号（留空沿用车次）",plan.displayCode)}
        ${field("opLoopDirection","环线方向",plan.loopDirection)}
        <small>留空按客运终点推导。分段文字优先于全班设置。</small>
        <div class="op-pair">${field("opDestination","全班主文",plan.destination)}${field("opLatin","全班拉丁",plan.latin)}</div>
        <div id="opSegments"></div></details>`;
    segmentEditor(plan.segments||{});
    resetButton(el("opDestination"));
    resetButton(el("opLatin"));
    panel.oninput=previewDestinations;
    previewDestinations();
    let catalog=[], points=[], pinned=plan.catalogId||"", loaded=false, requestId=0;
    const selector=el("opCatalog"), sourceBox=el("opSource"), mode=el("opMode");
    const pointBox=el("opPointName"), leadBox=el("opLead"), dimension=el("opDimension");
    const note=el("opPlacementStatus");
    refreshServicePoints();
    const coordinateInputs=Object.keys(placementAxes).map(key=>el("opCoord"+key));
    for(const input of coordinateInputs)input.step="any";
    for(const input of [dimension,...coordinateInputs]){
      input.oninput=()=>{pointBox.value="";previewPlacement();};
    }
    const geometry=new Map();
    let pendingGeometry="";
    function previewPlacement(fit=false){
      servicePreview=null;
      note.textContent="";
      if(!el("opLibrary").hidden && pointBox.value.startsWith("step:")){
        const index=Number(pointBox.value.slice(5));
        const steps=serviceRoute()?.steps||[];
        const point=servicePoint(steps[index]);
        const row=catalog.find(v=>v.id===selector.value && v.kind===sourceBox.value);
        if(!point)note.textContent="该节点轨道或高度未加载，请重新选择放车点";
        else if(!row)note.textContent="选择车辆版本后可查看放置方向";
        else {
          const reverse=point.dx*el("opCoorddx").valueAsNumber+point.dz*el("opCoorddz").valueAsNumber<0;
          const cars=geometry.get(row.id) || row.cars.map(car=>({...catalog.find(v=>v.id===car.id),...car}));
          if(!geometry.has(row.id) && cars.some(c=>!Number.isFinite(c.frontOverhang) || !Number.isFinite(c.rearOverhang))){
            note.textContent="正在读取旧版蓝图尺寸…";
            if(pendingGeometry!==row.id){
              pendingGeometry=row.id;
              api("/api/v1/operations/placement?preview="+encodeURIComponent(row.id)).then(stock=>{
                geometry.set(row.id,stock.cars);
                if(selector.isConnected && selector.value===row.id)previewPlacement(true);
              }).catch(error=>{
                if(selector.value===row.id && pointBox.value.startsWith("step:"))note.textContent=error.message;
              }).finally(()=>{if(pendingGeometry===row.id)pendingGeometry="";});
            }
            draw();
            return;
          }
          try{
            const result=StopPreview.placement({cars},steps,index,trackIndex(),reverse,Number(leadBox.value));
            servicePreview={index,result};
            note.textContent=[reverse?"逆时刻表方向":"顺时刻表方向","首车前架对准节点",result.bodies.length+"/"+cars.length+" 节",...result.warnings].join(" · ");
          }catch(error){note.textContent=error.message;}
        }
      }
      if(fit && servicePreview)focusPreview();
      else draw();
    }
    function stockInfo(){
      const row=catalog.find(v=>v.kind===sourceBox.value && v.id===selector.value);
      const stock=el("opStock");
      if(!row){
        stock.textContent=selector.value?"找不到绑定版本 "+selector.value+"，请核对库内容。":loaded?"请选择一个可用版本。":"正在读取服务器车辆库…";
        el("opLead").replaceChildren();
        previewPlacement();
        return;
      }
      const cars=row.cars||[], defaultLead=row.id===plan.catalogId?plan.lead:row.cab?.lead;
      const positions=cars.map((c,i)=>[String(i),`${i+1} · ${c.name||c.id} ${c.reverse?"反向":"正向"}`]);
      el("opLead").innerHTML=options(positions,String(defaultLead??0));
      const side=row.sideView||row.thumbnail;
      const missing=[...(Array.isArray(row.missing)?row.missing:[]),...cars.flatMap((c,i)=>Array.isArray(c.missing)?c.missing.map(m=>`${i+1} 车 · ${m}`):[])];
      stock.innerHTML=`${typeof side==="string" && /^data:image\/(?:png|webp|jpeg);base64,/.test(side)?`<img alt="车辆侧视图" src="${attr(side)}">`:""}
        <b>${esc(row.name)} · v${esc(String(row.version))}</b>
        <small>${esc(row.author||"作者未登记")} · ${cars.length} 辆 · ${Number(row.length).toFixed(2)} m</small>
        <small>首车在左 · ${esc(cars.map(c=>(c.reverse?"←":"→")+(c.name||c.id)).join(" / "))}</small>
        <small>DP 电显 · ${row.displaySupport==null?"库中未标注":row.displaySupport?"支持":"未配置"}</small>
        ${missing.length?`<div class="op-cause">缺少资源 · ${esc(missing.join("、"))}</div>`:""}`;
      previewPlacement(true);
    }
    function filterCatalog(){
      const q=el("opSearch").value.trim().toLowerCase();
      const rows=catalog.filter(v=>v.kind===sourceBox.value && [v.name,v.author,v.type,v.id,...(v.cars||[]).flatMap(c=>[c.name,c.type,c.id])].join(" ").toLowerCase().includes(q));
      const items=rows.map(v=>[v.id,`${v.name} · v${v.version} · ${v.author||"—"}`]);
      if(pinned && !items.some(([id])=>id===pinned))items.unshift([pinned,"当前绑定 · "+pinned]);
      selector.innerHTML=options([["","请选择版本"],...items],pinned);
      stockInfo();
    }
    async function reload(){
      const seq=++requestId;
      try{
        const data=await api("/api/v1/operations/placement");
        if(!selector.isConnected || seq!==requestId)return;
        catalog=data.catalog||[];points=data.points||[];loaded=true;
        for(const option of pointBox.querySelectorAll("option[data-registered]"))option.remove();
        points.forEach((p,i)=>{
          const option=new Option(p.name+" · "+p.dimension,String(i));
          option.dataset.registered="true";
          pointBox.append(option);
        });
        if(!pointBox.value && plan.catalogId){
          const steps=serviceRoute()?.steps||[];
          const match=controlPoints(steps).find(i=>{
            const p=servicePoint(steps[i]);
            return p && p.dimension===dimension.value && ["x","y","z"].every(k=>Math.abs(p[k]-el("opCoord"+k).valueAsNumber)<1e-5)
              && Math.abs(p.dx*el("opCoorddz").valueAsNumber-p.dz*el("opCoorddx").valueAsNumber)<1e-5;
          });
          if(match!=null)pointBox.value="step:"+match;
        }
        filterCatalog();
      }catch(e){if(selector.isConnected && seq===requestId)el("opStock").textContent=e.message;}
    }
    function changeSource(){
      const type=sourceBox.value, library=["blueprint","consist"].includes(type);
      el("opExisting").hidden=type!=="existing";
      el("opContinuation").hidden=type!=="continue";
      el("opLibrary").hidden=!library;
      el("opPreparation").hidden=type==="existing";
      el("opPrevious").required=type==="continue";
      for(const control of [selector,el("opLead"),el("opDimension"),...coordinateInputs])control.required=library;
      mode.innerHTML=options(Object.entries(modes).filter(([id])=>!library || id!=="cab"),library && mode.value==="cab"?"manual":mode.value);
      mode.onchange();
      if(library){filterCatalog();if(!loaded)reload();}
      else previewPlacement();
    }
    sourceBox.onchange=()=>{pinned=sourceBox.value===source?plan.catalogId||"":"";changeSource();};
    const unattended=el("opUnattended");
    let unattendedWasConfigured=Object.hasOwn(plan,"unattended");
    unattended.addEventListener("change",()=>{unattendedWasConfigured=true;});
    mode.onchange=()=>{
      el("opUnattendedRow").hidden=mode.value!=="auto";
      if(mode.value==="auto"&&!unattendedWasConfigured)unattended.checked=true;
    };
    selector.onchange=()=>{pinned=selector.value;stockInfo();};
    el("opRefreshLibrary").onclick=reload;
    el("opSearch").oninput=filterCatalog;
    leadBox.onchange=()=>previewPlacement();
    el("opPlacementFit").onclick=()=>previewPlacement(true);
    pointBox.onchange=()=>{
      if(!pointBox.value){previewPlacement();return;}
      const point=pointBox.value.startsWith("step:") ? servicePoint(serviceRoute()?.steps[Number(pointBox.value.slice(5))]) : points[Number(pointBox.value)];
      if(!point){
        for(const input of coordinateInputs)input.value="";
        previewPlacement();
        return;
      }
      for(const key of Object.keys(placementAxes))el("opCoord"+key).value=point[key];
      dimension.value=point.dimension;
      previewPlacement(true);
    };
    el("opFlip").onclick=()=>{
      for(const key of ["dx","dz"])el("opCoord"+key).value=-Number(el("opCoord"+key).value);
      if(!pointBox.value.startsWith("step:"))pointBox.value="";
      previewPlacement(true);
    };
    changeSource();
  }
  function readPlacement(){
    const value=id=>el("op"+id).value;
    const plan={source:value("Source"),mode:value("Mode"),unattended:value("Mode")==="auto" && el("opUnattended").checked,
      displayCode:value("DisplayCode"),destination:value("Destination"),latin:value("Latin"),loopDirection:value("LoopDirection"),segments:{}};
    for(const node of el("opSegments").querySelectorAll("[data-segment]")){
      const i=node.dataset.segment,destination=value("Text"+i),latin=value("Latin"+i);
      if(destination||latin)plan.segments[i]={destination,latin,endpoint:node.dataset.endpoint};
    }
    if(plan.source==="existing")return plan;
    plan.advanceSeconds=Number(value("Advance"));
    plan.retryTicks=Number(value("Retry"));
    plan.expirySeconds=Number(value("Expiry"));
    plan.expired=value("Expired");
    if(plan.source==="continue")plan.previousService=value("Previous");
    else{
      if(!value("Catalog") || !value("Lead")){notify("请选择有效库版本和本务车位",true);return null;}
      plan.catalogId=value("Catalog");
      plan.removeOnComplete=el("opRemoveAfter").checked;
      plan.lead=Number(value("Lead"));
      plan.dimension=value("Dimension");
      for(const key of Object.keys(placementAxes))plan[key]=Number(value("Coord"+key));
    }
    return plan;
  }
  function permissions() {
    if (!el("operationEditor"))return;
    for(const control of el("operationEditor").querySelectorAll("input,select,button"))
      if(!control.id.startsWith("opPreview")&&!["opRoute","opReload","opGeometry","opApplyLimit","opOverviewLine","opOverview"].includes(control.id)&&!control.hasAttribute("data-locate")&&!control.hasAttribute("data-validation-step")&&!control.hasAttribute("data-op-tab")&&!control.hasAttribute("data-step")&&!control.hasAttribute("data-recording")&&!control.hasAttribute("data-recording-page")&&!control.hasAttribute("data-recording-route")) control.disabled=!writable();
  }
  function load(id) {
    if(model.dirty&&!window.confirm("放弃当前未保存的路径修改？")){el("opRoute").value=model.draft.id;return;}
    insertion=null;showGeometry=false;model.validationEdge=null;model.tab="route";model.draft=structuredClone(model.snapshot?.routes.find(r=>r.id===id)||empty());model.dirty=false;model.index=-1;render();draw();
    const recording=model.snapshot?.recordings?.find(r=>r.routeId===id);if(recording)showRecording(recording.id,0);
  }
  async function save() {
    const d=model.draft;
    const known=new Set(model.snapshot?.routes.map(r=>r.id));
    const result=await post("routes",{...d,expectedRevision:d.revision});
    if(!result)return false;
    model.snapshot=result;
    model.draft=structuredClone(result.routes.find(r=>d.id?r.id===d.id:!known.has(r.id)));
    model.dirty=false;render();notify("路径已保存为草稿；正在运行的班次保留原版本");return true;
  }
  async function estimateTimes() {
    const draft=model.draft, signature=JSON.stringify(draft.steps);
    if(draft.untimed || !draft.steps.length)return;
    const result=await post("estimate",{steps:draft.steps,...performanceProfile});
    if(!result || model.draft!==draft || signature!==JSON.stringify(draft.steps))return false;
    result.times.forEach((time,i)=>Object.assign(draft.steps[i],{
      offsetSeconds:time.arrival,departureOffsetSeconds:time.departure}));
    model.dirty=true;render();draw();return true;
  }
  async function validate(publish) {
    if ((model.dirty||!model.draft.id) && !await save()) return;
    const request={id:model.draft.id,expectedRevision:model.draft.revision};
    let result=await post("validate",request);
    if(!result)return;
    if(publish && result.valid){result=await post("publish",request);if(!result)return;model.snapshot=result;model.draft=structuredClone(result.routes.find(r=>r.id===model.draft.id));render();notify("路径已发布");}
    else {
      const box=el("opValidation");box.replaceChildren();model.validationEdge=null;
      if(result.valid)box.textContent="校验通过，可发布";
      for(const error of result.errors||[]){
        const row=document.createElement("p");box.append(row);
        const match=/^第 (\d+) 项/.exec(error),index=match?Number(match[1])-1:-1;
        const visible=controlPoints(model.draft.steps),at=visible.findIndex(i=>i>=index);
        row.textContent=index<0?error:error.replace(/^第 \d+ 项/,visible[at]===index?`第 ${at+1} 点`:`第 ${at}–${at+1} 点间轨段`);
        if(model.draft.steps[index]){
          const button=document.createElement("button");button.textContent="查看路径点";button.dataset.validationStep=index;
          button.onclick=()=>{model.index=index;model.validationEdge=model.draft.steps[index].edgeId;pointEditor();if(model.validationEdge)focusIssue({edge:model.validationEdge});draw();};
          row.append(" ",button);
        }
      }
      draw();
    }
  }
  function convertDwell(force=false) {
    const real=el("opRealDwell"),operating=el("opDwell"),day=model.snapshot?.realSecondsPerDay;
    if(!real || !operating || !(day>0) || !force && real.dataset.day===String(day))return;
    real.dataset.day=String(day);
    real.max=String(day);
    if(real.dataset.inputUnit==="real"){
      operating.value=real.value===""?"":Math.ceil(real.valueAsNumber*86400/day);
    }else{
      real.value=operating.value===""?"":Number((operating.valueAsNumber*day/86400).toPrecision(12));
    }
  }
  function stationOptions(){return [["","未绑定"],...(state.live.stations||[]).map(s=>[s.id,s.name])];}
  function refreshCoupling(bindings){
    const panel=el("opCoupling");
    if(!panel || panel.hidden)return;
    const ends=model.snapshot?.vehicleEnds||[];
    const signature=JSON.stringify(ends.map(end=>[end.id,end.name,end.localTrainNumber,end.vehicleName]));
    if(!bindings && panel.dataset.ends===signature){checkCoupling();return;}
    panel.dataset.ends=signature;
    const own=el("opVehicleEnd"),target=el("opTargetEnd");
    const values=bindings||[own.value,target.value];
    const items=ends.map(end=>[end.id,[end.localTrainNumber,end.vehicleName,end.name,end.id.slice(-8)].filter(Boolean).join(" · ")]);
    items.sort((a,b)=>a[1].localeCompare(b[1],"zh-CN",{numeric:true}));
    items.unshift(["","选择已加载的插座端部"]);
    // Keep UUIDs when the consist leaves a loaded chunk while editing.
    for(const id of values)if(id&&!items.some(item=>item[0]===id))items.push([id,"未加载 · 保留绑定 · "+id.slice(-8)]);
    own.innerHTML=options(items,values[0]);
    target.innerHTML=options(items,values[1]);
    checkCoupling();
  }
  function checkCoupling(){
    const own=el("opVehicleEnd"),target=el("opTargetEnd"),ends=model.snapshot?.vehicleEnds||[];
    const selected=[own,target].map(control=>{
      const end=ends.find(e=>e.id===control.value);
      const info=el(control.id+"Info");
      info.textContent=end?[end.vehicle?"车体 "+end.vehicle.slice(-8):"未装配车体",end.dimension,end.position].filter(Boolean).join(" · "):control.value;
      info.title=end?"端部 "+end.id+"\n车体 "+(end.vehicle||"未装配"):"";
      return end;
    });
    const [a,b]=selected;
    const dimension=state.segmentsByEdge.get(model.draft.steps[model.index].edgeId)?.[0]?.dimension;
    let error="";
    if(own.value&&own.value===target.value)error="本务端与目标端不能选择同一插座端部。";
    else if(selected.some(end=>end&&ends.filter(e=>end.id===e.id).length>1))error="多个插座共用同一端部 UUID，请先修正重复标识。";
    else if(selected.some(end=>end&&!end.vehicle))error="所选端部尚未装配到物理车体。";
    else if(a&&b&&a.vehicle===b.vehicle)error="两个端部属于同一车体，请选择另一节车。";
    else if(a&&b&&a.dimension!==b.dimension || dimension&&selected.some(end=>end?.dimension&&end.dimension!==dimension))
      error="两个端部必须与作业点位于同一维度。";
    target.setCustomValidity(error);
    const note=el("opCouplingNote");
    const offline=own.value&&!a || target.value&&!b;
    note.classList.toggle("warning",!!(error||offline));
    note.textContent=error||(offline?"已保留未加载端部的绑定。作业前请加载两车，核对端部。":
      !ends.length?"未发现可用端部。请加载车辆，在插座扳手配置中开启端部自动作业。":
      "两端须在插座中配置自动作业。最短停站为 5 运营秒，作业完成后才可发车。");
  }
  function selectPoint(index) {
    if(preview.stock && !insertion && index===model.index && el("opPointForm")){
      el("opPoint").scrollIntoView({block:"nearest"});
      focusPreview();
      return;
    }
    insertion=null;
    model.index=index;
    pointEditor();
    el("opPoint").scrollIntoView({block:"nearest"});
    if(preview.stock)focusPreview();
    else draw();
  }

  function bindPreview() {
    const box=el("opPreviewStock"), status=el("opPreviewStatus");
    function populate(){
      const rows=preview.catalog||[];
      box.replaceChildren(new Option("关闭预览",""));
      for(const kind of ["consist","blueprint"]){
        const group=document.createElement("optgroup");
        group.label=kind==="consist"?"整列编组":"单节蓝图";
        for(const row of rows.filter(r=>r.kind===kind))
          group.append(new Option(`${row.name} · v${row.version} · ${row.cars.length} 节 · ${Number(row.length).toFixed(1)} m`,row.id));
        if(group.children.length)box.append(group);
      }
      box.value=preview.id;
      if(!rows.length)status.textContent="服务器车辆库为空，请先登记车辆。";
    }
    async function reload(){
      const seq=++preview.request;
      box.disabled=true;
      status.textContent="正在读取车辆库…";
      try{
        const data=await api("/api/v1/operations/placement");
        if(!box.isConnected||seq!==preview.request)return;
        preview.catalog=data.catalog||[];
        status.textContent="";
        populate();
        if(preview.id)await choose(box.value);
      }catch(error){
        if(box.isConnected && seq===preview.request)status.textContent=error.message;
      }finally{if(seq===preview.request || preview.catalog)box.disabled=false;}
    }
    async function choose(id){
      const seq=++preview.request;
      preview.id=id;preview.stock=null;preview.error="";
      status.textContent=id?"正在读取车辆尺寸…":"";
      draw();
      if(!id)return;
      try{
        const stock=await api("/api/v1/operations/placement?preview="+encodeURIComponent(id));
        if(seq!==preview.request)return;
        preview.stock=stock;
        if(state.mode!=="operations" || !el("opPreviewStock"))return;
        if(model.index<0 && model.draft.steps.length){model.index=0;pointEditor();}
        if(model.tab==="route")focusPreview();
      }catch(error){
        if(seq!==preview.request)return;
        preview.error=error.message;
        if(el("opPreviewStatus"))el("opPreviewStatus").textContent=preview.error;
      }
    }
    box.onchange=()=>choose(box.value);
    el("opPreviewReload").onclick=reload;
    if(preview.catalog)populate();
    else reload();
    if(preview.error)status.textContent=preview.error;
  }

  function previewStep(){
    const step=model.draft.steps[model.index];
    const field=el("opPosition");
    return step && field && preview.stock ? {...step,position:field.valueAsNumber,action:el("opAction").value} : step;
  }
  function updatePreview(){
    const status=el("opPreviewStatus"), detail=el("opPreviewInfo");
    if(!status)return;
    const stock=preview.stock, step=previewStep();
    if(detail)detail.hidden=!stock;
    if(!stock)return;
    let message="选择路径点查看停靠位置";
    if(step){
      try{
        const result=StopPreview.layout(stock,model.draft.steps,model.index,trackIndex(),step.position??.5,step.action);
        preview.result=result;
        const distance=m=>Math.abs(m)<.005?"对标":(m>0?"前":"后")+Math.abs(m).toFixed(2)+" m";
        message=`${step.action==="PASS"?"通过":"到达"} · 本务 ${result.lead} 车 · 车头${distance(result.head)} · 车尾${distance(result.tail)}`;
        if(result.warnings.length)message+=" · "+result.warnings.join(" · ");
      }catch(error){message=error.message;}
    }
    if(status.textContent!==message)status.textContent=message;
    if(detail){
      const text=stock.name+" · "+message;
      if(el("opPreviewNote").textContent!==text)el("opPreviewNote").textContent=text;
    }
  }
  function focusPreview(){
    draw();
    const points=preview.result?.bodies.flatMap(car=>[car.front,car.back])||[];
    if(!points.length)return;
    const xs=points.map(p=>p.x), zs=points.map(p=>p.z), rect=shell.getBoundingClientRect();
    const x=Math.min(...xs),z=Math.min(...zs),w=Math.max(...xs)-x,h=Math.max(...zs)-z;
    centerOn(x+w/2,z+h/2,Math.min((rect.width-140)/Math.max(1,w),(rect.height-166)/Math.max(1,h)));
  }

  function pointEditor() {
    inspector.querySelectorAll("[data-step]").forEach(b=>b.setAttribute("aria-pressed",String(Number(b.dataset.step)===model.index)));
    const container=el("opPoint"),s=model.draft.steps[model.index];if(!container)return;if(!s){container.replaceChildren();return;}
    const controls=controlPoints(model.draft.steps);
    const ordinal=controls.indexOf(model.index);
    const canInsert=ordinal>=0 && model.index!==controls.at(-1);
    const station=(state.live.stations||[]).find(t=>t.id===s.stationId);
    container.innerHTML=`<form id="opPointForm" class="station-subform"><div class="station-section-title"><b>路径点 ${ordinal>=0?ordinal+1:"（中间轨段）"}</b><span>${esc(shortId(s.edgeId||""))}</span></div>
      <div id="opPreviewInfo" hidden><small id="opPreviewNote"></small><button type="button" class="secondary" id="opPreviewFit">定位整列</button></div>
      ${select("opAction","作业类型",Object.entries(labels),s.action)}${select("opStation","站点",stationOptions(),s.stationId||"")}
      <section id="opCoupling" hidden>
        ${select("opVehicleEnd","本务车端部",[],"")}<small id="opVehicleEndInfo"></small>
        ${select("opTargetEnd","目标车端部",[],"")}<small id="opTargetEndInfo"></small>
        <div><button class="secondary" type="button" id="opReuseEnds">沿用上次连挂两端</button>
          <button class="secondary" type="button" id="opSwapEnds">交换两端</button></div>
        <p id="opCouplingNote" role="status"></p>
      </section>
      ${select("opDoorSide","停车开门（按行驶方向）",[["NONE","不开门"],["LEFT","左侧"],["RIGHT","右侧"],["BOTH","两侧"]],s.doorSide||"NONE")}
      ${select("opTrack","股道",[["","未绑定"],...(station?.tracks||[]).map(t=>[t.id,t.name])],s.trackId||"")}
      ${select("opApproach","进路入口",[["","未绑定"],...(station?.approaches||[]).map(t=>[t.id,t.name])],s.approachId||"")}
      ${field("opArrival","到达（距始发 时:分:秒）",elapsed(s.offsetSeconds))}${field("opLeave","出发（距始发 时:分:秒）",elapsed(s.departureOffsetSeconds??s.offsetSeconds))}
      ${field("opDwell","最短停站（运营秒）",s.minimumDwell||0,"number")}${field("opRealDwell","折合现实秒",0,"number")}${field("opLimit","限速 km/h",s.speedLimit??80,"number")}
      ${field("opPosition","轨道内位置 0–1",s.position??.5,"number")}${field("opLoop","循环返回第几项",controls.indexOf(s.loopTo||0)+1,"number")}
      ${ordinal>=0?`<div class="action-row"><button class="secondary" type="button" id="opInsertBefore">在此点前新增</button>
        ${canInsert?'<button class="secondary" type="button" id="opInsert">在此点后插入</button>':""}</div>`:""}
      <div class="action-row"><button class="action">确认属性</button><button class="secondary" type="button" id="opReverse">反转方向</button><button class="danger" type="button" id="opRemove">移除</button></div></form>`;
    const dwell=el("opDwell"),realDwell=el("opRealDwell");
    dwell.min=realDwell.min="0";dwell.max="86400";dwell.required=realDwell.required=true;
    realDwell.step="any";
    realDwell.dataset.inputUnit="operating";
    dwell.oninput=()=>{realDwell.dataset.inputUnit="operating";convertDwell(true);};
    realDwell.oninput=()=>{realDwell.dataset.inputUnit="real";convertDwell(true);};
    convertDwell(true);
    for(const id of ["opArrival","opLeave"]){
      el(id).closest(".field").hidden=!!model.draft.untimed;
      el(id).oninput=()=>window.LineOverview?.update(true);
      el(id).required=true;el(id).pattern="[0-9]+:[0-5][0-9]:[0-5][0-9]";el(id).title="例如 01:05:30，小时可超过 24";
    }
    for(const id of ["opInsertBefore","opInsert"]){
      const button=el(id);
      if(!button)continue;
      const selected=insertion?.point===s && insertion.button===id;
      if(selected)button.textContent="取消插入";
      button.onclick=()=>{
        insertion=selected?null:{point:s,button:id};
        if(insertion)notify(id==="opInsertBefore" && ordinal===0?"请在地图上点选新始发点":"请在地图上点选经由点");
        pointEditor();
      };
    }
    el("opLoop").min="1";el("opLoop").max=String(Math.max(1,ordinal));
    el("opLoop").disabled=s.action!=="LOOP";
    el("opLimit").min="0";el("opLimit").max="400";el("opLimit").step="any";el("opLimit").required=true;
    el("opPosition").step="any";el("opPosition").min="0";el("opPosition").max="1";
    el("opPosition").oninput=()=>{if(preview.stock)draw();};
    el("opPreviewFit").onclick=focusPreview;
    el("opStation").onchange=()=>{
      const selected=(state.live.stations||[]).find(t=>t.id===el("opStation").value);
      for (const [id,items] of [["opTrack",selected?.tracks],["opApproach",selected?.approaches]])
        el(id).innerHTML=options([["","未绑定"],...(items||[]).map(t=>[t.id,t.name])],"");
    };
    const own=el("opVehicleEnd"),target=el("opTargetEnd");
    own.onchange=target.onchange=checkCoupling;
    const prior=model.draft.steps.slice(0,model.index).findLast(step=>couplingActions.has(step.action));
    if(prior?.action==="ATTACH"&&prior.vehicleEndId&&prior.targetEndId)
      el("opReuseEnds").onclick=()=>refreshCoupling([prior.vehicleEndId,prior.targetEndId]);
    el("opSwapEnds").onclick=()=>refreshCoupling([target.value,own.value]);
    const actionFields=()=>{
      const action=el("opAction").value;
      el("opDoorSide").closest(".field").hidden=!doorActions.has(action);
      el("opPointForm").querySelector('label[for="opDoorSide"]').textContent=action==="REVERSE"?"停车开门（按到达方向）":"停车开门（按行驶方向）";
      el("opLoop").closest(".field").hidden=action!=="LOOP";el("opLoop").disabled=action!=="LOOP";
      const coupling=couplingActions.has(action);
      el("opCoupling").hidden=!coupling;
      el("opReuseEnds").hidden=action!=="DETACH"||!el("opReuseEnds").onclick;
      own.required=target.required=coupling;
      dwell.min=coupling?"5":"0";
      if(coupling){
        if(dwell.valueAsNumber<5){dwell.value="5";dwell.oninput();}
        refreshCoupling(own.options.length?null:[s.vehicleEndId||"",s.targetEndId||""]);
        checkCoupling();
      }else target.setCustomValidity("");
    };
    el("opAction").onchange=()=>{actionFields();if(preview.stock)draw();};actionFields();
    el("opPointForm").onsubmit=async e=>{e.preventDefault();
      const newTime=readElapsed("opArrival")!==s.offsetSeconds || readElapsed("opLeave")!==(s.departureOffsetSeconds??s.offsetSeconds);
      const replan=s.action!==el("opAction").value || s.minimumDwell!==Number(el("opDwell").value) || s.speedLimit!==Number(el("opLimit").value) || s.position!==Number(el("opPosition").value);
      Object.assign(s,{station:(state.live.stations||[]).find(t=>t.id===el("opStation").value)?.name||"",action:el("opAction").value,stationId:el("opStation").value||null,
      trackId:el("opTrack").value||null,approachId:el("opApproach").value||null,offsetSeconds:readElapsed("opArrival"),departureOffsetSeconds:readElapsed("opLeave"),
      doorSide:doorActions.has(el("opAction").value)?el("opDoorSide").value:"NONE",
      minimumDwell:Number(el("opDwell").value),speedLimit:Number(el("opLimit").value),position:Number(el("opPosition").value),loopTo:controls[Number(el("opLoop").value)-1]??0,transit:false,
      vehicleEndId:own.required?own.value:null,targetEndId:target.required?target.value:null});
      const previous=controls.findLast(i=>i<model.index)??-1;
      setApproachLimit(model.draft.steps,previous+1,model.index,s.speedLimit);
      model.dirty=true;if(replan && !newTime)await estimateTimes();render();draw();};
    el("opReverse").onclick=()=>{const segment=segmentFor(s);if(segment){s.fromNodeId=s.fromNodeId===segment.fromNodeId?segment.toNodeId:segment.fromNodeId;s.position=1-(s.position??.5);s.transit=false;model.dirty=true;render();draw();}};
    el("opRemove").onclick=()=>removePoint(s);permissions();
  }
  function segmentFor(s){return state.topology?.segments.find(e=>e.edgeId===s.edgeId);}
  function pointFor(edgeId) {
    const station=(state.live.stations||[]).find(s=>s.tracks?.some(t=>t.edgeIds.includes(edgeId)));
    return {action:"PASS",station:station?.name||"",stationId:station?.id||null,
      trackId:station?.tracks.find(t=>t.edgeIds.includes(edgeId))?.id||null,edgeId,
      minimumDwell:0,speedLimit:80,loopTo:0};
  }
  async function click(p) {
    if(model.tab==="service" && writable() && !el("opLibrary")?.hidden){
      const pin=routePins(serviceRoute()?.steps||[]).find(v=>Math.hypot(v.x-p.x,v.y-p.y)<=11);
      if(pin){
        const box=el("opPointName");
        box.value="step:"+pin.i;
        box.onchange();
      }
      return;
    }
    if(model.busy||model.tab!=="route")return;
    if(preview.stock && !insertion){
      const pin=routePins().find(v=>Math.hypot(v.x-p.x,v.y-p.y)<=11);
      if(pin){selectPoint(pin.i);return;}
    }
    if(!writable())return;
    const pick=routePick(p);if(!pick){notify("请点选亮起的轨道或节点");return;}
    const target={...pointFor(pick.seg.edgeId),fromNodeId:pick.seg.fromNodeId,position:pick.position,transit:false};
    if(!insertion)return appendPoint({...target,action:"TERMINATE"},false);
    const {point,button}=insertion, steps=model.draft.steps;
    if(!steps.includes(point)){insertion=null;return;}
    if(button==="opInsert")return replaceLeg(point,target);
    if(steps[0]===point)return prependOrigin(target);
    const previous=controlPoints(steps).findLast(i=>i<steps.indexOf(point));
    if(previous!=null)return replaceLeg(steps[previous],target,point);
  }
  async function prependOrigin(target){
    const draft=model.draft, steps=draft.steps, old=steps[0], signature=JSON.stringify(steps);
    const start={...target,action:"ORIGIN",offsetSeconds:0,departureOffsetSeconds:0};
    const planned=await plannedPath({start,end:old,allowStartReverse:true,targetDirected:steps.length>1},false);
    const result=planned?.result;
    if(!result?.points.length)return;
    Object.assign(start,result.start);
    const added=legSteps(result,old);
    const former=added.at(-1);
    former.action=old.station || old.minimumDwell || old.departureOffsetSeconds || old.doorSide && old.doorSide!=="NONE"?"STOP":"PASS";
    const prefix=[start,...added];
    const estimate=draft.untimed?null:await post("estimate",{steps:prefix,...performanceProfile});
    if(!draft.untimed && !estimate || model.draft!==draft || JSON.stringify(steps)!==signature)return;
    const shift=estimate?.times.at(-1).arrival??0;
    if((steps.at(-1).departureOffsetSeconds??0)+shift>604800){notify("顺延后的时刻超过 7 天",true);return;}
    prefix.slice(0,-1).forEach((row,i)=>{
      row.offsetSeconds=estimate?.times[i].arrival??0;
      row.departureOffsetSeconds=estimate?.times[i].departure??0;
    });
    Object.assign(old,former);
    for(const row of steps){
      row.departureOffsetSeconds=(row.departureOffsetSeconds??row.offsetSeconds)+shift;
      row.offsetSeconds+=shift;
    }
    draft.steps=prefix.slice(0,-1).concat(steps);
    remapLoops(steps,draft.steps);
    model.index=0;model.validationEdge=null;insertion=null;model.dirty=true;render();draw();
    notify("已新增始发点"+(shift?"，后续时刻顺延 "+shift+" 秒":""));
  }
  function legSteps(result,target){
    return result.points.map((p,i)=>({
      ...(i===result.points.length-1?target:{action:"PASS",station:"",minimumDwell:0,speedLimit:target.speedLimit??80,loopTo:0}),
      transit:i!==result.points.length-1,edgeId:p.edgeId,fromNodeId:p.fromNodeId,position:p.position
    }));
  }
  function remapLoops(before,after){
    for(const loop of after.filter(s=>s.action==="LOOP")){
      const original=before.find(s=>s===loop) || before.at(-1);
      const dest=before[original.loopTo||0];
      loop.loopTo=after.indexOf(dest);
      if(loop.loopTo<0)loop.loopTo=after.findIndex(s=>s.edgeId===dest?.edgeId && s.fromNodeId===dest.fromNodeId && s.position===dest.position);
    }
  }
  async function removePoint(s){
    if(!writable() || model.busy)return;
    const steps=model.draft.steps,i=steps.indexOf(s),controls=controlPoints(steps);
    if(!controls.includes(i)){notify("此处为自动寻路轨段。请插入经由点以调整线路。");return;}
    if(steps.some(row=>row.action==="LOOP" && steps[row.loopTo]===s)){notify("请先调整循环返回点",true);return;}
    const left=controls.findLast(index=>index<i),right=controls.find(index=>index>i);
    if(left!=null && right!=null){await replaceLeg(steps[left],null,steps[right]);return;}
    const before=steps.slice();
    if(i===0)steps.splice(0,right??steps.length);else steps.splice((left??-1)+1);
    if(i===0 && steps.length){
      const shift=steps[0].offsetSeconds;steps[0].action="ORIGIN";
      for(const row of steps){row.offsetSeconds-=shift;row.departureOffsetSeconds-=shift;}
    }
    remapLoops(before,steps);insertion=null;model.index=-1;model.dirty=true;render();draw();
  }
  async function replaceLeg(start,via,endOverride){
    const draft=model.draft,steps=draft.steps,left=steps.indexOf(start);
    const right=endOverride?steps.indexOf(endOverride):controlPoints(steps).find(i=>i>left);
    if(left<0 || right==null || right<=left)return;
    if(steps.some(s=>s.action==="LOOP" && s.loopTo>left && s.loopTo<right)){
      notify("请先调整循环返回点",true);return;
    }
    const end=steps[right],signature=JSON.stringify(steps);
    const allowStartReverse=via!=null && left===0 && start.action==="ORIGIN";
    const planned=await plannedPath({start,end,via:via||undefined,reverse:start.action==="REVERSE",allowStartReverse,targetDirected:true},
      start.action!=="REVERSE");
    if(!planned)return;
    const result=planned.result;
    const first=via?result.first:result;
    const firstLeg=legSteps(first,via||end);
    const added=via?firstLeg.concat(legSteps(result.second,end)):firstLeg;
    if(planned.reverseAtStart){start.action="REVERSE";start.transit=false;}
    if(via && result.reverseAtVia){firstLeg.at(-1).action="REVERSE";firstLeg.at(-1).transit=false;}
    const source=allowStartReverse?{...start,...first.start}:start;
    const estimate=draft.untimed?{times:[source,...added].map(()=>({arrival:0,departure:0}))}
      :await post("estimate",{steps:[source,...added],...performanceProfile});
    if(!estimate || draft!==model.draft || signature!==JSON.stringify(steps))return;
    const departure=start.departureOffsetSeconds??start.offsetSeconds;
    const duration=estimate.times.at(-1).arrival-estimate.times[0].departure;
    const originalDuration=end.offsetSeconds-departure;
    const extra=Math.max(0,duration-originalDuration);
    for(let i=0;i<added.length-1;i++){
      const offset=estimate.times[i+1].arrival-estimate.times[0].departure;
      const arrival=departure+Math.round(offset*(duration?Math.max(originalDuration,duration)/duration:1));
      Object.assign(added[i],{offsetSeconds:arrival,departureOffsetSeconds:arrival});
    }
    const before=steps.slice();
    if(allowStartReverse)Object.assign(start,first.start);
    for(let i=right;i<steps.length;i++){
      steps[i].offsetSeconds+=extra;steps[i].departureOffsetSeconds=(steps[i].departureOffsetSeconds??(steps[i].offsetSeconds-extra))+extra;
    }
    // Keep the endpoint object and its operational settings, including any loop targeting it.
    added[added.length-1]=end;
    draft.steps=steps.slice(0,left+1).concat(added,steps.slice(right+1));
    remapLoops(before,draft.steps);model.index=via?left+firstLeg.length:left;
    model.validationEdge=null;insertion=null;model.dirty=true;render();draw();
    notify((via?"已插入经由点，已重算相邻两段最短路径":"已移除路径点并重新连接")
      +(planned.reverseAtStart?"；已在前一作业点加入换向":"")
      +(via&&result.reverseAtVia?"；已在经由点加入换向":"")
      +(extra?`，后续时刻顺延 ${extra} 秒`:""));
  }
  async function appendPoint(target,targetDirected) {
    if(!writable()||model.busy||!model.draft)return;
    const draft=model.draft,steps=draft.steps,last=steps.at(-1);
    if(last?.action==="LOOP"){notify("请先调整末项循环，再延长路径",true);return;}
    // Extending an ordinary map endpoint makes it a via. Keep an explicitly
    // scheduled dwell at the previous terminus as a stop.
    const extendTerminus=last?.action==="TERMINATE";
    const retainStop=extendTerminus && (last.minimumDwell>0 || last.departureOffsetSeconds>last.offsetSeconds);
    if(retainStop && !last.station){notify("请先为有停站时间的原终到点指定站点",true);return;}
    if(!last){
      steps.push({...target,transit:false,action:"ORIGIN",offsetSeconds:0,departureOffsetSeconds:0});
    }else{
      const before=JSON.stringify(steps),allowStartReverse=steps.length===1&&last.action==="ORIGIN";
      notify("正在寻找两点之间的轨道路径…");
      const planned=await plannedPath({start:last,end:target,reverse:last.action==="REVERSE",
        allowStartReverse,targetDirected},last.action!=="REVERSE");
      if(!planned){if(model.draft===draft){model.validationEdge=target.edgeId;draw();}return;}
      const result=planned.result;
      model.validationEdge=null;
      if(model.draft!==draft||JSON.stringify(steps)!==before){notify("路径已修改，本次寻路结果已取消，请重新选择目标点",true);return;}
      const previous=last.departureOffsetSeconds??last.offsetSeconds;
      const added=legSteps(result,target);
      for(const step of added){step.offsetSeconds=previous;step.departureOffsetSeconds=previous;}
      if(!added.length)return;
      if(planned.reverseAtStart){last.action="REVERSE";last.transit=false;}
      else if(extendTerminus)last.action=retainStop || last.doorSide && last.doorSide!=="NONE"?"STOP":"PASS";
      last.transit=false;
      if(allowStartReverse){last.fromNodeId=result.start.fromNodeId;last.position=result.start.position;}
      draft.steps=steps.concat(added);
      const estimated=await estimateTimes();
      if(estimated)notify((planned.reverseAtStart?"原方向不可达，已在上一作业点加入换向；":"")
        +`已确认两点间最短路径，共 ${Math.round(result.distanceMeters)} m`);
    }
    model.index=draft.steps.length-1;model.dirty=true;
    if(state.mode==="operations")render();draw();
  }
  function fraction(seg,p) {
    let best=Infinity,result=.5;
    // Topology samples are uniformly spaced along the full 3D edge, even on slopes and curves.
    for(let i=0;i<seg.points.length-1;i++) {
      const a=worldToScreen(seg.points[i].x,seg.points[i].z),b=worldToScreen(seg.points[i+1].x,seg.points[i+1].z),dx=b.x-a.x,dy=b.y-a.y;
      const t=Math.max(0,Math.min(1,((p.x-a.x)*dx+(p.y-a.y)*dy)/(dx*dx+dy*dy||1))),distance=Math.hypot(p.x-a.x-dx*t,p.y-a.y-dy*t);
      if(distance<best){best=distance;result=(i+t)/(seg.points.length-1);}
    }
    return (seg.startFraction??0)+result*((seg.endFraction??1)-(seg.startFraction??0));
  }
  function routePick(p){
    if(!p||!state.topology?.segments?.length)return null;
    const seg=nearestSegment(p.x,p.y,12);if(!seg || seg.points.length<2)return null;
    let best=9,position=fraction(seg,p),node=false;
    for(const [point,frac] of [[seg.points[0],seg.startFraction??0],[seg.points.at(-1),seg.endFraction??1]]){
      if(frac!==0 && frac!==1)continue;
      const q=worldToScreen(point.x,point.z),d=Math.hypot(p.x-q.x,p.y-q.y);
      if(d<best){best=d;position=frac;node=true;}
    }
    return {seg,position,node};
  }
  let nodeTopology,trackNodes=[];
  function drawPickNodes(){
    if(nodeTopology!==state.topology?.segments){
      nodeTopology=state.topology?.segments;
      const nodes=new Map();
      for(const s of state.topology?.segments||[]){
        if(s.points.length<2)continue;
        if((s.startFraction??0)===0)nodes.set(s.fromNodeId,s.points[0]);
        if((s.endFraction??1)===1)nodes.set(s.toNodeId,s.points.at(-1));
      }
      trackNodes=[...nodes.values()];
    }
    ctx.fillStyle="#122432";ctx.strokeStyle="#93dfff";ctx.lineWidth=1.5;
    const width=ctx.canvas.clientWidth,height=ctx.canvas.clientHeight;
    ctx.beginPath();
    for(const node of trackNodes){
      const v=worldToScreen(node.x,node.z);if(v.x < -5||v.x>width+5||v.y < -5||v.y>height+5)continue;
      ctx.moveTo(v.x+3.5,v.y);ctx.arc(v.x,v.y,3.5,0,Math.PI*2);
    }
    ctx.fill();ctx.stroke();
  }
  function drawPickHover(){
    const width=ctx.canvas.clientWidth;
    const pick=!state.drag&&state.pointer&&routePick(state.pointer);
    if(!pick)return;
    const {seg,position,node}=pick;
    const at=coordinates({edgeId:seg.edgeId,fromNodeId:seg.fromNodeId,position});if(!at)return;
    const pin=worldToScreen(at.x,at.z);
    ctx.strokeStyle="#8ee9ff";ctx.lineWidth=2;ctx.setLineDash([4,4]);ctx.beginPath();
    seg.points.forEach((p,i)=>{const q=worldToScreen(p.x,p.z);i?ctx.lineTo(q.x,q.y):ctx.moveTo(q.x,q.y);});
    ctx.stroke();ctx.setLineDash([]);ctx.beginPath();ctx.arc(pin.x,pin.y,8,0,Math.PI*2);ctx.stroke();
    const title=node?"选取轨道节点":"选取轨段内位置";
    ctx.font="12px sans-serif";ctx.textAlign="left";ctx.textBaseline="middle";
    const box=ctx.measureText(title).width+12,x=Math.max(0,Math.min(width-box,pin.x+12)),y=Math.max(0,pin.y-25);
    ctx.fillStyle="#c0f3ff";queueMapLabel(title,pin,x+6-pin.x,y+15-pin.y,{background:"#142932"});
  }
  let indexedSegments,edgeIndex;
  function trackIndex(){
    const segments=state.topology?.segments;
    if(!edgeIndex||segments!==indexedSegments){
      indexedSegments=segments;edgeIndex=new Map();
      for(const seg of segments||[]){
        if(!edgeIndex.has(seg.edgeId))edgeIndex.set(seg.edgeId,[]);
        edgeIndex.get(seg.edgeId).push(seg);
      }
    }
    return edgeIndex;
  }
  function coordinates(s){
    return StopPreview.coordinatesOnEdge(trackIndex().get(s.edgeId)||[],s.fromNodeId,s.position??.5);
  }
  // Build only the portions actually travelled between successive timetable points.
  function visits(steps,byEdge){
    const list=[],counts=new Map();
    function add(s,a,b){
      const edge=byEdge.get(s.edgeId)?.[0];if(!edge)return;
      if(s.fromNodeId!==edge.fromNodeId){a=1-a;b=1-b;}
      if(Math.abs(a-b)<1e-7)return;
      const prev=list.at(-1);
      if(prev && prev.id===s.edgeId && Math.abs(prev.b-a)<1e-7 && (b-a)*(prev.b-prev.a)>0){prev.b=b;return;}
      const lane=counts.get(s.edgeId)||0;counts.set(s.edgeId,lane+1);
      list.push({id:s.edgeId,a,b,lane});
    }
    for(let i=1;i<steps.length;i++){
      const s=steps[i-1],t=steps[i],start=s.position??.5,end=t.position??.5;
      if(s.edgeId===t.edgeId)add(t,t.fromNodeId===s.fromNodeId?start:1-start,end);
      else {add(s,start,s.action==="REVERSE"?0:1);add(t,0,end);}
    }
    return list;
  }
  function drawVisit(visit,segments){
    const canonical=segments[0].fromNodeId;
    const palette=["#5bc991","#65b8ff","#ec9dff","#f3cf6e"];
    for(const seg of segments){
      const reverse=seg.fromNodeId!==canonical;
      const a=reverse?1-visit.a:visit.a,b=reverse?1-visit.b:visit.b;
      const start=seg.startFraction??0,end=seg.endFraction??1,n=seg.points.length-1;
      const lo=Math.max(start,Math.min(a,b)),hi=Math.min(end,Math.max(a,b));
      if(n<1||hi-lo<1e-8)continue;
      const fractions=[lo,...new Set([...seg.points.map((_,i)=>start+(end-start)*i/n),1/16,15/16].filter(t=>t>lo&&t<hi).sort((a,b)=>a-b)),hi];
      if(b<a)fractions.reverse();
      const points=fractions.map(f=>{
        const k=Math.max(0,Math.min(n,(f-start)/(end-start)*n)),i=Math.min(n-1,Math.floor(k));
        const p=seg.points[i],q=seg.points[i+1],t=k-i;
        const at=worldToScreen(p.x+(q.x-p.x)*t,p.z+(q.z-p.z)*t);
        // Separate successive passes in screen space. Taper back to the physical junction.
        const shift=visit.lane*5*Math.min(1,f*16,(1-f)*16);
        const dx=q.x-p.x,dz=q.z-p.z,len=Math.hypot(dx,dz)||1,sign=reverse?-1:1;
        return {x:at.x+sign*dz/len*shift,y:at.y-sign*dx/len*shift};
      });
      ctx.beginPath();points.forEach((p,i)=>i?ctx.lineTo(p.x,p.y):ctx.moveTo(p.x,p.y));
      ctx.lineWidth=5;ctx.strokeStyle="#152128";ctx.stroke();
      const color=palette[visit.lane%palette.length];ctx.strokeStyle=color;ctx.lineWidth=3;ctx.stroke();
      const lens=points.slice(1).map((p,i)=>Math.hypot(p.x-points[i].x,p.y-points[i].y));
      const total=lens.reduce((a,b)=>a+b,0);
      const count=Math.max(1,Math.floor(total/80));let distance=0,arrow=0;
      for(let j=0;j<lens.length;j++){
        const d=lens[j];if(!d)continue;
        while(arrow<count && (arrow+.5)*total/count<=distance+d){
          const t=((arrow+.5)*total/count-distance)/d,u=points[j],v=points[j+1],dx=(v.x-u.x)/d,dy=(v.y-u.y)/d;
          const x=u.x+t*d*dx,y=u.y+t*d*dy,size=Math.min(6,total*.3);
          ctx.beginPath();ctx.moveTo(x+dx*size,y+dy*size);
          ctx.lineTo(x-dx*size-dy*size*.75,y-dy*size+dx*size*.75);
          ctx.lineTo(x-dx*size+dy*size*.75,y-dy*size-dx*size*.75);ctx.closePath();ctx.fillStyle=color;ctx.fill();
          arrow++;
        }
        distance+=d;
      }
    }
  }
  function routePins(steps=model.draft.steps){
    const pins=[];
    controlPoints(steps).forEach((i,n)=>{
      const step=steps===model.draft.steps && model.tab==="route" && i===model.index ? previewStep() : steps[i];
      if(!Number.isFinite(step.position??.5))return;
      const world=coordinates(step);if(!world)return;
      const anchor=worldToScreen(world.x,world.z);
      let x=anchor.x,y=anchor.y;
      for(let slot=0;pins.some(p=>Math.hypot(p.x-x,p.y-y)<23);slot++){
        const ring=Math.floor(slot/8)+1,angle=(slot%8)*Math.PI/4-Math.PI/2;
        x=anchor.x+26*ring*Math.cos(angle);y=anchor.y+26*ring*Math.sin(angle);
      }
      pins.push({x,y,anchor,i,n});
    });return pins;
  }
  function context(p){
    const pins=routePins(),hit=pins.find(v=>Math.hypot(v.x-p.x,v.y-p.y)<=13);
    if(!hit)return;
    showTab("route");selectPoint(hit.i);
  }
  function drawRoute() {
    if(state.mode!=="operations"||!model.draft)return;
    ctx.save();
    if(model.recording){
      ctx.strokeStyle="#e0ba63";ctx.lineWidth=6;ctx.setLineDash([7,4]);
      for(const trace of model.recording.traversals||[]){
        for(const seg of state.topology?.segments||[]){
          if(seg.edgeId!==trace.start.edgeId)continue;
          let a=trace.start.fromNodeId===seg.fromNodeId?trace.start.position:1-trace.start.position;
          let b=trace.end.fromNodeId===seg.fromNodeId?trace.end.position:1-trace.end.position;
          let lo=Math.max(Math.min(a,b),seg.startFraction??0),hi=Math.min(Math.max(a,b),seg.endFraction??1);
          if(hi<lo)continue;
          const fractions=[lo,...seg.points.map((_,i)=>(seg.startFraction??0)+i/Math.max(1,seg.points.length-1)*((seg.endFraction??1)-(seg.startFraction??0))).filter(t=>t>lo&&t<hi),hi];
          ctx.beginPath();fractions.forEach((t,i)=>{const p=coordinates({edgeId:seg.edgeId,fromNodeId:seg.fromNodeId,position:t});if(!p)return;const q=worldToScreen(p.x,p.z);i?ctx.lineTo(q.x,q.y):ctx.moveTo(q.x,q.y);});ctx.stroke();
        }
      }
      ctx.setLineDash([]);
    }
    for(const marker of model.snapshot?.parkingMarkers||[]){const point=coordinates(marker);if(!point)continue;const p=worldToScreen(point.x,point.z);ctx.fillStyle="#e0ba63";ctx.fillRect(p.x-3,p.y-7,6,14);ctx.font="11px sans-serif";queueMapLabel(marker.name,p,6,-6);}
    const byEdge=trackIndex();
    const shown=model.tab==="service" ? serviceRoute()?.steps||[] :
      model.tab==="running"&&model.focusRun?model.snapshot?.runs.find(r=>r.id===model.focusRun)?.route.steps??model.draft.steps:model.draft.steps;
    for(const visit of visits(shown,byEdge))drawVisit(visit,byEdge.get(visit.id));
    preview.result=null;
    if(model.tab==="route"){
      updatePreview();
      if(preview.result)StopPreview.paint(preview.result);
    }else if(model.tab==="service" && servicePreview){
      preview.result=servicePreview.result;
      StopPreview.paint(preview.result);
    }
    if(model.tab==="route"&&showGeometry&&writable())drawPickNodes();
    const pins=routePins(shown);
    for(const pin of pins){
      if(pin.x===pin.anchor.x && pin.y===pin.anchor.y)continue;
      const side=pin.x>=pin.anchor.x?1:-1;
      drawLabelLeader(ctx,pin.anchor,pin.x-side*15,pin.x,pin.y,"#93b4aa");
    }
    for(const {x,y,i,n} of pins){
      mapLabelObstacles.push({x:x-10,y:y-10,w:20,h:20});
      const selected=model.tab==="route" && i===model.index || model.tab==="service" && i===servicePreview?.index;
      ctx.lineWidth=2;ctx.strokeStyle=selected?"#ffde85":"#67c89a";
      ctx.beginPath();ctx.arc(x,y,10,0,Math.PI*2);ctx.fillStyle=selected?"#f2c969":"#111a15";ctx.fill();ctx.stroke();
      ctx.fillStyle=selected?"#111":"#fff";ctx.textAlign="center";ctx.textBaseline="middle";ctx.font="11px sans-serif";ctx.fillText(String(n+1),x,y);
    }
    const issue=model.tab==="running"?model.snapshot?.runs.find(r=>r.id===model.focusRun)?.issue:model.tab==="route"&&model.validationEdge?{edge:model.validationEdge}:null;
    if(issue){
      const {segments,node}=issueLocation(issue);
      ctx.strokeStyle="#ffad46";ctx.lineWidth=7;ctx.lineCap="round";
      for(const seg of segments){ctx.beginPath();seg.points.forEach((p,i)=>{const q=worldToScreen(p.x,p.z);if(i)ctx.lineTo(q.x,q.y);else ctx.moveTo(q.x,q.y);});ctx.stroke();}
      if(node){const q=worldToScreen(node.x,node.z);ctx.beginPath();ctx.arc(q.x,q.y,12,0,Math.PI*2);ctx.stroke();}
    }
    if(model.tab==="route"&&writable())drawPickHover();
    ctx.restore();
  }
  function markerEditor(id){
    const m=model.snapshot.parkingMarkers.find(m=>m.id===id);if(!m)return;
    const tracks=(state.live.stations||[]).flatMap(st=>st.tracks.filter(t=>t.edgeIds.includes(m.edgeId)).map(t=>({station:st.id,id:t.id,name:st.name+" / "+t.name})));
    el("opMarkerEdit").innerHTML=`<form id="opMarkerForm" class="station-subform">${field("opMarkerName","标号",m.name)}${field("opMarkerPurpose","用途",m.purpose||"停车")}${select("opMarkerTrack","站点 / 股道",[["","未关联"],...tracks.map(t=>[t.id,t.name])],m.trackId||"")}${field("opMarkerPosition","轨道内位置 0–1",m.position,"number")}
    <div class="field"><label><input id="opMarkerReverse" type="checkbox"> 反转有效行驶方向</label></div><div class="action-row"><button class="action">保存</button><button id="opMarkerRemove" type="button" class="danger">移除</button><button id="opMarkerPoint" type="button" class="secondary">加入路径</button></div></form>`;
    el("opMarkerPosition").step="any";el("opMarkerPosition").min=0;el("opMarkerPosition").max=1;
    el("opMarkerForm").onsubmit=async e=>{e.preventDefault();const r=await post("marker",{id,name:el("opMarkerName").value,purpose:el("opMarkerPurpose").value,stationId:tracks.find(t=>t.id===el("opMarkerTrack").value)?.station||null,trackId:el("opMarkerTrack").value||null,position:Number(el("opMarkerPosition").value),reverse:el("opMarkerReverse").checked});if(r){model.snapshot=r;live();markerEditor(id);draw();}};
    el("opMarkerRemove").onclick=async()=>{const r=await post("marker",{id,remove:true});if(r){model.snapshot=r;el("opMarkerEdit").replaceChildren();live();draw();}};
    el("opMarkerPoint").onclick=async()=>{
      const station=(state.live.stations||[]).find(s=>m.stationId?s.id===m.stationId:s.tracks?.some(t=>t.edgeIds.includes(m.edgeId)));
      await appendPoint({...pointFor(m.edgeId),action:"STOP",station:station?.name||m.name,stationId:station?.id||null,
        trackId:m.trackId||station?.tracks.find(t=>t.edgeIds.includes(m.edgeId))?.id||null,
        fromNodeId:m.fromNodeId,position:m.position},true);
    };permissions();
  }
  const runStates={
    WAITING_PLACEMENT:["等待放车或接续","wait"],PLACING:["正在落轨","wait"],PLACEMENT_FAILED:["放车转人工","stop"],WAITING_DRIVER:["等待司机","wait"],
    WAITING_TIME:["等待发车","wait"],WAITING_ADAPTER:["待车辆接管","wait"],APPROACH_ORIGIN:["驶向始发点","go"],
    RUNNING:["运行中","go"],DWELL:["停站","wait"],BLOCKED:["受阻","warn"],FAULT:["故障","stop"],EMERGENCY:["紧急制动","stop"],
    PAUSED:["已暂停","muted"],MANUAL:["手动按表","wait"],DEPARTING:["正在发车","info"],CHARGING:["充风","wait"],BRAKING:["制动确认","wait"],
    SHUNTING:["调车","go"],WORKING:["连解挂","go"],COMPLETE:["完成","go"],CANCELLED:["已取消","muted"]
  };
  const ended=r=>r.state==="COMPLETE"||r.state==="CANCELLED";
  function issueLocation(issue){
    if(!issue)return {segments:[],node:null,section:null};
    const section=(state.live.signalSections||[]).find(s=>s.id===issue?.section);
    const ids=section?.edgeIds?.length?section.edgeIds:issue?.edge?[issue.edge]:[];
    const segments=ids.flatMap(id=>trackIndex().get(id)||[]).filter(s=>s.points?.length);
    const node=issue?.node && (state.topology?.junctions||[]).find(j=>j.id===issue.node);
    return {segments,node,section};
  }
  function focusIssue(issue){
    const {segments,node}=issueLocation(issue);
    if(node)centerOn(node.x,node.z,Math.max(state.view.scale,2));
    else if(segments.length)focusEdges(segments.map(s=>s.edgeId));
    else notify("当前轨道拓扑没有这个位置");
  }
  function runCard(r,expanded){
    const [status,tone]=runStates[r.state]||[r.state,"muted"];
    const controls=controlPoints(r.route.steps);
    const next=controls.findIndex(index=>index>=r.step);
    const step=r.route.steps[controls[next]],issue=r.issue,loc=issueLocation(issue);
    const station=(state.live.stations||[]).find(s=>s.id===issue?.station);
    const owner=issue?.owner?.startsWith("run:")?model.snapshot.runs.find(v=>v.id===issue.owner.slice(4)):null;
    let conflict=owner?"冲突车次 "+owner.trainNumber:"";
    if(owner && owner.trainNumber===r.trainNumber){
      const ownerState=runStates[owner.state]?.[0]||owner.state;
      conflict+=owner.id===r.id?"（本班次）":`（另一班次 · ${owner.route.name} · ${clock(owner.departure)} · ${ownerState}）`;
    }
    const where=[station?.name,loc.section?.name,conflict].filter(Boolean).map(esc).join(" · ");
    const located=loc.node||loc.segments.length, observed=r.lastObserved>=0;
    const pending=model.snapshot?.pendingMatches?.[r.id];
    const routes=(state.live.activeStationRoutes||[]).filter(route=>route.source==="run:"+r.id);
    const reservations=routes.map(route=>{
      const yard=(state.live.stations||[]).find(s=>s.id===route.stationId);
      return `<p>${esc(yard?.name||"站场")} · ${esc(stationRouteDescription(yard,route))}</p>`;
    }).join("");
    const shownReason=r.reason||"";
    const canAuthorize=r.state==="WAITING_DRIVER" && issue?.group==="无人值守" && !r.paused
      && observed && Math.abs(r.lastSpeed)<1/3.6 && r.placement?.mode==="auto" && !r.placement.unattended;
    const metric=(label,value)=>`<div><dt>${label}</dt><dd>${esc(String(value))}</dd></div>`;
    const act=(action,title)=>`<button class="secondary" data-run="${attr(r.id)}" data-action="${action}">${title}</button>`;
    return `<article class="op-run" data-tone="${tone}"><header><strong>${esc(r.trainNumber)}</strong><span>${esc(status)}</span></header>
      <p>${esc(r.route.name)} v${r.route.revision} · 第 ${(r.cycle||0)+1} 轮 · ${r.route.untimed?"无时刻":r.pathOnly?"通达测试":"按图运行"}</p>
      ${r.placement?`<p>${esc(sources[r.placement.source])} · 显示号 ${esc(r.placement.displayCode||r.trainNumber)} · ${esc(modes[r.placement.mode])}
        ${r.placement.mode==="auto"?(r.placement.unattended?" · 本班允许无人值守":" · 本班需司机在席"):""}
        ${r.pendingPlacement&&!ended(r)?` · 准备 ${r.preparationTicks}/${r.placement.retryTicks} 刻`:""}${r.instance?" · 整列 "+esc(shortId(r.instance)):""}</p>`:""}
      ${reservations}
      ${r.placement?.removeOnComplete?`<div class="op-cause"><b>终到移除</b> ${esc(r.removalMessage||(r.state==="CANCELLED"?"已取消，保留车辆":"完成后移除本班列车"))} ${r.removalState==="BLOCKED"?act("retry-removal","重新核验并移除"):""}</div>`:""}
      ${shownReason?`<div class="op-cause"><b>${esc(issue?.group||"运行反馈")}</b> ${esc(shownReason)} ${where?`<small>${where}</small>`:""}${located?`<button class="secondary" data-locate="${attr(r.id)}">地图定位</button>`:""}</div>`:""}
      ${canAuthorize?act("authorize-unattended","授权本次无人驾驶"):""}
      ${r.ignoreMissingSignal?`<div class="op-cause"><b>信号保护</b> 已允许本运行实例通过未配置信号的区间，遇到实际停车信号仍会停车。</div>`:""}
      ${r.controller && !observed && !ended(r)?`<div class="op-cause"><b>车辆反馈</b> 本次读档后，已绑定的总控尚未回报。请加载车辆所在区块。若车体仍未出现，请检查服务端日志里的 Sable 车体读取错误（Failed to load sub-level）。</div>`:""}
      ${pending?`<div class="op-cause"><b>车次匹配</b> ${esc(pending)}</div>`:""}
      <dl>${metric("下一作业",`${next+1}/${controls.length} · ${labels[step?.action]||"作业点"} ${step?.station||""}`)}
      ${metric(r.step===controls[next]?"目标距离":"至下一轨段通过点",r.distanceStep===r.step&&r.distanceCycle===r.cycle&&r.distanceKnown?Number(r.remaining).toFixed(1)+" m":"待定位")}
      ${metric("本务车辆",r.vehicle?shortId(r.vehicle):"待绑定")}${metric("实测速度",observed?(Number(r.lastSpeed)*3.6).toFixed(1)+" km/h":"—")}
      ${metric("最近反馈",observed?clock(r.lastObserved):"尚未收到")}${metric("计划到达",r.route.untimed || r.pathOnly?"无时刻限制":clock(r.departure+(r.cycleOffset||0)+(step?.offsetSeconds||0)))}</dl>
      ${r.operationStage?`<p>作业阶段 · ${esc(operationStages[r.operationStage]||r.operationStage)}</p>`:""}
      ${r.actual?.length?`<details data-log="${attr(r.id)}" ${expanded.has(r.id)?"open":""}><summary>实际作业记录（${r.actual.length}）</summary>${r.actual.slice(-32).reverse().map(a=>`<p>第 ${a.cycle+1} 轮 / ${controls.includes(a.step)?controls.indexOf(a.step)+1:"中间轨段"} · 到 ${clock(a.arrived)} · 发 ${clock(a.departed)}</p>`).join("")}</details>`:""}
      ${ended(r)?"":`<footer>${r.issue?.missingSignalBypassAvailable&&r.state==="BLOCKED"?act("ignore-missing-signal","无视信号前进"):""}${r.ignoreMissingSignal?act("respect-signals","恢复信号保护"):""}${r.pathOnly||r.placementFailed?"":act("depart-now","立刻发车")}${r.placementFailed?act("resume","重试原作业"):r.paused||["FAULT","EMERGENCY"].includes(r.state)?act("resume","恢复"):act("pause","暂停")}${act("cancel","取消")}</footer>`}</article>`;
  }
  function live() {
    if(!el("operationEditor")||!model.snapshot)return;
    const snap=model.snapshot;
    segmentEditor();
    previewDestinations();
    const routeSelect=el("opRoute"),serviceSelect=el("opServiceRoute");
    const routeOptions=options([["","新建路径"],...snap.routes.map(r=>[r.id,`${r.name} · v${r.revision} · ${r.published?"已发布":"草稿"}`])],model.draft.id);
    if(routeSelect.innerHTML!==routeOptions)routeSelect.innerHTML=routeOptions;
    const selectedService=serviceSelect.value || model.draft.id,serviceOptions=options(publications(snap).map(r=>[r.id,r.name+(r.untimed?" · 无时刻":"")]),selectedService);
    if(serviceSelect.innerHTML!==serviceOptions){
      const before=serviceSelect.value;
      serviceSelect.innerHTML=serviceOptions;
      if(before!==serviceSelect.value)serviceSelect.onchange?.();
    }
    el("operationClock").innerHTML=`<div class="data-row"><span>主世界时间 · 第 ${Math.floor(snap.seconds/86400)+1} 天</span><b>${clock(snap.seconds)}</b></div>`;
    convertDwell();
    refreshCoupling();
    el("opDayLength").placeholder=`当前 ${Number(snap.realSecondsPerDay.toFixed(3))} 现实秒`;
    el("opMarkers").innerHTML=(snap.parkingMarkers||[]).map(m=>`<div class="station-config-row"><button data-marker="${m.id}" class="secondary">${esc(m.name)}</button><span>${esc(m.dimension)} · ${Number(m.position).toFixed(3)}</span></div>`).join("")||'<div class="list-empty">用停车标物品在 Create 轨道上右键放置</div>';
    el("opMarkers").querySelectorAll("[data-marker]").forEach(b=>b.onclick=()=>markerEditor(b.dataset.marker));
    const routeNames=new Map(publications(snap).map(route=>[route.id,route.name]));
    const days=s=>{
      if(!s.daily)return "第 "+(s.effectiveDay+1)+" 天";
      if(s.operatingDays===127)return "每日";
      return "每周 "+[1,2,3,4,5,6,7].filter(n=>s.operatingDays&(1<<(n-1))).join("、");
    };
    const byTime=s=>s.departureSecond<0?86400:s.departureSecond;
    const services=[...snap.services].sort((a,b)=>byTime(a)-byTime(b)||a.trainNumber.localeCompare(b.trainNumber));
    el("opServices").innerHTML=services.map(s=>`<div class="station-config-row"><span><b>${esc(s.trainNumber)} · ${s.departureSecond<0?"调度发车":clock(s.departureSecond)}</b>
      <small>${esc(routeNames.get(s.route)||"路径未发布")} · ${days(s)}</small><small>${esc(sources[s.placement?.source||"existing"])}${s.placement?.advanceSeconds&&s.departureSecond>=0?" · "+(s.departureSecond<s.placement.advanceSeconds?"前日 ":"")+clock(s.departureSecond-s.placement.advanceSeconds)+" 准备":""}</small></span>
      <button class="secondary" data-edit-service="${attr(s.id)}">编辑</button>
      <button class="secondary" data-depart-service="${attr(s.id)}">立刻发车</button><button data-remove-service="${attr(s.id)}">移除</button></div>`).join("");
    el("opServices").querySelectorAll("[data-edit-service]").forEach(b=>b.onclick=()=>editService(services.find(s=>s.id===b.dataset.editService)));
    el("opServices").querySelectorAll("[data-depart-service]").forEach(b=>b.onclick=async()=>{
      const id=b.dataset.departService;
      const active=snap.runs.find(r=>r.service===id&&!ended(r));
      const result=await post("depart-now",{id});
      if(!result)return;
      model.snapshot=result;showTab("running");live();
      notify(active?.placementFailed?"正在重试原班次放车":active?.pendingPlacement?"已沿用准备中的放车作业":
        active?"已沿用当前运行实例":"班次已提交，请查看运行监视");
    });
    el("opServices").querySelectorAll("[data-remove-service]").forEach(b=>b.onclick=async()=>{const r=await post("remove-service",{id:b.dataset.removeService});if(r){model.snapshot=r;live();}});
    const runs=[...snap.runs].reverse();
    const pendingRemoval=r=>["PENDING","BLOCKED"].includes(r.removalState);
    const history=runs.filter(r=>ended(r)&&!pendingRemoval(r)), active=runs.filter(r=>!ended(r)||pendingRemoval(r));
    const box=el("opRuns");
    const expanded=new Set([...box.querySelectorAll("[data-log][open]")].map(d=>d.dataset.log));
    if(box.querySelector("#opHistory"))model.historyOpen=box.querySelector("#opHistory").open;
    box.innerHTML=active.map(r=>runCard(r,expanded)).join("") || '<p class="list-empty">当前没有运行中的车次</p>';
    if(history.length)box.insertAdjacentHTML("beforeend",`<details id="opHistory" ${model.historyOpen?"open":""}><summary>已结束记录（${history.length}）</summary>${history.map(r=>runCard(r,expanded)).join("")}</details>`);
    box.querySelectorAll("[data-locate]").forEach(b=>b.onclick=()=>{
      const r=snap.runs.find(r=>r.id===b.dataset.locate);
      if(!r)return;model.focusRun=r.id;focusIssue(r.issue);draw();
    });
    if(model.focusRun && !active.some(r=>r.id===model.focusRun && r.issue))model.focusRun=null;
    if(model.tab==="running")draw();
    el("opRuns").querySelectorAll("[data-run]").forEach(b=>b.onclick=async()=>{
      const {run,action}=b.dataset;
      if(action==="authorize-unattended"){
        const train=snap.runs.find(r=>r.id===run);
        if(!train || !window.confirm(`允许 ${train.trainNumber} 本次无人驾驶？满足发车条件后列车将自动运行。仅本次有效。`))return;
      }
      const r=await post("run",{id:run,action});
      if(r){model.snapshot=r;live();}
    });
    recordingList();permissions();
  }
  const distanceText = meters => meters>=1000?`${(meters/1000).toFixed(3)} km`:`${Number(meters||0).toFixed(1)} m`;
  function recordedValue(raw,type=""){
    if(!raw)return "—";
    const match=raw.match(/^([^ =]+) = (.*)$/);if(match){type=match[1];raw=match[2];}
    const id=type.split(":").pop();
    if(raw==="true"||raw==="false")return id==="auto_mode"?(raw==="true"?"自动":"手动"):(raw==="true"?"开启":"关闭");
    const n=Number(raw);if(!Number.isInteger(n))return raw;
    const notches={multivalve:["紧急","常用制动","手柄插入","保压","运转","缓解"],singlevalve:["单独紧急","制动","保压","运转 / 插入","缓解"]};
    if(notches[id]?.[n])return `${notches[id][n]}（${n}）`;
    if(id==="keyed_reverser")return n<0?"后退":n>0?"前进":"中立";
    if(id==="m_brake_controller")return n===0?"紧急":n===8?"运转":`制动 ${8-n} 档`;
    if(["m_throttle_controller","throttle","electric_controller"].includes(id))return `牵引 ${n} 档`;
    return raw;
  }
  function recordingList(){
    const box=el("opRecordings");if(!box)return;
    const rows=model.snapshot?.recordings||[];
    box.innerHTML=[...rows].reverse().map(r=>`<div class="station-config-row"><div><b>${esc(r.name)}</b><br>${r.status==="RECORDING"?"录制中":"已保存"} · ${distanceText(r.meters)} · ${r.eventCount} 项记录${r.hasGap?" · 存在定位缺口":""}<div class="action-row"><button class="secondary" data-recording="${attr(r.id)}">查看</button>${r.routeId?`<button class="secondary" data-recording-route="${attr(r.routeId)}">打开草稿</button>`:""}${r.status==="RECORDING"?`<button data-finish-recording="${attr(r.id)}">结束并保存</button>`:`<button class="danger" data-remove-recording="${attr(r.id)}">删除录制</button>`}</div></div></div>`).join("")||'<div class="list-empty">暂无录制。给总控制器 record 通道接入开关即可开始。</div>';
    for(const r of rows)if(r.status!=="RECORDING"&&!r.routeId&&r.pointCount>=2){const row=box.querySelector(`[data-recording="${CSS.escape(r.id)}"]`)?.parentElement;if(row){const button=document.createElement("button");button.className="secondary";button.dataset.finishRecording=r.id;button.textContent="重新生成草稿";row.append(button);}}
    box.querySelectorAll("[data-recording]").forEach(b=>b.onclick=()=>showRecording(b.dataset.recording,0));
    box.querySelectorAll("[data-recording-route]").forEach(b=>b.onclick=()=>load(b.dataset.recordingRoute));
    box.querySelectorAll("[data-finish-recording]").forEach(b=>b.onclick=async()=>{const r=await post("finish-recording",{id:b.dataset.finishRecording});if(r){model.snapshot=r;live();showRecording(b.dataset.finishRecording,0);}});
    box.querySelectorAll("[data-remove-recording]").forEach(b=>b.onclick=async()=>{if(!window.confirm("删除这份原始录制？已生成的时刻表草稿会保留。"))return;const r=await post("remove-recording",{id:b.dataset.removeRecording});if(r){model.snapshot=r;if(model.recording?.id===b.dataset.removeRecording){model.recording=null;model.recordingRequest++;recordingDetail();draw();}live();}});
    const latest=rows.find(r=>r.id===model.recording?.id);
    if(latest&&(latest.eventCount!==model.recording.eventCount||latest.meters!==model.recording.meters||latest.status!==model.recording.status))showRecording(latest.id,model.recording.page||0);
  }
  async function showRecording(id,page){
    const request=++model.recordingRequest;
    try{const r=await api(`/api/v1/operations/recordings/${encodeURIComponent(id)}?page=${page}`);if(request!==model.recordingRequest)return;model.recording=r;recordingDetail();draw();}
    catch(error){if(request===model.recordingRequest)notify(error.message,true);}
  }
  function recordingDetail(){
    const box=el("opRecordingDetail"),r=model.recording;if(!box)return;if(!r){box.replaceChildren();return;}
    el("opRecordingSection").open=true;
    const names={INITIAL:"初始状态",CONTROL:"操作",REMOVED:"元件移除",START:"开始",END:"结束",STOP:"停稳",DEPART:"起动",REVERSE:"换向",ATTACH:"连挂",DETACH:"解挂",COUPLING:"重联插座",HOSE:"BP 软管",GAP:"定位缺口"};
    box.innerHTML=`<div class="station-section-title"><b>${esc(r.name)}</b></div><div class="data-grid"><div class="data-row"><span>已确认实驶里程</span><b>${distanceText(r.meters)}</b></div><div class="data-row"><span>录制时长 / 运营时间</span><b>${Number(r.seconds).toFixed(1)}s / ${Number(r.operatingSeconds).toFixed(1)}s</b></div></div>
      <p class="list-empty">${esc(r.message||"正在记录实际轨道与操作")}${r.hasGap?"；缺口不计入里程，也不自动补线。":""}</p>
      ${(r.issues||[]).map(issue=>`<p class="list-empty">${esc(issue)}</p>`).join("")}
      <details><summary>录制作业点（${r.points?.length||0}）</summary>${(r.points||[]).map((p,i)=>`<div class="station-config-row"><span>${i+1}. ${esc(labels[p.action]||p.action)} · ${distanceText(p.meters)}<br>到 +${Number(p.arrival).toFixed(1)}s / 发 +${Number(p.departure).toFixed(1)}s</span></div>`).join("")}</details>
      <div class="station-section-title"><b>操作记录</b><span>${r.eventCount} 项 · ${r.page+1}/${r.pages} 页</span></div>
      <div class="action-row"><button class="secondary" data-recording-page="${r.page-1}" ${r.page===0?"disabled":""}>上一页</button><button class="secondary" data-recording-page="${r.page+1}" ${r.page+1>=r.pages?"disabled":""}>下一页</button></div>
      ${(r.events||[]).map(e=>{const type=e.after?.match(/^([^ =]+) = /)?.[1]||"";return `<div class="station-config-row"><div><b>${esc(names[e.kind]||e.kind)} · ${esc(e.name)}</b><br>+${Number(e.seconds).toFixed(2)}s · ${distanceText(e.meters)} · 运营 +${Number(e.operatingSeconds).toFixed(2)}s<br>${esc(recordedValue(e.before,type))} → ${esc(recordedValue(e.after,type))}</div></div>`;}).join("")}
      <p class="list-empty">地图黄色虚线为实录轨迹，绿色为当前编辑路径。修改草稿不会修改原始录制里程和操作记录。</p>`;
    box.querySelectorAll("[data-recording-page]").forEach(b=>b.onclick=()=>showRecording(r.id,Number(b.dataset.recordingPage)));
    permissions();
  }
  setInterval(refresh,2000);
  if(location.pathname === "/operations") setTimeout(()=>setMode("operations"),0);
  function overview() {
    let draft=model.draft;
    // Preview complete, valid edits as the operator types, before applying the point form.
    if(state.mode==="operations" && draft?.steps[model.index] && el("opArrival")?.checkValidity() && el("opLeave")?.checkValidity()){
      const current=draft.steps[model.index],arrival=readElapsed("opArrival"),departure=readElapsed("opLeave");
      if(arrival!==current.offsetSeconds||departure!==current.departureOffsetSeconds){
        const steps=draft.steps.slice();steps[model.index]={...current,offsetSeconds:arrival,departureOffsetSeconds:departure};draft={...draft,steps};
      }
    }
    return {snapshot:model.snapshot,draft,modified:model.dirty||draft!==model.draft};
  }
  function locate(route,index,field) {
    const current=model.draft?.id===route.id?model.draft:model.snapshot?.routes.find(r=>r.id===route.id);
    const a=route.steps[index],b=current?.steps[index];
    if(!a||!b||a.edgeId!==b.edgeId||a.fromNodeId!==b.fromNodeId||a.position!==b.position||a.stationId!==b.stationId||a.action!==b.action){
      notify("当前编辑版本的路径点已变化，请在时刻表中选择对应站点。",true);return false;
    }
    if(model.draft?.id!==route.id && model.dirty && !window.confirm("切换路径会丢弃当前未保存的修改，继续？"))return false;
    if(model.draft?.id!==route.id){model.dirty=false;model.draft=structuredClone(current);}
    model.index=index;model.tab="route";insertion=null;
    if(state.mode!=="operations")setMode("operations");else render();
    const input=el(field);input?.focus();input?.scrollIntoView({block:"nearest"});return true;
  }
  return {open,click,context,draw:drawRoute,refresh,controlPoints,overview,locate};
})();
