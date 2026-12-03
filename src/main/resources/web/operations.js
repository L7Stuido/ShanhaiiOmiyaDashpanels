"use strict";
const $ = id => document.getElementById(id);
const labels = {ORIGIN:"始发", STOP:"经停", REVERSE:"换向", DETACH:"本务解挂", ATTACH:"本务连挂", TERMINATE:"终到", LOOP:"循环"};
let state = null, routeId = "", token = localStorage.getItem("omiyasignals.token") || "", busy = false;
function notice(message, error = false) { $("message").textContent = message; $("message").style.color = error ? "#efb1a9" : "#68dbb4"; }
async function api(path = "", body) {
  const res = await fetch("/api/v1/operations" + path, {method:body ? "POST" : "GET", headers:{Authorization:"Bearer " + token, "Content-Type":"application/json"}, ...(body ? {body:JSON.stringify(body)} : {})});
  if (res.status === 401) { if (!$("auth").open) $("auth").showModal(); throw new Error("请输入现有信号调度访问令牌"); }
  const json = await res.json(); if (!res.ok) throw new Error(json.message || json.error || "保存失败"); return json;
}
function time(seconds) { seconds = Math.floor(seconds % 86400); return [Math.floor(seconds/3600),Math.floor(seconds/60)%60,seconds%60].map(n=>String(n).padStart(2,"0")).join(":"); }
function element(tag, text, className) { const el = document.createElement(tag); if (text !== undefined) el.textContent = text; if(className) el.className=className; return el; }
function selectors() {
  const selected = $("serviceRoute").value;
  $("routes").replaceChildren(new Option("新建路径", "")); $("serviceRoute").replaceChildren();
  for (const route of state.routes) { $("routes").add(new Option(route.name, route.id)); $("serviceRoute").add(new Option(route.name, route.id)); }
  $("routes").value = routeId;
  if (state.routes.some(r=>r.id===selected)) $("serviceRoute").value=selected;
}
function render() {
  $("clock").textContent = time(state.seconds); $("day").textContent = `第 ${Math.floor(state.seconds/86400)+1} 运营日${state.paused ? " · 已暂停" : ""}`;
  $("services").replaceChildren();
  for (const s of state.services) {
    const article = element("article"), info = element("div"), remove = element("button", "移除");
    info.append(element("b", `${s.trainNumber} · ${time(s.departureSecond)}`), element("small", `${state.routes.find(r=>r.id===s.route)?.name || "未知路径"} · ${s.daily?"每日":"单次"} · 第 ${s.effectiveDay+1} 日起`));
    remove.onclick=()=>mutate("/remove-service", {id:s.id}, "班次已移除；已有运行记录保留"); article.append(info,remove); $("services").append(article);
  }
  if (!state.services.length) $("services").append(element("p", "尚未添加班次", "hint"));
  $("runs").replaceChildren();
  for (const run of [...state.runs].reverse()) {
    const article = element("article"), info = element("div"), step=run.route.steps[run.step];
    const status = {WAITING_TIME:"等待时间节点",WAITING_ADAPTER:"等待车辆执行器接入",COMPLETE:"已完成"}[run.state] || run.state;
    info.append(element("b", `${run.trainNumber} · ${run.route.name} · v${run.route.revision}`), element("small", `${run.id} · 第 ${run.step+1} 项 ${labels[step.action]} ${step.station}`));
    article.append(info,element("span", status, "tag")); $("runs").append(article);
  }
  if (!state.runs.length) $("runs").append(element("p", "到达发车时间后生成运行记录", "hint"));
}
function addStep(step={action:"STOP",station:"",offsetSeconds:300,loopTo:0}) {
  const row = element("tr"), action = element("select"), station = element("input"), offset = element("input"), loop = element("input"), remove = element("button", "×");
  for(const [value,label] of Object.entries(labels)) action.add(new Option(label,value)); action.value=step.action; action.ariaLabel="作业类型";
  station.value=step.station; station.maxLength=128; station.setAttribute("list","stations"); station.ariaLabel="站点或位置";
  offset.type="number"; offset.min=0; offset.max=604800; offset.step=1; offset.required=true; offset.value=step.offsetSeconds; offset.ariaLabel="累计秒";
  loop.type="number"; loop.min=1; loop.max=128; loop.value=step.loopTo+1; loop.ariaLabel="循环回到项"; loop.disabled=action.value!=="LOOP";
  action.onchange=()=>loop.disabled=action.value!=="LOOP"; remove.type="button"; remove.ariaLabel="删除步骤"; remove.onclick=()=>row.remove();
  for(const el of [action,station,offset,loop,remove]) { const td=element("td"); td.append(el); row.append(td); }
  $("steps").append(row);
}
function editRoute(id) {
  routeId=id; const route=state?.routes.find(r=>r.id===id); $("routes").value=id;
  $("routeName").value=route?.name||""; $("revision").textContent=route?`当前版本 ${route.revision}`:"未保存"; $("steps").replaceChildren();
  (route?.steps || [{action:"ORIGIN",station:"",offsetSeconds:0,loopTo:0},{action:"TERMINATE",station:"",offsetSeconds:1800,loopTo:0}]).forEach(addStep);
}
async function mutate(path, body, success) {
  if(busy) return; busy=true;
  try { state=await api(path,body); selectors(); render(); notice(success); return true; }
  catch(error){notice(error.message,true);return false;} finally{busy=false;}
}
$("routeForm").onsubmit=async event=>{
  event.preventDefault(); const name=$("routeName").value, steps=[...$("steps").rows].map(row=>{const fields=row.querySelectorAll("select,input");return {action:fields[0].value,station:fields[1].value,offsetSeconds:Number(fields[2].value),loopTo:Number(fields[3].value)-1};});
  const old = new Set(state?.routes.map(r=>r.id));
  if(await mutate("/routes",{id:routeId,expectedRevision:state?.routes.find(r=>r.id===routeId)?.revision,name,steps},"路径已保存；既有运行记录保持原版本")) editRoute(routeId || state.routes.find(r=>!old.has(r.id))?.id || "");
};
$("serviceForm").onsubmit=event=>{event.preventDefault(); const parts=$("departure").value.split(":").map(Number); mutate("/services",{route:$("serviceRoute").value,trainNumber:$("trainNumber").value,departureSecond:parts[0]*3600+parts[1]*60+(parts[2]||0),daily:$("daily").checked},"排班已保存");};
$("clockForm").onsubmit=event=>{event.preventDefault();mutate("/clock",{realSecondsPerDay:Number($("dayLength").value),paused:$("paused").checked},"运营时钟已更新");};
$("routes").onchange=()=>editRoute($("routes").value); $("newRoute").onclick=()=>editRoute(""); $("addStep").onclick=()=>addStep();
$("authForm").onsubmit=async event=>{event.preventDefault();token=$("token").value.trim();try{state=await api();localStorage.setItem("omiyasignals.token",token);$("auth").close();initialize();notice("已连接");}catch(error){notice(error.message,true);}};
function initialize(){selectors();render();$("dayLength").value=state.realSecondsPerDay;$("paused").checked=state.paused;editRoute(routeId);}
async function refresh(){if(busy||$("auth").open)return;try{const first=!state;state=await api();if(first)initialize();else render();}catch(error){notice(error.message,true);}}
editRoute(""); refresh(); setInterval(refresh,2000);
