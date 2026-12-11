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
  const numberBox=group(details,"分线站号"), faceBox=group(details,"站台面");
  const numberRows=new Map(),faceRows=new Map(),refreshEnds=[];
  let trackTips=new Map(), loading=false;
  details.addEventListener("toggle",async()=>{
    if(!details.open||!entity?.id||loading)return;
    loading=true;
    try{
      const result=await api("/api/v1/station-signs/"+entity.id);
      trackTips=new Map(result.platformFaces.map(f=>[f.trackId,f.geometry.endCandidates]));
      refreshEnds.forEach(refresh=>refresh());
    }catch(error){notify(error.message,true);}
    finally{loading=false;}
  });
  function numberRow(id="",number=""){
    const row=group(numberBox,"站号");
    const line=field(row,"lineId","线路",id,lines),value=field(row,"number","站号",number);
    button(row,"移除站号",()=>{row.remove();numberRows.delete(row);});
    numberRows.set(row,()=>[line.value,value.value.trim()]);
  }
  function faceRow(face={}){
    const row=group(faceBox,"站台面");
    // getRandomValues is available on LAN HTTP as well as localhost.
    const bytes=crypto.getRandomValues(new Uint8Array(16));
    bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;
    const hex=Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
    const id=face.id||[hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join("-");
    const line=field(row,"lineId","所属线路",face.lineId,lines),track=field(row,"trackId","绑定股道",face.trackId,tracks);
    const read=texts(row,{label:"旅客番线",directionId:"运行方向 ID"},face,{label:"沿用股道名称"});
    const direction=texts(row,{local:"方向名",zh:"方向名（简中）",ja:"方向名（日文）",en:"方向名（英文）"},face.direction);
    const toward=field(row,"towardEnd","列车驶向哪端",face.towardEnd,[["A","A 端"],["B","B 端"]]);
    const terminus=field(row,"terminusId","固定方向终点",face.terminusId,stations);
    const endA=field(row,"endA","A 端轨道位置",face.endA,[]),a=field(row,"neighborA","A 端相邻客站",face.neighborA,stations);
    const endB=field(row,"endB","B 端轨道位置",face.endB,[]),b=field(row,"neighborB","B 端相邻客站",face.neighborB,stations);
    const refresh=()=>{
      const options=(trackTips.get(track.value)||[]).map(t=>[t.key,"X "+t.position.x.toFixed(1)+" / Z "+t.position.z.toFixed(1)+" / Y "+t.position.y.toFixed(1)]);
      fill(endA,options,endA.value);fill(endB,options,endB.value);
      if(options.length===2){
        endA.options[0].text="自动配对";endB.options[0].text="自动配对";
      }
    };
    refreshEnds.push(refresh);refresh();
    track.onchange=()=>{endA.value="";endB.value="";refresh();};
    button(row,"移除站台面",()=>{row.remove();faceRows.delete(row);});
    faceRows.set(row,()=>({id,lineId:line.value||null,trackId:track.value||null,...read(),direction:direction(),
      towardEnd:toward.value||null,terminusId:terminus.value||null,neighborA:a.value||null,neighborB:b.value||null,
      endA:endA.value||null,endB:endB.value||null}));
  }
  for(const [id,number] of Object.entries(original?.numbers||{}))numberRow(id,number);
  for(const face of original?.faces||[])faceRow(face);
  button(numberBox,"添加线路站号",()=>numberRow());
  button(faceBox,"添加站台面",()=>faceRow());
  return ()=>{
    if(!dirty)return {};
    const numbers={};
    for(const read of numberRows.values()){
      const [line,value]=read();
      if(!value)continue;
      if(!line||Object.hasOwn(numbers,line))throw new Error("每个站号请选择不同的线路");
      numbers[line]=value;
    }
    return patch({names:names(),numbers,faces:[...faceRows.values()].map(read=>read())});
  };
}
