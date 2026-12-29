"use strict";

// Both editors submit their optional fields through the enclosing station/line form.
function passengerEditor(form, entity, stationMode) {
  const original = entity?.passenger || null;
  const details = document.createElement("details");
  details.className = "station-panel";
  const summary = document.createElement("summary");
  summary.textContent = stationMode ? "旅客标牌 · 站名、站号与站台面" : "旅客标牌 · 线路名与代号";
  details.append(summary);
  form.insertBefore(details, form.querySelector(".action-row"));
  let dirty = false;
  details.addEventListener("input", () => dirty = true);
  details.addEventListener("change", () => dirty = true);
  function field(parent, key, label, value, options, placeholder = "") {
    const row = document.createElement("label");
    row.className = "field";
    row.textContent = label;
    const input = document.createElement(options ? "select" : "input");
    input.dataset.signField = key;
    if (options) fill(input, options, value);
    else { input.value = value || ""; input.maxLength = 256; input.placeholder = placeholder; }
    row.append(input); parent.append(row); return input;
  }
  function fill(input, options, value) {
    input.replaceChildren(new Option("未指定", ""), ...options.map(([id,name])=>new Option(name,id)));
    if (value && !options.some(([id])=>id===value)) input.add(new Option("已保存 · "+value,value));
    input.value = value || "";
  }
  function texts(parent, labels, saved, fallback = {}) {
    const controls = Object.entries(labels).map(([key,label])=>[key,field(parent,key,label,saved?.[key],null,fallback[key])]);
    return () => Object.fromEntries(controls.map(([key,control])=>[key,control.value.trim() || null]));
  }
  function button(parent, label, action) {
    const b = document.createElement("button"); b.type="button";b.className="secondary";b.textContent=label;
    b.onclick=()=>{action();dirty=true;};parent.append(b);
  }
  function group(parent,label) {
    const box=document.createElement("fieldset"), legend=document.createElement("legend");
    legend.textContent=label;box.append(legend);parent.append(box);return box;
  }
  function patch(value) { return dirty?{passenger:value,previousPassenger:original}:{}; }
  if(!stationMode){
    const read=texts(details,{zh:"中文线路名",ja:"日文线路名",en:"英文线路名",code:"线路代号"},original,{zh:"沿用线路名称"});
    return ()=>patch(read());
  }
  const names=texts(details,{local:"公开站名（本地文）",zh:"简体中文",kana:"日文读音",latin:"拉丁字母"},original?.names,{local:"沿用站点名称"});
  const choices=items=>(items||[]).map(v=>[v.id,v.name+" · "+v.id.slice(0,8)]);
  const lines=choices(state.live.lines), tracks=choices(entity?.tracks), stations=choices(state.live.stations);
  const numberBox=group(details,"分线站号");
  const numberRows=new Map();
  let faces=structuredClone(original?.faces||[]);
  const trackInfo=new Map();
  let snapshots;
  async function geometry(){
    if (!entity?.id) return;
    if (!snapshots) snapshots=api("/api/v1/station-signs/"+entity.id).then(result=>{
      for(const face of result.platformFaces) {
        if(!trackInfo.has(face.trackId)) trackInfo.set(face.trackId,{geometry:face.geometry,lines:new Set()});
        if(face.lineId)trackInfo.get(face.trackId).lines.add(face.lineId);
      }
    }).catch(error=>{snapshots=null;notify(error.message,true);});
    await snapshots;
  }
  details.addEventListener("toggle",()=>{if(details.open)geometry();});
  function numberRow(id="",number=""){
    const row=group(numberBox,"站号");
    const line=field(row,"lineId","线路",id,lines),value=field(row,"number","站号",number);
    button(row,"移除站号",()=>{row.remove();numberRows.delete(row);});
    numberRows.set(row,()=>[line.value,value.value.trim()]);
  }
  for(const [id,number] of Object.entries(original?.numbers||{}))numberRow(id,number);
  button(numberBox,"添加线路站号",()=>numberRow());
  const launch=document.createElement("button");
  launch.className="secondary sign-launch";
  launch.type="button";
  const count=()=>launch.textContent="站台联动图 · "+tracks.length+" 条股道 / "+faces.length+" 个站台面";
  count();
  details.append(launch);
  launch.onclick=async()=>{
    await geometry();
    if(!form.isConnected)return;
    const dialog=document.createElement("dialog");
    dialog.className="sign-workspace";
    dialog.innerHTML=`<header><div><small>旅客标牌 / 站台联动图</small><h2></h2></div>
        <button type="button" class="secondary" data-close>取消</button><button type="button" data-save>保存车站</button></header>
      <section class="sign-layout"><div class="sign-map"><div class="sign-tools"></div>
      <div class="sign-tracks"></div><div class="sign-actions"></div><p role="status"></p></div>
      <div class="sign-edit"></div></section>`;
    form.append(dialog);
    const find=selector=>dialog.querySelector(selector);
    const zones=new Map((state.live.stations||[]).map(s=>[s.id,s]));
    const trackList=entity?.tracks||[];
    const byTrack=id=>trackList.find(t=>t.id===id);
    const zoneName=id=>zones.get(id)?.passenger?.names?.local||zones.get(id)?.name||(id?"失效 · "+id.slice(0,8):"未指定");
    const lineName=id=>state.live.lines.find(l=>l.id===id)?.name||"未指定线路";
    const draft=structuredClone(faces);
    const selected=new Set();
    const tools=find(".sign-tools"),map=find(".sign-tracks"),edit=find(".sign-edit");
    find("h2").textContent=entity?.name||"新站点";
    const preferred=draft[0]?.lineId||[...trackInfo.values()].find(v=>v.lines.size===1)?.lines.values().next().value;
    const line=field(tools,"scopeLine","当前线路",preferred,lines);
    let current=draft[0]||null;
    const label=document.createElement("span");
    tools.append(label);
    const tips=id=>trackInfo.get(id)?.geometry?.endCandidates||[];
    const sideName=tip=>{
      if(!tip?.outward)return "待核对";
      const angle=Math.atan2(tip.outward.z,tip.outward.x);
      return ["东","东南","南","西南","西","西北","北","东北"][(Math.round(angle*4/Math.PI)+8)%8];
    };
    function tipAt(f,end){
      const all=tips(f.trackId);
      if(f["end"+end])return all.find(t=>t.key===f["end"+end]);
      if(!trackInfo.get(f.trackId)?.geometry?.simple||all.length!==2)return;
      const other=f[end==="A"?"endB":"endA"];
      return other?all.find(t=>t.key!==other):all[end==="A"?0:1];
    }
    function align(source,target){
      const a=tipAt(source,"A")?.outward,b=tipAt(target,"A")?.outward;
      if(!a||!b||!tipAt(source,"B")||!tipAt(target,"B"))return null;
      const dot=a.x*b.x+a.z*b.z;
      return Math.abs(dot)<.7?null:dot<0;
    }
    function add(trackId,lineId){
      const bytes=crypto.getRandomValues(new Uint8Array(16));
      bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;
      const hex=Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
      const id=[hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join("-");
      const face={id,lineId:lineId||null,trackId:trackId||null};
      const number=byTrack(trackId)?.name.match(/(\d+)\s*(?:道|股道|番線|番线)$/);
      if(number)face.label=number[1];
      draft.push(face);
      return face;
    }
    const invert=side=>side==="A"?"B":side==="B"?"A":null;
    function reuse(source,target){
      const reverse=align(source,target);
      if(reverse===null)return false;
      target.towardEnd=reverse?invert(source.towardEnd):source.towardEnd;
      target.neighborA=source[reverse?"neighborB":"neighborA"];
      target.neighborB=source[reverse?"neighborA":"neighborB"];
      target.terminusId=source.terminusId;
      target.directionId=source.directionId;
      target.direction=structuredClone(source.direction);
      return true;
    }
    function showMap(){
      map.replaceChildren();
      label.textContent=selected.size?"已选 "+selected.size+" 条":"勾选股道可批量配置";
      const rows=trackList.map(t=>[t.id,t.name]);
      for(const f of draft)if(!byTrack(f.trackId)&&!rows.some(([id])=>id===f.trackId))
        rows.push([f.trackId,"待绑定股道"]);
      for(const [id,name] of rows){
        const matching=draft.filter(f=>f.trackId===id&&(!line.value||line.value===f.lineId));
        for(const face of matching.length?matching:[null]){
          const row=document.createElement("div");
          row.className="sign-track";
          const check=document.createElement("input");
          check.type="checkbox";check.checked=selected.has(id);check.disabled=!id;
          check.setAttribute("aria-label","选取"+name);
          check.onchange=()=>{if(check.checked)selected.add(id);else selected.delete(id);showMap();};
          const btn=document.createElement("button");
          btn.type="button";btn.dataset.track=id||"";
          btn.classList.toggle("selected",!!face&&face===current);
          const toward=face?.towardEnd;
          const arrow=toward==="A"?"◀":toward==="B"?"▶":"◇";
          const ends=side=>face?zoneName(face["neighbor"+side]):"";
          btn.innerHTML=`<span>${escapeHtml(name)}<small>${escapeHtml(face?.label||(!face?"＋ 新建":lineName(face.lineId)))}</small></span>
            <span>${escapeHtml(ends("A"))}</span><i>${arrow}</i><span>${escapeHtml(ends("B"))}</span>`;
          btn.onclick=()=>{
            const choices=trackInfo.get(id)?.lines;
            current=face||add(id,line.value||(choices?.size===1?[...choices][0]:null));
            show();
          };
          row.append(check,btn);map.append(row);
        }
      }
    }
    function show(){
      showMap();
      edit.replaceChildren();
      const face=current;
      if(!face){edit.textContent="点击左侧股道新建站台面，或选择已有站台面。";return;}
      const board=document.createElement("div");
      board.className="sign-board";
      edit.append(board);
      const grid=document.createElement("div");
      grid.className="sign-grid";
      edit.append(grid);
      function preview(){
        const saved=names(), route=state.live.lines.find(l=>l.id===face.lineId);
        board.style.setProperty("--route",/^#[a-f0-9]{6}$/i.test(route?.color)?route.color:"#56badb");
        const local=saved.local||entity.name;
        const terminus=face.terminusId?zoneName(face.terminusId):"";
        const arrow=face.towardEnd==="A"?"←":face.towardEnd==="B"?"→":"";
        const title=face.label||byTrack(face.trackId)?.name||"";
        const number=[...numberRows.values()].map(read=>read()).find(([id])=>id===face.lineId)?.[1];
        board.innerHTML=`<div><span>${escapeHtml(route?.passenger?.zh||route?.name||"")}</span><b>${escapeHtml(title)}</b></div>
          <strong>${escapeHtml([number,local].filter(Boolean).join(" "))}</strong><small>${escapeHtml([saved.kana,saved.latin].filter(Boolean).join(" · "))}</small>
          <div class="sign-band"><span>${escapeHtml(zoneName(face.neighborA))}</span><b>${arrow}</b><span>${escapeHtml(zoneName(face.neighborB))}</span></div>
          <div>${escapeHtml([face.direction?.local,terminus].filter(Boolean).join(" · "))}</div>`;
      }
      function bind(parent,target,key,title,options,hint){
        const node=field(parent,key,title,target[key],options,hint);
        node.oninput=()=>{
          const changed=target[key]!==node.value;
          target[key]=node.value.trim()||null;
          if(changed && key==="trackId"){face.endA=face.endB=null;show();return;}
          if(key==="lineId")line.value=node.value;
          if(changed && (key==="endA"||key==="endB")){
            const other=key==="endA"?"endB":"endA";
            if(target[other]===target[key])target[other]=null;
            show();return;
          }
          preview();showMap();
        };
        return node;
      }
      bind(grid,face,"lineId","所属线路",lines);
      bind(grid,face,"trackId","绑定股道",tracks);
      bind(grid,face,"label","旅客番线",null,"沿用股道名");
      bind(grid,face,"directionId","运行方向 ID");
      for(const end of ["A","B"]){
        const tip=tipAt(face,end);
        bind(grid,face,"neighbor"+end,end+" 端邻站 · "+sideName(tip),stations);
      }
      bind(grid,face,"towardEnd","列车驶向",[["A","← A 端"],["B","B 端 →"]]);
      bind(grid,face,"terminusId","固定终点",stations);
      const toolbar=document.createElement("div");
      toolbar.className="sign-buttons";
      edit.append(toolbar);
      const action=(parent,title,fn)=>{
        const b=document.createElement("button");
        b.type="button";b.className="secondary";b.textContent=title;b.onclick=fn;parent.append(b);
      };
      action(toolbar,"换向",()=>{face.towardEnd=invert(face.towardEnd)||"B";show();});
      action(toolbar,"交换邻站",()=>{[face.neighborA,face.neighborB]=[face.neighborB,face.neighborA];show();});
      action(toolbar,"移除此面",()=>{draft.splice(draft.indexOf(face),1);current=draft.find(f=>!line.value||f.lineId===line.value);show();});
      face.direction??={};
      const more=document.createElement("details");
      more.innerHTML="<summary>方向译名与精确端点</summary>";
      const fine=document.createElement("div");
      fine.className="sign-grid";more.append(fine);edit.append(more);
      bind(grid,face.direction,"local","方向名");
      bind(grid,face.direction,"en","方向名（英文）");
      bind(fine,face.direction,"zh","方向名（简中）");
      bind(fine,face.direction,"ja","方向名（日文）");
      const options=tips(face.trackId).map((t,i)=>[t.key,`${sideName(t)} · ${i+1}   X ${t.position.x.toFixed(1)} / Z ${t.position.z.toFixed(1)} / Y ${t.position.y.toFixed(1)}`]);
      for(const side of ["A","B"]){
        const node=bind(fine,face,"end"+side,side+" 端轨道位置",options);
        if(trackInfo.get(face.trackId)?.geometry?.simple)node.options[0].text="自动配对";
      }
      more.open=options.length>2 || (!!face.endA&&!tipAt(face,"A")) || (!!face.endB&&!tipAt(face,"B"));
      const templates=draft.filter(other=>other!==face&&other.lineId===face.lineId);
      if(templates.length){
        const source=field(edit,"template","沿用同线方向与邻站","",templates.map(f=>[f.id,
          [byTrack(f.trackId)?.name,f.direction?.local,zoneName(f.neighborA),zoneName(f.neighborB),f.id.slice(0,6)].join(" · ")]));
        source.onchange=()=>{
          const other=templates.find(f=>f.id===source.value);
          if(!other)return;
          if(reuse(other,face)){show();find("[role=status]").textContent="已按实际端向配对，番线与端点保留。";}
          else find("[role=status]").textContent="两端关系不明确，请先指定端点，或手动填写。";
        };
      }
      preview();
    }
    line.onchange=()=>{current=draft.find(f=>!line.value||f.lineId===line.value);selected.clear();show();};
    const actions=find(".sign-actions");
    const action=(title,fn)=>{
      const b=document.createElement("button");
      b.type="button";b.className="secondary";b.textContent=title;b.onclick=fn;actions.append(b);
    };
    action("新增站台面",()=>{current=add(current?.trackId||tracks[0]?.[0],line.value);show();});
    action("批量新增同线站台面",()=>{
      if(!current?.lineId||!selected.size){find("[role=status]").textContent="请选择已设线路的站台面，并勾选目标股道。";return;}
      let added=0;
      for(const id of selected){
        if(draft.some(f=>f.lineId===current.lineId&&f.trackId===id))continue;
        const next=add(id,current.lineId);
        if(reuse(current,next))added++;else draft.pop();
      }
      find("[role=status]").textContent=`新增 ${added} 面，跳过 ${selected.size-added} 条已配置或端向不明确的股道。`;
      selected.clear();showMap();
    });
    find("[data-close]").onclick=()=>dialog.close();
    find("[data-save]").onclick=()=>{
      if(draft.some(f=>f.endA&&f.endA===f.endB)){find("[role=status]").textContent="A、B 端不能相同。";return;}
      faces=draft;dirty=true;count();dialog.close();form.requestSubmit();
    };
    dialog.onclose=()=>dialog.remove();
    show();
    dialog.showModal();
  };
  return ()=>{
    if(!dirty)return {};
    const numbers={};
    for(const read of numberRows.values()){
      const [line,value]=read();
      if(!value)continue;
      if(!line||Object.hasOwn(numbers,line))throw new Error("每个站号请选择不同的线路");
      numbers[line]=value;
    }
    return patch({names:names(),numbers,faces});
  };
}
