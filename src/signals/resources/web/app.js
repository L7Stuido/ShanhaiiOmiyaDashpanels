"use strict";

const canvas = document.getElementById("railMap");
const ctx = canvas.getContext("2d");
const shell = document.getElementById("mapShell");
const inspector = document.getElementById("inspector");
const railPanel = document.getElementById("railPanel");
const authDialog = document.getElementById("authDialog");
const tokenInput = document.getElementById("tokenInput");
const authError = document.getElementById("authError");
const toast = document.getElementById("toast");
const accessButton = document.getElementById("accessButton");
const webRole = document.getElementById("webRole");
const stationSchematic = document.getElementById("stationSchematic");
const schematicCanvas = document.getElementById("schematicCanvas");
const schematicCtx = schematicCanvas.getContext("2d");

// Label geometry stays in CSS pixels at every map zoom and device pixel ratio.
const mapLabels = [], mapLabelObstacles = [];
let yardLabelBoxes = [];

function paintMapLabels(context, labels, width, height, reserved = []) {
  const pad = 3, gap = 4;
  const clamp = (value,min,max) => Math.max(min,Math.min(max,value));
  const overlaps = (a,b) => a.x < b.x+b.w+gap && a.x+a.w+gap > b.x &&
    a.y < b.y+b.h+gap && a.y+a.h+gap > b.y;
  const boxes = [];
  context.save();
  const contentWidth = Math.max(1,width-2*pad-6);
  for (const label of labels) {
    const {anchor,text,font} = label;
    if (!text || anchor.x<0 || anchor.y<0 || anchor.x>width || anchor.y>height) continue;
    context.font = font;
    const lines = [];
    let line = text;
    if (context.measureText(text).width > contentWidth) {
      line = "";
      for (const ch of text) {
        if (line && context.measureText(line+ch).width > contentWidth) {lines.push(line);line = "";}
        line += ch;
      }
    }
    lines.push(line);
    const w = Math.ceil(Math.max(...lines.map(s=>context.measureText(s).width)))+6, h = 15*lines.length;
    const x = clamp(anchor.x+(label.dx??0)-(label.center?w/2:3),pad,width-pad-w);
    const y = clamp(anchor.y+(label.dy??0)-h+2,pad,height-pad-h);
    if (w+2*pad<=width && h+2*pad<=height) boxes.push({label,lines,w,h,x,y});
  }
  boxes.sort((a,b)=>a.x-b.x || a.y-b.y || a.label.text.localeCompare(b.label.text));
  for (let i=0;i<boxes.length;i++) {
    const a=boxes[i];
    if (reserved.some(r=>overlaps(a,r))) a.crowded=true;
    for (let j=i+1;j<boxes.length && boxes[j].x<a.x+a.w+gap;j++) {
      if (overlaps(a,boxes[j])) a.crowded=boxes[j].crowded=true;
    }
  }
  const placed=boxes.filter(b=>!b.crowded);
  const crowded=boxes.filter(b=>b.crowded).sort((a,b)=>
    a.label.anchor.y-b.label.anchor.y || a.label.anchor.x-b.label.anchor.x || a.label.text.localeCompare(b.label.text));
  const occupied=[...reserved,...placed];
  // Keep shifted text clear of the symbols to which neighbouring arrows point.
  for (const {label:{anchor}} of boxes) occupied.push({x:anchor.x-2,y:anchor.y-2,w:4,h:4});
  for (const box of crowded) {
    const {anchor} = box.label, targetY=anchor.y-16-box.h;
    let best=null;
    function tryColumn(rawX) {
      const x=clamp(rawX,pad,width-pad-box.w);
      const blockers=occupied.filter(b=>b.x<x+box.w+gap && b.x+b.w+gap>x).sort((a,b)=>a.y-b.y);
      let low=pad;
      const consider=high=>{
        if (low>high) return;
        const y=clamp(targetY,low,high);
        const edge=x+box.w/2<anchor.x?x+box.w:x;
        const cost=Math.hypot(edge-anchor.x,y+box.h-anchor.y)+Math.abs(y-targetY)*.22;
        if (!best || cost<best.cost) best={x,y,cost};
      };
      for (const other of blockers) {
        consider(Math.min(height-pad-box.h,other.y-gap-box.h));
        low=Math.max(low,other.y+other.h+gap);
      }
      consider(height-pad-box.h);
    }
    tryColumn(anchor.x-19-box.w);
    tryColumn(anchor.x+19);
    if (!best) {
      tryColumn(pad);tryColumn(width-pad-box.w);
      for (const b of occupied) { tryColumn(b.x+b.w+gap);tryColumn(b.x-gap-box.w); }
    }
    if (best) {
      box.x=best.x;box.y=best.y;
      occupied.push(box);placed.push(box);
    }
  }
  context.lineJoin="round";context.lineCap="round";context.setLineDash([]);
  for (const b of placed) {
    if (!b.crowded) continue;
    const left=b.x+b.w/2<b.label.anchor.x;
    drawLabelLeader(context,b.label.anchor,left?b.x+b.w:b.x,left?b.x:b.x+b.w,b.y+b.h,b.label.color);
  }
  context.textAlign="left";context.textBaseline="middle";context.lineWidth=1;
  for (const b of placed) {
    const l=b.label;
    if (b.crowded || l.background) {
      context.fillStyle=l.background||"#0b151c";context.fillRect(b.x,b.y,b.w,b.h);
    }
    if (l.border) {context.strokeStyle=l.border;context.strokeRect(b.x,b.y,b.w,b.h);}
    context.fillStyle=l.color;context.font=l.font;
    b.lines.forEach((line,i)=>context.fillText(line,b.x+3,b.y+7.5+i*15));
  }
  context.restore();
  return placed;
}

function drawLabelLeader(context,anchor,elbowX,endX,y,color) {
  const dx=elbowX-anchor.x,dy=y-anchor.y,len=Math.hypot(dx,dy);
  if (!len) return;
  const ux=dx/len,uy=dy/len;
  context.beginPath();
  context.moveTo(endX,y);context.lineTo(elbowX,y);context.lineTo(anchor.x,anchor.y);
  context.moveTo(anchor.x+5*ux+2.5*uy,anchor.y+5*uy-2.5*ux);context.lineTo(anchor.x,anchor.y);
  context.lineTo(anchor.x+5*ux-2.5*uy,anchor.y+5*uy+2.5*ux);
  context.strokeStyle="#081118";context.lineWidth=3.2;context.stroke();
  context.strokeStyle=color;context.lineWidth=1.25;context.stroke();
}

function queueMapLabel(text,anchor,dx,dy,extra={}) {
  mapLabels.push({text,anchor,dx,dy,color:ctx.fillStyle,font:ctx.font,...extra});
}

const state = {
  token: "",
  session: { name: "", role: "visitor", admin: false, readOnly: true },
  access: null,
  topology: null,
    live: { sections: [], signalSections: [], emergencyStops: [], trains: [], players: [], stations: [], lines: [], switches: {}, activeStationRoutes: [], timetable: [], logs: [], counts: {} },
  sectionById: new Map(),
  segmentsByEdge: new Map(),
  nodeById: new Map(),
  signalDraft: null,
  signalPicker: null,
  activeEmergencyIds: new Set(),
  mode: "inspect",
  selected: null,
  selectedLineEdges: new Set(),
  lineEndpoints: new Set(),
  collapsedGroups: { trains: new Set(), stations: new Set(), signals: new Set() },
  view: { x: 0, y: 0, scale: 1 },
  pointer: null,
  drag: null,
  selection: null,
  stationPolygonDraft: [],
  stationPolygonTarget: null,
  stationEdgeAssignment: null,
  stationRouteApproach: null,
  connected: false,
  transport: new URLSearchParams(location.search).get("game") === "1" ? "game" : "http",
  fitted: false,
  topologyLoading: false,
  lastSessionCheck: 0,
};

const modeNames = {
  inspect: "地图查看",
  section: "选择信号区间",
  signal: "配置行车信号",
  switch: "选择道岔节点",
  station: "多边形车站选区",
  line: "点击两个或更多端点，再点一次可取消",
  access: "管理 WebUI 权限",
  operations: "点击起点和后续目标自动寻路 · 右键路径点编辑作业与时间",
};

const protectedModes = new Set(["section", "signal", "switch", "station", "line", "access"]);

function initialToken() {
  const params = new URLSearchParams(location.search);
  const queryToken = params.get("token");
  const hash = new URLSearchParams(location.hash.replace(/^#/, ""));
  const hashToken = hash.get("token");
  if (hashToken) {
    localStorage.setItem("omiyasignals.token", hashToken);
    history.replaceState(null, "", location.pathname + location.search);
    return hashToken;
  }
  if (queryToken) {
    localStorage.setItem("omiyasignals.token", queryToken);
    history.replaceState(null, "", location.pathname);
    return queryToken;
  }
  return localStorage.getItem("omiyasignals.token") || "";
}

async function api(path, options = {}) {
  const headers = new Headers(options.headers || {});
  headers.set("Authorization", `Bearer ${state.token}`);
  if (options.body) headers.set("Content-Type", "application/json");
  const response = await fetch(path, { ...options, headers, cache: "no-store" });
  const transport = response.headers.get("X-Omiya-Transport");
  if (transport === "game" || transport === "http-backup") state.transport = transport;
  if (response.status === 401) {
    setConnection(false);
    authError.textContent = "令牌无效";
    if (!authDialog.open) authDialog.showModal();
    throw new Error("认证失败");
  }
  const body = await response.json().catch(() => { throw new Error("调度响应不完整，请刷新状态"); });
  if (!response.ok) throw Object.assign(new Error(body.message || `HTTP ${response.status}`), {status:response.status});
  return body;
}

async function bootstrap() {
  state.token = initialToken();
  if (!state.token) {
    authDialog.showModal();
    return;
  }
  if (state.transport === "game") {
    try {
      const session = await api("/bridge/session");
      if (session.backup) {
        const button = document.getElementById("httpBackup");
        button.hidden = false;
        button.onclick = () => location.assign(session.backup);
      }
    } catch (error) { notify(error.message, true); }
  }
  await connect();
}

async function connect() {
  try {
    await api("/api/v1/health");
    setConnection(true);
    if (authDialog.open) authDialog.close();
    authError.textContent = "";
    await Promise.all([loadTopology(), loadSession(), loadState()]);
    beginPolling();
  } catch (error) {
    if (!authDialog.open) authDialog.showModal();
  }
}

async function loadSession() {
  const session = await api("/api/v1/session");
  state.session = session;
  state.lastSessionCheck = Date.now();
  updateSessionUi();
}

let pollTimer;
function beginPolling() {
  clearInterval(pollTimer);
  let pending = false;
  pollTimer = setInterval(async () => {
    if (pending) return;
    pending = true;
    try { await loadState(); } finally { pending = false; }
  }, 1000);
}

async function loadTopology() {
  if (state.topologyLoading) return;
  state.topologyLoading = true;
  try {
    state.topology = await api("/api/v1/topology");
    state.nodeById = new Map(state.topology.nodes.map(node => [node.id, node]));
    state.segmentsByEdge.clear();
    for (const segment of state.topology.segments) {
      if (!state.segmentsByEdge.has(segment.edgeId)) state.segmentsByEdge.set(segment.edgeId, []);
      state.segmentsByEdge.get(segment.edgeId).push(segment);
    }
    if (state.mode === "line" && state.lineEndpoints.size) updateLineCoverage();
    if (state.mode === "signal" && !state.signalDraft?.preview) updateSignalEndpoints();
    state.fitted = false;
    fitMap();
    draw();
  } catch (error) {
    notify(error.message, true);
  } finally {
    state.topologyLoading = false;
  }
}

async function loadState() {
  try {
    const live = await api("/api/v1/state");
    if (!state.topology || live.topologyRevision !== state.topology.revision) loadTopology();
    state.live = live;
    if (Date.now() - state.lastSessionCheck > 5000) await loadSession();
    state.sectionById = new Map((live.sections || []).map(section => [section.id, section]));
    updateEmergencyNotifications();
    updateSignalLiveStatus();
    setConnection(true);
    updateLists();
    updateInspector(false);
    window.LineOverview?.update();
    document.getElementById("serverTick").textContent = `TICK ${live.serverTick || 0}`;
    draw();
  } catch (error) {
    setConnection(false);
  }
}

function updateSessionUi() {
  const session = state.session || {};
  const labels = { admin: "服务器管理", dispatcher: "调度员", visitor: "游客（只读）" };
  webRole.textContent = labels[session.role] || "游客（只读）";
  webRole.hidden = false;
  webRole.className = `web-role ${session.role || "visitor"}`;
  accessButton.hidden = !session.admin;
  document.body.classList.toggle("readonly", Boolean(session.readOnly));
}

function setConnection(online) {
  state.connected = online;
  const element = document.getElementById("connection");
  element.className = `connection ${online ? "online" : "offline"}`;
  const link = { game:"游戏连接", "http-backup":"HTTP 备用", http:"HTTP 直连" }[state.transport];
  element.querySelector("span").textContent = online ? link : link + " · 离线";
}

function resizeCanvas() {
  const rect = shell.getBoundingClientRect();
  const ratio = Math.min(devicePixelRatio || 1, 2);
  const width = Math.max(1, Math.round(rect.width * ratio));
  const height = Math.max(1, Math.round(rect.height * ratio));
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width;
    canvas.height = height;
    canvas.style.width = `${rect.width}px`;
    canvas.style.height = `${rect.height}px`;
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
    draw();
  }
}

function fitMap() {
  if (!state.topology) return;
  const bounds = state.topology.bounds;
  const rect = shell.getBoundingClientRect();
  const width = Math.max(100, bounds.maxX - bounds.minX);
  const height = Math.max(100, bounds.maxZ - bounds.minZ);
  state.view.scale = clamp(Math.min((rect.width - 90) / width, (rect.height - 90) / height), 0.02, 18);
  state.view.x = rect.width / 2 - ((bounds.minX + bounds.maxX) / 2) * state.view.scale;
  state.view.y = rect.height / 2 - ((bounds.minZ + bounds.maxZ) / 2) * state.view.scale;
  state.fitted = true;
  draw();
}

function fitBounds(minX, minZ, maxX, maxZ, padding = 26) {
  const rect = shell.getBoundingClientRect();
  const width = Math.max(1, maxX - minX);
  const height = Math.max(1, maxZ - minZ);
  state.view.scale = clamp(Math.min(
    (rect.width - padding * 2) / width,
    (rect.height - padding * 2) / height
  ), 0.02, 100);
  state.view.x = rect.width / 2 - ((minX + maxX) / 2) * state.view.scale;
  state.view.y = rect.height / 2 - ((minZ + maxZ) / 2) * state.view.scale;
  draw();
}

function focusStation(station) {
  const rect = shell.getBoundingClientRect();
  const panelWidth = !stationSchematic.hidden && innerWidth > 760
    ? stationSchematic.getBoundingClientRect().width + 38 : 0;
  const availableWidth = Math.max(120, rect.width - panelWidth);
  const width = Math.max(1, station.maxX - station.minX);
  const height = Math.max(1, station.maxZ - station.minZ);
  state.view.scale = clamp(Math.min(
    (availableWidth - 52) / width,
    (rect.height - 52) / height
  ), 0.02, 100);
  state.view.x = availableWidth / 2 - ((station.minX + station.maxX) / 2) * state.view.scale;
  state.view.y = rect.height / 2 - ((station.minZ + station.maxZ) / 2) * state.view.scale;
  draw();
}

function worldToScreen(x, z) {
  return { x: x * state.view.scale + state.view.x, y: z * state.view.scale + state.view.y };
}

function screenToWorld(x, y) {
  return { x: (x - state.view.x) / state.view.scale, z: (y - state.view.y) / state.view.scale };
}

function draw() {
  const rect = shell.getBoundingClientRect();
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, canvas.width, canvas.height);
  ctx.restore();
  if (!state.topology) return;

  mapLabels.length=0;
  mapLabelObstacles.length=0;
  drawGrid(rect.width, rect.height);
  drawStations();
  drawTracks();
  drawSignalIntervals();
  drawJunctions();
  drawSignalNodes();
  drawSignals();
  drawTrains();
  drawPlayers();
  drawEmergencyStops();
  drawSelection();
  window.RailwayTimetable?.draw();
  paintMapLabels(ctx,mapLabels,rect.width,rect.height,mapLabelObstacles);
  drawStationSchematic();
  updateScale();
}

function drawEmergencyStops() {
  for (const stop of activeEmergencyStops()) {
    if (stop.dimension !== (state.topology?.dimension || "minecraft:overworld")) continue;
    const p = worldToScreen(stop.x, stop.z);
    const radius = (stop.radius || 100) * state.view.scale;
    ctx.save();
    ctx.strokeStyle = "#ff5265";
    ctx.fillStyle = "rgba(255,48,79,.10)";
    ctx.lineWidth = 2;
    ctx.setLineDash([8, 5]);
    ctx.beginPath();
    ctx.arc(p.x, p.y, radius, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
    ctx.setLineDash([]);
    ctx.fillStyle = "#ff5265";
    ctx.fillRect(p.x - 4, p.y - 4, 8, 8);
    ctx.font = "600 11px Segoe UI";
    queueMapLabel(`紧急停止 · ${stop.radius || 100} m`,p,10,-10);
    ctx.restore();
  }
}

function activeEmergencyStops() {
  return (state.live.emergencyStops || []).filter(stop => stop.active);
}

function updateEmergencyNotifications() {
  const active = activeEmergencyStops();
  const triggered = active.filter(stop => !state.activeEmergencyIds.has(stop.id));
  state.activeEmergencyIds = new Set(active.map(stop => stop.id));
  if (triggered.length) notify(`紧急停止警报：${triggered.length} 处新增急停`, true);
  if (state.selected?.kind === "emergency" && !state.activeEmergencyIds.has(state.selected.item.id)) {
    state.selected = null;
    closeInspector();
  }
}

function drawGrid(width, height) {
  const target = 90 / state.view.scale;
  const step = gridStep(target);
  const origin = screenToWorld(0, 0);
  const end = screenToWorld(width, height);
  ctx.save();
  ctx.strokeStyle = "#11161a";
  ctx.lineWidth = 1;
  ctx.beginPath();
  for (let x = Math.floor(origin.x / step) * step; x <= end.x; x += step) {
    const p = worldToScreen(x, 0);
    ctx.moveTo(Math.round(p.x) + .5, 0);
    ctx.lineTo(Math.round(p.x) + .5, height);
  }
  for (let z = Math.floor(origin.z / step) * step; z <= end.z; z += step) {
    const p = worldToScreen(0, z);
    ctx.moveTo(0, Math.round(p.y) + .5);
    ctx.lineTo(width, Math.round(p.y) + .5);
  }
  ctx.stroke();
  ctx.restore();
}

function gridStep(target) {
  const power = 10 ** Math.floor(Math.log10(Math.max(target, .01)));
  const ratio = target / power;
  return (ratio < 2 ? 2 : ratio < 5 ? 5 : 10) * power;
}

function lineEdgeColors() {
  const colors = new Map();
  for (const line of state.live.lines || []) {
    for (const edge of line.edgeIds) colors.set(edge, line.color);
  }
  return colors;
}

function trackEdgeIds(track) {
  if (Array.isArray(track?.edgeIds)) return track.edgeIds;
  return track?.edgeId ? [track.edgeId] : [];
}

function activeSwitchEdges() {
  const edges = new Set();
  for (const junction of state.topology?.junctions || []) {
    const routeId = state.live.switches?.[junction.id];
    if (!routeId) continue;
    const route = junction.routes.find(candidate => candidate.id === routeId);
    if (!route) continue;
    edges.add(route.firstEdgeId);
    edges.add(route.secondEdgeId);
  }
  return edges;
}

function stationRoutes(stationId) {
  return (state.live.activeStationRoutes || []).filter(route => route.stationId === stationId);
}

function stationRouteDescription(station, route) {
  const approach = station?.approaches?.find(a => a.id === route.approachId);
  const track = station?.tracks?.find(t => t.id === route.trackId);
  const departure = route.movement === "departure" || route.source === "departure";
  const ends = route.movement === "through" ? [approach?.name || "站界", "通过"] :
    departure ? [track?.name || "股道", approach?.name || "出口"] : [approach?.name || "入口", track?.name || "股道"];
  const source = route.source?.startsWith("run:") ? ["自动驾驶",state.live.automaticTrains?.[route.source]].filter(Boolean).join(" ") : "";
  return [source, ends.join(" → "), routePhaseName(route.phase)].filter(Boolean).join(" · ");
}

function updateStationReservations(station) {
  const box = document.getElementById("stationReservations");
  if (!box || box.dataset.station !== station.id) return;
  const routes = stationRoutes(station.id);
  const rows = routes.map(route => `<div class="station-config-row"><span>${escapeHtml(stationRouteDescription(station,route))}</span><button type="button" data-release-route="${route.id}">解锁</button>${route.phase !== "set" ? `<button type="button" class="danger-text" data-force-release="${route.id}">强制</button>` : ""}</div>`).join("");
  if (box.dataset.rows === rows) return;
  box.dataset.rows = rows;
  box.innerHTML = rows || '<div class="list-empty">尚未办理进路</div>';
  document.getElementById("stationReservationCount").textContent = routes.length ? `${routes.length} 条锁定` : "未锁定";
  document.getElementById("releaseStationRoute").hidden = !routes.length;
}

function routePhaseName(phase) {
  return { set: "锁闭", approach: "接近锁闭", occupied: "占用", delay: "延时解锁" }[phase] || phase || "锁闭";
}

function drawTracks() {
  const lineColors = lineEdgeColors();
  const switchEdges = activeSwitchEdges();
  const selectedStation = state.selected?.kind === "station" ? state.selected.item : null;
  const stationApproachEdges = new Set((selectedStation?.approaches || []).map(item => item.edgeId));
  const stationTrackEdges = new Set((selectedStation?.tracks || []).flatMap(trackEdgeIds));
  const editingTrackEdges = new Set(
    state.stationEdgeAssignment?.kind === "track" ? state.stationEdgeAssignment.edgeIds || [] : []
  );
  const selectedLine = state.selected?.kind === "line" ? state.selected.item : null;
  const selectedLineEdges = state.mode === "line" ? state.selectedLineEdges : new Set(selectedLine?.edgeIds || []);
  ctx.lineCap = "round";
  ctx.lineJoin = "round";

  for (const segment of state.topology.segments) {
    if (selectedLine && selectedLineEdges.has(segment.edgeId)) strokePoints(segment.points, selectedLine.color, 10);
    if (stationApproachEdges.has(segment.edgeId)) strokePoints(segment.points, "#5d86de", 8);
    if (stationTrackEdges.has(segment.edgeId)) {
      for (const t of selectedStation.tracks) if (trackEdgeIds(t).includes(segment.edgeId))
        drawBerthSegment(segment,t.spans,"#51b8d8",8);
    }
    if (editingTrackEdges.has(segment.edgeId)) drawBerthSegment(segment,state.stationEdgeAssignment.spans,"#bff4ff",12);
  }
  if (switchEdges.size) {
    ctx.save();
    // Leave a visible rim outside even the focused 9 px signal interval.
    ctx.lineWidth = 13;
    ctx.strokeStyle = "#76e7a1";
    ctx.shadowColor = "#55c878";
    ctx.shadowBlur = 6 * ctx.getTransform().a;
    ctx.beginPath();
    for (const edge of switchEdges) {
      for (const segment of state.segmentsByEdge.get(edge) || []) traceTrackPoints(segment.points);
    }
    ctx.stroke();
    ctx.restore();
  }

  for (const segment of state.topology.segments) {
    const section = segment.groupId ? state.sectionById.get(segment.groupId) : null;
    const selected = state.selected?.kind === "segment" && state.selected.item.id === segment.id;
    const lineSelected = state.selectedLineEdges.has(segment.edgeId);
    let color = lineColors.get(segment.edgeId) || "#58636d";
    let width = lineColors.has(segment.edgeId) ? 3.4 : switchEdges.has(segment.edgeId) ? 2.8 : 2;
    if (section?.reserved) color = "#5d86de";
    if (section?.occupied) color = "#f0b84b";
    if (section?.emergency || section?.closed || section?.routeLocked) color = "#e34b4b";
    if (lineSelected) { color = selectedLine?.color || "#51b8d8"; width = selectedLine ? 5.5 : 5; }
    if (selected) { color = "#ffffff"; width = 5; }
    strokePoints(segment.points, color, width, section?.emergency || section?.closed || section?.routeLocked ? [7, 5] : []);
  }
}

function strokePoints(points, color, width, dash = []) {
  if (!points || points.length < 2) return;
  ctx.save();
  ctx.strokeStyle = color;
  ctx.lineWidth = width;
  ctx.setLineDash(dash);
  ctx.beginPath();
  traceTrackPoints(points);
  ctx.stroke();
  ctx.restore();
}

function traceTrackPoints(points) {
  points.forEach((point, index) => {
    const screen = worldToScreen(point.x, point.z);
    if (index === 0) ctx.moveTo(screen.x, screen.y);
    else ctx.lineTo(screen.x, screen.y);
  });
}

function drawStations() {
  for (const station of state.live.stations || []) {
    const polygon = station.polygon || rectanglePolygon(station);
    if (polygon.length < 3) continue;
    const points = polygon.map(point => worldToScreen(point.x, point.z));
    ctx.save();
    ctx.fillStyle = hexAlpha(station.color, 0.08);
    ctx.strokeStyle = hexAlpha(station.color, 0.75);
    ctx.lineWidth = state.selected?.item?.id === station.id ? 2.5 : 1;
    ctx.beginPath();
    points.forEach((point, index) => index === 0 ? ctx.moveTo(point.x, point.y) : ctx.lineTo(point.x, point.y));
    ctx.closePath();
    ctx.fill();
    ctx.stroke();
    if (state.view.scale > .3) {
      ctx.fillStyle = station.color;
      ctx.font = "600 11px Segoe UI";
      const label = worldToScreen(station.minX, station.minZ);
      queueMapLabel(station.name,label,5,14);
    }
    ctx.restore();
  }
}

function drawJunctions() {
  for (const junction of state.topology.junctions) {
    const p = worldToScreen(junction.x, junction.z);
    const active = state.live.switches?.[junction.id];
    ctx.save();
    ctx.fillStyle = active ? "#55c878" : "#11161a";
    ctx.strokeStyle = state.selected?.item?.id === junction.id ? "#ffffff" : "#8d98a2";
    ctx.lineWidth = state.selected?.item?.id === junction.id ? 2.5 : 1.5;
    ctx.beginPath();
    ctx.arc(p.x, p.y, active ? 5 : 4, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
    ctx.restore();
  }
}

function drawSignals() {
  if (state.view.scale < .18) return;
  for (const signal of state.topology.signals) {
    const p = worldToScreen(signal.x, signal.z);
    const closed = signal.groups.some(id => { const s = state.sectionById.get(id); return s?.closed || s?.emergency; });
    const occupied = signal.groups.some(id => state.sectionById.get(id)?.occupied);
    ctx.fillStyle = closed ? "#e34b4b" : occupied ? "#f0b84b" : "#55c878";
    ctx.fillRect(p.x - 2, p.y - 2, 4, 4);
  }
}

function signalAspect(section) {
  return section?.closed || section?.emergency || section?.valid === false ? 9 : Number(section?.aspect ?? 9);
}

function aspectColor(aspect) {
  return ({ 0: "#55c878", 3: "#d9d34b", 6: "#f0b84b", 9: "#e34b4b" })[aspect] || "#e34b4b";
}

function aspectName(aspect) {
  return ({ 0: "绿灯", 3: "绿黄灯", 6: "黄灯", 9: "红灯" })[aspect] || "红灯";
}

const defaultSignalColor = "#8095AC";

function sameSignalEndpoints(draft, section) {
  const saved = section?.endpointIds;
  return saved && saved.length === draft.endpointIds.length && saved.every((id,i) => id === draft.endpointIds[i]);
}

function drawSignalIntervals() {
  const sections = state.live.signalSections || [];
  const selected = state.selected?.kind === "signalSection" ? sections.find(s => s.id === state.selected.item.id) : null;
  const draft = state.mode === "signal" ? state.signalDraft : null;
  const routes = new Map();
  for (const route of state.live.activeStationRoutes || []) {
    if (route.phase === "delay") continue;
    route.pathEdgeIds.forEach((edge, i) => {
      if (route.headings?.[i]) routes.set(edge, {heading:route.headings[i], origin:route.origin, terminal:route.terminal});
    });
  }
  function paint(section, focused) {
    const summary = signalAspect(section);
    const color = (focused && draft ? draft.color : section.color) || defaultSignalColor;
    const dash = section.closed || section.emergency || section.valid === false ? [7,5] : [];
    for (const span of section.spans || []) for (const segment of state.segmentsByEdge.get(span.edgeId) || []) {
      const aspect = aspectColor(section.closed || section.emergency || section.valid === false ? 9 : span.aspect ?? summary);
      const points = signalSpanPoints(segment, span);
      strokePoints(points, color, focused ? 9 : 7);
      strokePoints(points, aspect, focused ? 4 : 3, dash);
      const directed = section.direction === "both" ? routeSpan(segment,span,routes.get(span.edgeId)) : span;
      if (directed) drawDirectionArrow(directed === span ? points : signalSpanPoints(segment,directed), aspect);
    }
  }
  for (const section of sections) if (section !== selected) paint(section, false);
  const showPreview = draft?.preview;
  if (selected && !showPreview) paint(selected, true);
  if (showPreview) {
    for (const span of draft.preview.spans) for (const segment of state.segmentsByEdge.get(span.edgeId) || [])
      strokePoints(signalSpanPoints(segment, span), draft.color || defaultSignalColor, 4, [6,4]);
  }
}

function signalBoundaryPosition(id) {
  const cut = signalCut(id);
  if (!cut) return state.nodeById.get(id);
  for (const segment of state.segmentsByEdge.get(cut.edgeId) || []) {
    const f = segment.fromNodeId < segment.toNodeId ? cut.fraction : 1-cut.fraction;
    if (f >= segment.startFraction-1e-10 && f <= segment.endFraction+1e-10)
      return signalSegmentPoint(segment, f);
  }
  return null;
}

// Fractions are measured from the lexically smaller node, independently of map segment enumeration.
function routeSpan(segment, span, route) {
  if (!route || (route.heading !== segment.fromNodeId && route.heading !== segment.toNodeId)) return null;
  const increasing = route.heading === (segment.fromNodeId < segment.toNodeId ? segment.toNodeId : segment.fromNodeId);
  let lo = Math.min(span.start,span.end), hi = Math.max(span.start,span.end);
  if (route.origin?.edge === span.edgeId) {
    if (increasing) lo = Math.max(lo,route.origin.fraction); else hi = Math.min(hi,route.origin.fraction);
  }
  if (route.terminal?.edge === span.edgeId) {
    if (increasing) hi = Math.min(hi,route.terminal.fraction); else lo = Math.max(lo,route.terminal.fraction);
  }
  return hi > lo ? {edgeId:span.edgeId,start:increasing ? lo : hi,end:increasing ? hi : lo} : null;
}

function drawDirectionArrow(points, color) {
  if (points.length < 2) return;
  const lengths = points.slice(1).map((point, index) => Math.hypot(point.x - points[index].x, point.z - points[index].z));
  const total = lengths.reduce((sum, length) => sum + length, 0);
  if (total * state.view.scale < 22) return;
  let remaining = total / 2;
  for (let index = 0; index < lengths.length; index++) {
    if (lengths[index] < remaining) { remaining -= lengths[index]; continue; }
    const first = points[index], second = points[index + 1];
    const t = lengths[index] ? remaining / lengths[index] : 0;
    const point = worldToScreen(first.x + (second.x - first.x) * t, first.z + (second.z - first.z) * t);
    ctx.save();
    ctx.translate(point.x, point.y);
    ctx.rotate(Math.atan2(second.z - first.z, second.x - first.x));
    ctx.strokeStyle = "#030405";
    ctx.lineWidth = 5;
    ctx.beginPath();
    ctx.moveTo(-5, -5); ctx.lineTo(2, 0); ctx.lineTo(-5, 5);
    ctx.stroke();
    ctx.strokeStyle = color;
    ctx.lineWidth = 2;
    ctx.stroke();
    ctx.restore();
    break;
  }
}

function drawBerthSegment(segment, spans, color, width) {
  if (!spans?.length) {strokePoints(segment.points,color,width);return;}
  for (const span of spans) if (span.edgeId === segment.edgeId) strokePoints(signalSpanPoints(segment,span),color,width);
}
function drawSignalNodes() {
  const berth=state.stationEdgeAssignment;
  if (berth?.mode === "points") for (const [i,id] of berth.endpointIds.entries()) {
    const w=signalBoundaryPosition(id); if (!w) continue;
    const p=worldToScreen(w.x,w.z);
    ctx.save();ctx.fillStyle=i ? "#ffc45e" : "#78f5bd";ctx.beginPath();ctx.arc(p.x,p.y,5,0,2*Math.PI);ctx.fill();
    queueMapLabel(i ? "终点" : "起点",p,8,-6);ctx.restore();
  }
  const lineMode = state.mode === "line";
  if (!lineMode && state.mode !== "signal") return;
  for (const node of state.topology.nodes || []) {
    if (node.dimension !== (state.topology.dimension || "minecraft:overworld")) continue;
    const start = lineMode && state.lineEndpoints.has(node.id);

    const p = worldToScreen(node.x, node.z);
    ctx.save();
    ctx.fillStyle = start ? "#55c878" : "#101317";
    ctx.strokeStyle = start ? "#ffffff" : "#9daab4";
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    ctx.arc(p.x, p.y, start ? 6 : 3.5, 0, Math.PI * 2);
    ctx.fill(); ctx.stroke();
    if (start) {
      ctx.fillStyle = "#ffffff";
      ctx.font = "600 11px Segoe UI";
      queueMapLabel("端点",p,10,-8);
    }
    ctx.restore();
  }
  if (!lineMode) (state.signalDraft?.endpointIds || []).forEach((id,index) => {
    const world = signalBoundaryPosition(id);
    if (!world) return;
    const p = worldToScreen(world.x,world.z);
    ctx.save();
    ctx.beginPath(); ctx.arc(p.x,p.y,6,0,2*Math.PI);
    ctx.fillStyle=index===0 ? "#55c878" : "#f0b84b"; ctx.fill();
    ctx.strokeStyle="#fff"; ctx.stroke();
    ctx.fillStyle="#fff"; ctx.font="600 11px Segoe UI";
    queueMapLabel(index===0 ? "起点" : "端点 "+(index+1),p,9,-7);
    ctx.restore();
  });
}

function trackWidth() {
  return 2;
}

function drawCarBody(car, color, selected) {
  const front = worldToScreen(car.frontX ?? car.x, car.frontZ ?? car.z);
  const back = worldToScreen(car.backX ?? car.x, car.backZ ?? car.z);
  const dx = front.x - back.x;
  const dy = front.y - back.y;
  const length = Math.hypot(dx, dy);
  const width = Math.max(4, trackWidth() * 2 * state.view.scale);
  ctx.save();
  if (length < 2) {
    ctx.fillStyle = color;
    ctx.strokeStyle = selected ? "#e34b4b" : "#050607";
    ctx.lineWidth = selected ? 2 : 1;
    ctx.fillRect(front.x - width / 2, front.y - width / 2, width, width);
    ctx.strokeRect(front.x - width / 2, front.y - width / 2, width, width);
    ctx.restore();
    return;
  }
  ctx.translate((front.x + back.x) / 2, (front.y + back.y) / 2);
  ctx.rotate(Math.atan2(dy, dx));
  ctx.fillStyle = color;
  ctx.strokeStyle = selected ? "#e34b4b" : "#050607";
  ctx.lineWidth = selected ? 2 : 1;
  ctx.beginPath();
  ctx.rect(-length / 2, -width / 2, length, width);
  ctx.fill();
  ctx.stroke();
  ctx.restore();
}

function drawTrains() {
  for (const train of state.live.trains || []) {
    if (train.dimension !== "minecraft:overworld") continue;
    const selected = state.selected?.item?.id === train.id;
    const color = train.type === "physics" ? (train.atsActive ? train.color || "#51b8d8" : "#8e99a4") : "#f0f3f5";
    const cars = train.cars && train.cars.length
      ? train.cars
      : [{
          x: train.x, y: train.y, z: train.z,
          frontX: train.headX ?? train.x, frontY: train.headY ?? train.y, frontZ: train.headZ ?? train.z,
          backX: train.tailX ?? train.x, backY: train.tailY ?? train.y, backZ: train.tailZ ?? train.z,
        }];
    ctx.save();
    cars.forEach(car => drawCarBody(car, color, selected));
    const label = train.trainNumber || train.name;
    if ((state.view.scale > .45 || selected) && label) {
      const first = cars[0];
      const front = worldToScreen(first.frontX ?? train.headX ?? train.x, first.frontZ ?? train.headZ ?? train.z);
      const back = worldToScreen(first.backX ?? train.tailX ?? train.x, first.backZ ?? train.tailZ ?? train.z);
      const dx = front.x - back.x;
      const dy = front.y - back.y;
      const length = Math.hypot(dx, dy) || 1;
      const offset = Math.max(14, trackWidth() * 2 * state.view.scale + 8);
      const x = front.x + dx / length * offset;
      const y = front.y + dy / length * offset;
      ctx.fillStyle = "#080a0c";
      ctx.strokeStyle = color;
      ctx.lineWidth = 1;
      ctx.font = "700 11px Consolas, Segoe UI";
      ctx.fillStyle = color;
      queueMapLabel(label,front,x-front.x,y-front.y,{background:"#080a0c",border:color});
    }
    ctx.restore();
  }
}

function drawPlayers() {
  for (const player of state.live.players || []) {
    if (player.dimension !== "minecraft:overworld") continue;
    const point = worldToScreen(player.x, player.z);
    const selected = state.selected?.kind === "player" && state.selected.item.id === player.id;
    ctx.save();
    ctx.translate(point.x, point.y);
    ctx.fillStyle = "#55c878";
    ctx.strokeStyle = selected ? "#ffffff" : "#07110a";
    ctx.lineWidth = selected ? 2.5 : 1.5;
    ctx.beginPath();
    ctx.arc(0, -3, 3, 0, Math.PI * 2);
    ctx.moveTo(-4, 5);
    ctx.lineTo(0, 0);
    ctx.lineTo(4, 5);
    ctx.closePath();
    ctx.fill();
    ctx.stroke();
    ctx.fillStyle = "#dff8e6";
    ctx.font = "600 10px Segoe UI";
    queueMapLabel(`${player.name} · ${shortId(player.id)} · ${Math.round(player.x)}, ${Math.round(player.y)}, ${Math.round(player.z)}`,point,8,3);
    ctx.restore();
  }
}

function drawSelection() {
  if (state.mode === "station" && state.stationPolygonDraft.length) {
    const points = state.stationPolygonDraft.map(point => worldToScreen(point.x, point.z));
    const preview = state.pointer ? state.pointer : points.at(-1);
    ctx.save();
    ctx.fillStyle = "#51b8d81c";
    ctx.strokeStyle = "#51b8d8";
    ctx.setLineDash([5, 4]);
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    points.forEach((point, index) => index === 0 ? ctx.moveTo(point.x, point.y) : ctx.lineTo(point.x, point.y));
    if (preview) ctx.lineTo(preview.x, preview.y);
    if (points.length >= 3) ctx.lineTo(points[0].x, points[0].y);
    ctx.stroke();
    for (const point of points) {
      ctx.beginPath();
      ctx.arc(point.x, point.y, 4, 0, Math.PI * 2);
      ctx.fillStyle = "#51b8d8";
      ctx.fill();
    }
    ctx.restore();
    return;
  }
  if (!state.selection) return;
  const a = state.selection.start;
  const b = state.selection.end;
  ctx.save();
  ctx.fillStyle = "#51b8d81c";
  ctx.strokeStyle = "#51b8d8";
  ctx.setLineDash([5, 4]);
  ctx.lineWidth = 1;
  ctx.fillRect(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.abs(b.x - a.x), Math.abs(b.y - a.y));
  ctx.strokeRect(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.abs(b.x - a.x), Math.abs(b.y - a.y));
  ctx.restore();
}

function currentSelectedStation() {
  if (state.selected?.kind !== "station") return null;
  return (state.live.stations || []).find(station => station.id === state.selected.item.id) || state.selected.item;
}

// Build a topology-based eight-direction schematic and retain a path for each
// source segment so selection and signal state still map to real track ids.
function stationLayout(segments, width, height, configuration) {
  const cfg=configuration || {lanes:{},nodes:{},straight:{}};
  const paths=new Map(), nodes=new Map(), links=[], chains=[];
  paths.handles=new Map(); paths.lanes=new Map();paths.continuations=[];
  const endKey=(s,f)=>f===0?s.fromNodeId:f===1?s.toNodeId:s.edgeId+"#"+f;
  for(const s of segments){
    if(s.points.length<2)continue;
    const a=endKey(s,s.startFraction??0), b=endKey(s,s.endFraction??1);
    const l={a,b,s,length:0};
    for(let i=1;i<s.points.length;i++){
      const p=s.points[i-1],q=s.points[i];l.length+=Math.hypot(q.x-p.x,q.z-p.z,(q.y||0)-(p.y||0));
    }
    for(const [id,p] of [[a,s.points[0]],[b,s.points.at(-1)]]){
      if(!nodes.has(id))nodes.set(id,{id,p,legs:[]});
      nodes.get(id).legs.push(l);
    }
    links.push(l);
  }
  const used=new Set();
  function trace(start,first){
    let id=start,leg=first;
    const chain={start,parts:[],length:0};chains.push(chain);
    while(leg&&!used.has(leg)){
      used.add(leg);leg.chain=chain;
      const forward=leg.a===id;
      chain.parts.push({leg,forward,begin:chain.length});chain.length+=leg.length;
      id=forward?leg.b:leg.a;
      const next=nodes.get(id).legs;
      leg=next.length===2?next.find(l=>!used.has(l)):null;
    }
    chain.end=id;chain.key=chain.parts.map(p=>p.leg.s.edgeId||p.leg.a+"~"+p.leg.b).sort()[0];
    chain.parent=chain;
  }
  for(const n of nodes.values())if(n.legs.length!==2)for(const l of n.legs)if(!used.has(l))trace(n.id,l);
  for(const l of links)if(!used.has(l))trace(l.a,l);
  if(!links.length)return paths;
  function root(c){while(c.parent!==c){c.parent=c.parent.parent;c=c.parent;}return c;}
  function tangent(n,l){
    const pts=l.s.points, p=n.id===l.a?pts[1]:pts.at(-2);
    const dx=p.x-n.p.x,dz=p.z-n.p.z,mag=Math.hypot(dx,dz)||1;
    return [dx/mag,dz/mag];
  }
  for(const n of nodes.values()){
    if(n.legs.length<3)continue;
    let score=Infinity,pair;
    const preferred=cfg.straight[n.id]||[];
    for(let i=0;i<n.legs.length;i++)for(let j=i+1;j<n.legs.length;j++){
      const a=n.legs[i],b=n.legs[j],u=tangent(n,a),v=tangent(n,b);
      const value=preferred.includes(a.s.edgeId)&&preferred.includes(b.s.edgeId)?-2:u[0]*v[0]+u[1]*v[1];
      if(value<score){pair=[a,b];score=value;}
    }
    if(pair){root(pair[1].chain).parent=root(pair[0].chain);n.main=pair[0].chain;}
  }
  let xx=0,xz=0,zz=0;
  for(const l of links){const a=nodes.get(l.a).p,b=nodes.get(l.b).p,dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz)||1;
    xx+=dx*dx/len;xz+=dx*dz/len;zz+=dz*dz/len;}
  const angle=.5*Math.atan2(2*xz,xx-zz),cos=Math.cos(angle),sin=Math.sin(angle);
  const groupMap=new Map();
  for(const c of chains){
    const r=root(c);
    if(!groupMap.has(r))groupMap.set(r,{key:c.key,across:0,weight:0});const g=groupMap.get(r);
    if(c.key<g.key)g.key=c.key;
    for(const part of c.parts){const pts=part.leg.s.points;
      for(const p of pts){g.across+=p.z*cos-p.x*sin;g.weight++;}}
    c.group=g;
  }
  const groups=[...groupMap.values()].sort((a,b)=>a.across/a.weight-b.across/b.weight || a.key.localeCompare(b.key));
  groups.forEach((g,i)=>g.y=i*4+(cfg.lanes[g.key]||0));
  const ends=[...nodes.values()].filter(n=>n.legs.length!==2 || chains.some(c=>c.start===n.id&&c.end===n.id));
  const ordered=ends.sort((a,b)=>(a.p.x-b.p.x)*cos+(a.p.z-b.p.z)*sin || a.id.localeCompare(b.id));
  let last=-Infinity,slot=0;
  for(const n of ordered){
    const along=n.p.x*cos+n.p.z*sin;
    if(Number.isFinite(last)&&along-last>.2)slot+=Math.max(6,Math.min(16,Math.sqrt(along-last)*2));
    n.x=slot+(cfg.nodes[n.id]||0);n.y=(n.main||n.legs[0].chain).group.y;last=along;
  }
  const rank=new Map(ordered.map((n,i)=>[n.id,i]));
  for(const n of ordered){
    for(const l of n.legs){
      const c=l.chain,other=nodes.get(c.start===n.id?c.end:c.start);
      if(rank.get(other.id)>=rank.get(n.id))continue;
      const lane=c.group.y;
      n.x=Math.max(n.x,other.x+Math.abs(other.y-lane)+Math.abs(n.y-lane)+2);
    }
  }
  const lines=[],all=[];
  for(const c of chains){
    const a=nodes.get(c.start),b=nodes.get(c.end),y=c.group.y,sign=b.x>=a.x?1:-1;
    let points;
    if(a===b){
      // Unfold a returning line. Matching continuation signs identify its common node.
      const end={x:a.x+Math.max(8,Math.sqrt(c.length)*2),y};
      points=a.y===y?[a,end]:[a,{x:a.x+Math.abs(a.y-y),y},end];
      paths.continuations.push({from:a,to:end});
    }else{
      const da=Math.abs(a.y-y),db=Math.abs(b.y-y);
      points=[a];
      if(da)points.push({x:a.x+sign*da,y});if(db)points.push({x:b.x-sign*db,y});
      points.push(b);
    }
    lines.push({c,points});all.push(...points);
  }
  let minX=Infinity,maxX=-Infinity,minY=Infinity,maxY=-Infinity;
  for(const p of all){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minY=Math.min(minY,p.y);maxY=Math.max(maxY,p.y);}
  const unit=Math.max(.1,Math.min((width-54)/Math.max(1,maxX-minX),(height-54)/Math.max(1,maxY-minY),28));
  const project=p=>({x:width/2+(p.x-(minX+maxX)/2)*unit,y:height/2+(p.y-(minY+maxY)/2)*unit});
  paths.continuations=paths.continuations.map(pair=>[project(pair.from),project(pair.to)]);
  paths.unit=unit;
  for(const n of ends)if(n.legs.length>=3)paths.handles.set(n.id,{...project(n),edges:n.legs.map(l=>l.s.edgeId)});
  for(const {c,points} of lines){
    const q=points.map(project),length=[0];
    for(let i=1;i<q.length;i++)length.push(length[i-1]+Math.hypot(q[i].x-q[i-1].x,q[i].y-q[i-1].y));
    const pos=m=>{let i=1;while(i<q.length-1&&length[i]<m)i++;
      const t=(m-length[i-1])/(length[i]-length[i-1]||1);return {x:q[i-1].x+t*(q[i].x-q[i-1].x),y:q[i-1].y+t*(q[i].y-q[i-1].y)};};
    for(const {leg,forward,begin} of c.parts){
      const factor=length.at(-1)/(c.length||1),a=begin*factor,b=(begin+leg.length)*factor;
      const part=[pos(a),...q.filter((_,i)=>length[i]>a+1e-8&&length[i]<b-1e-8),pos(b)];
      paths.set(leg.s,forward?part:part.reverse());paths.lanes.set(leg.s,c.group.key);
    }
  }
  return paths;
}

let cachedStationLayout;
let yardStation="",yardDraft=null,yardDrag=null,yardStraight=null,yardPreview=null;
let yardOrigin=null, yardTrack=null, yardConflict=null, yardRequest=0, yardHeads=[], yardEnd=null;
let yardZoom=1,yardPan={x:0,y:0};
const emptyYard=()=>({revision:0,lanes:{},nodes:{},straight:{}});
function clearYardSelection(clearStart = true) {
  ++yardRequest;
  yardEnd = yardPreview = yardConflict = null;
  if (clearStart) yardOrigin = yardTrack = state.stationRouteApproach = null;
}
function toggleYardSelection(kind, id) {
  if (!id) return false;
  const first = kind === "track" ? yardTrack : kind === "approach" ? state.stationRouteApproach : yardOrigin?.point.block;
  const last = kind === "track" ? yardEnd?.trackId : kind === "approach" ? yardEnd?.approachId : yardEnd?.terminalHead;
  if (first !== id && last !== id) return false;
  clearYardSelection(first === id);
  drawStationSchematic();
  return true;
}
function selectYardChip(station, kind, id) {
  if (toggleYardSelection(kind,id)) return;
  if (kind === "track" && (state.stationRouteApproach || yardOrigin && !yardTrack)) {
    previewYardRoute(station,id);
  } else if (kind === "approach" && yardTrack) {
    previewYardRoute(station,yardTrack,id,true);
  } else {
    clearYardSelection();
    if (kind === "track") yardTrack=id; else state.stationRouteApproach=id;
    notify(kind === "track" ? "已选择发车股道，请选择出口线路" : "已选择入口，请选择接车股道");
    drawStationSchematic();
  }
}
function yardHit(e){
  const layout=cachedStationLayout?.layout;if(!layout)return {};
  const rect=schematicCanvas.getBoundingClientRect(), x=(e.clientX-rect.left-yardPan.x)/yardZoom,y=(e.clientY-rect.top-yardPan.y)/yardZoom;
  if(!yardDraft){
    const head=yardHeads.find(h=>Math.hypot(x-h.x,y-h.y)<=8/yardZoom);
    if(head)return {seg:head.seg,head};
    const px=e.clientX-rect.left, py=e.clientY-rect.top;
    const box=yardLabelBoxes.find(b=>b.label.hit && px>=b.x && px<=b.x+b.w && py>=b.y && py<=b.y+b.h);
    if(box)return box.label.hit;
  }
  let nearest=null,best=12/yardZoom;
  for(const [id,n] of layout.handles)if(Math.hypot(x-n.x,y-n.y)<8/yardZoom)return {node:id,handle:n};
  for(const [seg,path] of layout)for(let i=1;i<path.length;i++){
    const a=path[i-1],b=path[i],dx=b.x-a.x,dy=b.y-a.y;
    const t=Math.max(0,Math.min(1,((x-a.x)*dx+(y-a.y)*dy)/(dx*dx+dy*dy||1)));
    const d=Math.hypot(x-a.x-t*dx,y-a.y-t*dy);
    if(d<best){best=d;nearest=seg;}
  }
  return {seg:nearest,lane:nearest&&layout.lanes.get(nearest)};
}
document.getElementById("yardEdit").onclick=()=>{
  const station=currentSelectedStation();if(!station||state.session?.readOnly)return;
  clearYardSelection();
  yardDraft=yardDraft?null:structuredClone(state.live.layouts?.[station.id]||emptyYard());yardStraight=null;
  if(yardDraft)notify("上下拖股道，左右拖道岔。右键道岔后依次点选两条直股。");
  drawStationSchematic();
};
document.getElementById("yardSave").onclick=async()=>{
  if(!yardDraft)return;
  try{await api("/api/v1/station-layout",{method:"POST",body:JSON.stringify({...yardDraft,stationId:yardStation})});
    yardDraft=null;await loadState();drawStationSchematic();notify("站场图已保存");}catch(error){notify(error.message,true);}
};
document.getElementById("yardExpand").onclick=()=>{stationSchematic.classList.toggle("expanded");drawStationSchematic();};
schematicCanvas.addEventListener("wheel",e=>{
  e.preventDefault();const r=schematicCanvas.getBoundingClientRect(),x=e.clientX-r.left,y=e.clientY-r.top;
  const next=Math.max(.5,Math.min(6,yardZoom*Math.exp(-e.deltaY*.0015)));
  yardPan={x:x-(x-yardPan.x)*next/yardZoom,y:y-(y-yardPan.y)*next/yardZoom};yardZoom=next;drawStationSchematic();
},{passive:false});
schematicCanvas.addEventListener("contextmenu",e=>{
  e.preventDefault();const hit=yardHit(e);
  if(yardDraft&&hit.node){yardStraight={id:hit.node,edges:hit.handle.edges,pair:[]};notify("依次点选应贯通为直股的两条岔肢");}
});
schematicCanvas.addEventListener("pointerdown",e=>{
  if(e.button===2)return;
  const hit=yardHit(e);
  if(yardDraft&&yardStraight){
    const edge=hit.seg?.edgeId;
    if(!yardStraight.edges.includes(edge)){notify("请点击这个道岔相邻的轨段",true);return;}
    if(!yardStraight.pair.includes(edge))yardStraight.pair.push(edge);
    if(yardStraight.pair.length===2){yardDraft.straight[yardStraight.id]=yardStraight.pair;yardStraight=null;drawStationSchematic();}
    return;
  }
  let key=hit.node||hit.lane, group=hit.node?"nodes":"lanes";
  const move=yardDraft&&key&&e.button===0;
  yardDrag={x:e.clientX,y:e.clientY,key,group,move,old:move?(yardDraft[group][key]||0):0,pan:{...yardPan},hit,
    unit:(cachedStationLayout?.layout.unit||1)*yardZoom};
  schematicCanvas.setPointerCapture(e.pointerId);
});
schematicCanvas.addEventListener("pointermove",e=>{
  if(!yardDrag)return;
  const d=yardDrag,dx=e.clientX-d.x,dy=e.clientY-d.y;
  if(d.move)yardDraft[d.group][d.key]=Math.max(-4096,Math.min(4096,d.old+Math.round((d.group==="nodes"?dx:dy)/d.unit)));
  else yardPan={x:d.pan.x+dx,y:d.pan.y+dy};
  drawStationSchematic();
});
schematicCanvas.addEventListener("pointerup",e=>{
  const d=yardDrag;yardDrag=null;
  if(!d||yardDraft||state.session?.readOnly||Math.hypot(e.clientX-d.x,e.clientY-d.y)>4)return;
  const station=currentSelectedStation(),edge=d.hit.seg?.edgeId;
  if(!station)return;
  if(d.hit.kind){selectYardChip(station,d.hit.kind,d.hit.id);return;}
  if(!edge)return;
  const track=station.tracks.find(t=>trackEdgeIds(t).includes(edge));
  const entry=station.approaches.find(a=>a.edgeId===edge);
  if(d.hit.head && !d.hit.head.head.repeater){
    const head=d.hit.head.head;
    if (toggleYardSelection("head", head.point.block)) return;
    if(yardOrigin){
      previewYardRoute(station,yardTrack||track?.id||null,yardTrack?entry?.id:state.stationRouteApproach,!!yardTrack,head);return;
    }
    clearYardSelection(); yardOrigin=head;
    const binding=head.source.split(";");
    state.stationRouteApproach=binding[0]==="r"?binding[2]:entry?.id||null;
    yardTrack=binding[0]==="d"?binding[2]:state.stationRouteApproach?null:track?.id||null;
    notify((head.number||"始端信号机")+" · 请选择终端信号机或目标股道");drawStationSchematic();return;
  }
  if (entry && (!track || yardTrack || state.stationRouteApproach === entry.id)) selectYardChip(station,"approach",entry.id);
  else if (track) selectYardChip(station,"track",track.id);
});
schematicCanvas.addEventListener("pointercancel",()=>yardDrag=null);
async function previewYardRoute(station,trackId,approachId=state.stationRouteApproach,departure=false,terminal=null){
  if(stationSchematic.hidden){stationSchematic.hidden=false;drawStationSchematic();}
  clearYardSelection(false);
  const seq=yardRequest;
  const request={stationId:station.id,approachId,trackId,originHead:yardOrigin?.point.block,terminalHead:terminal?.point.block,departure,coupling:!departure && !!document.getElementById("couplingRoute")?.checked};
  yardEnd=request;drawStationSchematic();
  try{
    const route=await api("/api/v1/station-routes/preview",{method:"POST",body:JSON.stringify(request)});
    if(seq!==yardRequest || yardStation!==station.id)return;
    if(route.conflict){yardConflict=route.conflict;throw new Error(route.message);}
    yardPreview={...request,path:route.pathEdgeIds,headings:route.headings,origin:route.origin,terminal:route.terminal};drawStationSchematic();
    const button=document.getElementById("yardOpen");button.hidden=false;
    button.onclick=async()=>{if(!yardPreview)return;const body={...request,path:yardPreview.path};clearYardSelection();button.hidden=true;drawStationSchematic();
      await mutate("/api/v1/station-routes/open",body,"进路已开放",()=>refreshStationEditor(station.id));drawStationSchematic();};
    notify("已高亮预计经由，点击「开放」办理");
  }catch(error){if(seq!==yardRequest)return;yardPreview=null;document.getElementById("yardOpen").hidden=true;notify(error.message,true);drawStationSchematic();}
}

function stationSegments(station) {
  const polygon = station.polygon || rectanglePolygon(station);
  const configuredEdges = new Set([
    ...(station.approaches || []).map(item => item.edgeId),
    ...(station.tracks || []).flatMap(trackEdgeIds),
  ]);
  return (state.topology.segments || []).filter(segment =>
    configuredEdges.has(segment.edgeId)
    || ((!station.dimension || station.dimension === segment.dimension) && (segment.points || []).some(point => pointInPolygon(point.x, point.z, polygon)))
  );
}

function drawStationSchematic() {
  if (stationSchematic.hidden || !state.topology) return;
  const station = currentSelectedStation();
  if (!station) {
    stationSchematic.hidden = true;
    return;
  }
  document.getElementById("schematicTitle").textContent = station.name;

  const rect = schematicCanvas.getBoundingClientRect();
  if (rect.width < 2 || rect.height < 2) return;
  const ratio = Math.min(devicePixelRatio || 1, 2);
  schematicCanvas.width = Math.round(rect.width * ratio);
  schematicCanvas.height = Math.round(rect.height * ratio);
  schematicCtx.setTransform(ratio, 0, 0, ratio, 0, 0);
  schematicCtx.clearRect(0, 0, rect.width, rect.height);

  const segments = stationSegments(station);

  schematicCtx.save();
  schematicCtx.strokeStyle = "#101a21";
  schematicCtx.lineWidth = 1;
  schematicCtx.setLineDash([2, 6]);
  for (let x = 24; x < rect.width; x += 36) {
    schematicCtx.beginPath(); schematicCtx.moveTo(x, 0); schematicCtx.lineTo(x, rect.height); schematicCtx.stroke();
  }
  for (let y = 24; y < rect.height; y += 36) {
    schematicCtx.beginPath(); schematicCtx.moveTo(0, y); schematicCtx.lineTo(rect.width, y); schematicCtx.stroke();
  }
  schematicCtx.restore();

  if(yardStation!==station.id){yardStation=station.id;clearYardSelection();yardDraft=null;yardStraight=null;yardDrag=null;yardZoom=1;yardPan={x:0,y:0};}
  document.getElementById("yardEdit").disabled=!!state.session?.readOnly;
  document.getElementById("yardEdit").textContent=yardDraft?"撤销编辑":"编辑";
  document.getElementById("yardSave").hidden=!yardDraft;
  document.getElementById("yardOpen").hidden=!yardPreview;
  document.querySelectorAll("[data-approach-route]").forEach(b=>b.classList.toggle("selected",b.dataset.approachRoute===(yardEnd?.approachId||state.stationRouteApproach)));
  document.querySelectorAll("[data-track-route]").forEach(b=>b.classList.toggle("selected",b.dataset.trackRoute===(yardEnd?.trackId||yardTrack)));
  yardHeads=[];yardLabelBoxes=[];
  if (!segments.length) {
    cachedStationLayout=null;
    schematicCtx.fillStyle = "#687681";
    schematicCtx.font = "12px Segoe UI";
    schematicCtx.textAlign = "center";
    schematicCtx.fillText("站界内暂无铁路拓扑", rect.width / 2, rect.height / 2);
    return;
  }

  const cfg=yardDraft||state.live.layouts?.[station.id]||emptyYard();
  const layoutKey=JSON.stringify([station.id,station.polygon,station.approaches,station.tracks,rect.width,rect.height,cfg]);
  if(cachedStationLayout?.topology!==state.topology || cachedStationLayout.key!==layoutKey){
    cachedStationLayout={topology:state.topology,key:layoutKey,layout:stationLayout(segments,rect.width,rect.height,cfg)};
  }
  const layout=cachedStationLayout.layout;
  yardLabelBoxes=paintStationTracks(schematicCtx,station,segments,layout,rect,ratio,
    {yardPan,yardZoom,yardPreview,yardConflict,yardHeads,yardOrigin,yardEnd,editing:!!yardDraft,yardStraight});
}

function paintStationTracks(schematicCtx,station,segments,layout,rect,ratio,view={}) {
  const {yardPan={x:0,y:0},yardZoom=1,yardPreview,yardConflict,yardHeads=[],yardOrigin,yardEnd,editing,yardStraight,highlight}=view;
  schematicCtx.translate(yardPan.x,yardPan.y);schematicCtx.scale(yardZoom,yardZoom);
  const labels=[];
  function addLabel(text,point,dx,dy,color,font,extra={}) {
    labels.push({text,anchor:{x:point.x*yardZoom+yardPan.x,y:point.y*yardZoom+yardPan.y},
      dx,dy,color,font,...extra});
  }
  const approachEdges = new Set((station.approaches || []).map(item => item.edgeId));
  const trackEdges = new Set((station.tracks || []).flatMap(trackEdgeIds));
  const routes = stationRoutes(station.id);
  for (const route of routes.filter(r => r.source?.startsWith("run:"))) {
    const segment = segments.find(s => s.edgeId === route.pathEdgeIds?.[0]);
    const anchor = segment && yardPosition(layout,segment,.5);
    if(anchor) addLabel(stationRouteDescription(station,route),anchor,0,-16,"#81e8a1","12px Segoe UI");
  }
  const routeEdges = new Set(routes.flatMap(route => route.pathEdgeIds || []));
  const editingEdges = new Set(state.stationEdgeAssignment?.kind === "track" ? state.stationEdgeAssignment.edgeIds || [] : []);

  const styled = segments.map(segment => {
    const section = segment.groupId ? state.sectionById.get(segment.groupId) : null;
    let color = "#c7d0d2", width = 2.2, priority = 0;
    if (approachEdges.has(segment.edgeId)) { color = "#5d86de"; width = 3.5; priority = 1; }
    if (trackEdges.has(segment.edgeId)) { color = "#51b8d8"; width = 4; priority = 2; }
    if (section?.routeLocked) { color = "#e34b4b"; width = 4.5; priority = 3; }
    if (routeEdges.has(segment.edgeId)) { color = "#55c878"; width = 5.5; priority = 4; }
    if (highlight?.has(segment.edgeId)) {color="#81dfff";width=5;priority=4;}
    if (yardPreview?.path.includes(segment.edgeId)) {color="#77ccff";width=5;priority=4;}
    if (editingEdges.has(segment.edgeId)) { color = "#d5f8ff"; width = 7; priority = 5; }
    if (routes.some(r=>r.crossingEdges?.includes(segment.edgeId))) { color="#e34b4b"; width=4.5; }
    if (section?.occupied) { color="#f0b84b"; width=5; }
    if(yardConflict && (segment.edgeId===yardConflict.edge || [segment.fromNodeId,segment.toNodeId].includes(yardConflict.node))) {
      color="#ff505b";width=7;priority=6;
    }
    return { segment, color, width, priority, elevation:segment.points.reduce((n,p)=>n+p.y,0)/segment.points.length };
  }).sort((left, right) => left.elevation-right.elevation || left.priority-right.priority);

  for (const item of styled) {
    const points = item.segment.points || [];
    if (points.length < 2) continue;
    schematicCtx.save();
    schematicCtx.strokeStyle = item.color;
    schematicCtx.lineWidth = item.width;
    schematicCtx.lineCap = "square";
    schematicCtx.lineJoin = "miter";
    if (item.priority >= 4) { schematicCtx.shadowColor = item.color; schematicCtx.shadowBlur = 8; }
    schematicCtx.beginPath();
    const path=layout.get(item.segment);
    if(!path?.length){schematicCtx.restore();continue;}
    schematicCtx.moveTo(path[0].x,path[0].y);
    for(const p of path.slice(1)) schematicCtx.lineTo(p.x,p.y);
    // A narrow dark casing makes the upper line legible at a flyover.
    schematicCtx.save();
    schematicCtx.strokeStyle="#101a21"; schematicCtx.lineWidth=item.width+3;
    schematicCtx.stroke(); schematicCtx.restore();
    schematicCtx.stroke();
    schematicCtx.restore();
  }

  for(const [i,pair] of layout.continuations.entries())for(const p of pair){
    addLabel("↔"+(i+1),p,0,-5,"#cadbea","11px Segoe UI");
  }
  for(const section of state.live.signalSections||[]){
    const edges=new Set(section.edgeIds);
    schematicCtx.fillStyle=section.color||"#8095ac";
    for(const id of section.endpointIds||[]){
      const cut=signalCut(id);
      for(const seg of segments){
        if(!edges.has(seg.edgeId))continue;
        const fraction=cut?(cut.edgeId===seg.edgeId?cut.fraction:null):
          id===seg.fromNodeId||id===seg.toNodeId?(id===(seg.fromNodeId<seg.toNodeId?seg.fromNodeId:seg.toNodeId)?0:1):null;
        const at=fraction!=null && yardPosition(layout,seg,fraction);
        if(!at)continue;
        schematicCtx.fillRect(at.x-2,at.y-5,4,10);break;
      }
    }
  }
  if(editing)for(const [id,n] of layout.handles){
    schematicCtx.fillStyle=yardStraight?.id===id?"#ffcc6d":"#c3ddff";schematicCtx.fillRect(n.x-3,n.y-3,6,6);
  }
  const directedRoutes=routes.filter(route=>route.phase!=="delay");
  if(yardPreview)directedRoutes.push({...yardPreview,pathEdgeIds:yardPreview.path});
  for(const route of directedRoutes)for(let i=0;i<route.pathEdgeIds.length;i++){
    const edgeId=route.pathEdgeIds[i],heading=route.headings?.[i];
    for(const seg of state.segmentsByEdge.get(edgeId)||[]){
      if(!layout.has(seg))continue;
      const forward=seg.fromNodeId<seg.toNodeId;
      const span={edgeId,start:forward?seg.startFraction:1-seg.startFraction,end:forward?seg.endFraction:1-seg.endFraction};
      const range=routeSpan(seg,span,{heading,origin:route.origin,terminal:route.terminal});
      if(!range)continue;
      const at=yardPosition(layout,seg,(range.start+range.end)/2);
      if(!at)continue;
      const sign=heading===seg.toNodeId?1:-1,angle=Math.atan2((at.b.y-at.a.y)*sign,(at.b.x-at.a.x)*sign);
      schematicCtx.save();schematicCtx.translate(at.x,at.y);schematicCtx.rotate(angle);schematicCtx.fillStyle="#d5ffd9";
      schematicCtx.beginPath();schematicCtx.moveTo(5,0);schematicCtx.lineTo(-3,-3);schematicCtx.lineTo(-3,3);schematicCtx.fill();schematicCtx.restore();
    }
  }
  for(const head of state.live.waysideHeads||[]){
    if(head.dimension!==station.dimension)continue;
    const fields=head.source.split(";"),entry=station.approaches.find(a=>a.id===fields[2]);
    const track=station.tracks.find(t=>t.id===fields[2]);
    if(!head.point)continue;
    const seg=segments.find(s=>{
      if(s.edgeId!==head.point.edge)return false;
      const f=s.fromNodeId<s.toNodeId?head.point.fraction:1-head.point.fraction;
      return f>=(s.startFraction??0)-1e-8 && f<=(s.endFraction??1)+1e-8;
    });
    const projected=seg && yardPosition(layout,seg,head.point.fraction);
    if(!projected)continue;
    const {a,b,x}=projected;let y=projected.y-10;
    while(yardHeads.some(h=>Math.hypot(x-h.x,y-h.y)<10))y-=12;
    const theta=head.yaw*Math.PI/180,p=seg.points[0],q=seg.points.at(-1);
    const sense=head.point.heading?(head.point.heading===seg.toNodeId?1:-1):((q.x-p.x)*Math.sin(theta)-(q.z-p.z)*Math.cos(theta)>=0?1:-1);
    const angle=Math.atan2((b.y-a.y)*sense,(b.x-a.x)*sense);
    schematicCtx.save();schematicCtx.translate(x,y);schematicCtx.rotate(angle);
    schematicCtx.fillStyle=({0:"#4ff2a4",3:"#d5e66e",6:"#ffd45d",9:"#ff5c63"})[head.power];
    schematicCtx.beginPath();schematicCtx.moveTo(6,0);schematicCtx.lineTo(-4,-4);schematicCtx.lineTo(-4,4);schematicCtx.closePath();schematicCtx.fill();
    if(yardOrigin?.point.block===head.point.block || yardEnd?.terminalHead===head.point.block){schematicCtx.strokeStyle="white";schematicCtx.stroke();}
    schematicCtx.restore();
    const hit={x,y,seg,head};yardHeads.push(hit);
    addLabel([head.number||entry?.name||track?.name||head.head.toUpperCase(),head.destination].filter(Boolean).join(" "),
      hit,7,-3,"#d6e7ef","11px Segoe UI",{hit:{seg,head:hit}});
  }
  for(const signal of state.topology.signals||[]){
    const segment=segments.find(s=>s.edgeId===signal.edgeId && (() => {
      const f=s.fromNodeId===signal.fromNodeId?signal.fraction:1-signal.fraction;
      return Math.abs(f-s.startFraction)<1e-5 || Math.abs(f-s.endFraction)<1e-5;
    })());
    if(!segment)continue;
    const path=layout.get(segment);
    if(!path?.length)continue;
    const f=segment.fromNodeId===signal.fromNodeId?signal.fraction:1-signal.fraction;
    const p=Math.abs(f-segment.startFraction)<1e-5?path[0]:path.at(-1);
    schematicCtx.fillStyle=signal.groups.some(id=>state.sectionById.get(id)?.occupied)?"#e2675d":"#89cfa6";
    schematicCtx.fillRect(p.x-2,p.y-7,4,4);
  }
  for (const track of station.tracks || []) {
    const points = segments.filter(segment => trackEdgeIds(track).includes(segment.edgeId)).flatMap(seg=>layout.get(seg)||[]);
    if (!points.length) continue;
    const center = points[Math.floor(points.length/2)];
    addLabel(track.name,center,0,1,"#bfeff8","600 11px Segoe UI",
      {background:"#071014",hit:{kind:"track",id:track.id}});
  }

  for (const approach of station.approaches || []) {
    const points = segments.filter(segment => segment.edgeId === approach.edgeId).flatMap(seg=>layout.get(seg)||[]);
    if (!points.length) continue;
    const point = points[Math.floor(points.length / 2)];
    addLabel(`${approach.direction === "up" ? "▲" : "▼"} ${approach.name}`,point,0,-8,"#aebff5","700 11px Segoe UI",
      {center:true,hit:{kind:"approach",id:approach.id}});
  }
  schematicCtx.setTransform(ratio,0,0,ratio,0,0);
  return paintMapLabels(schematicCtx,labels,rect.width,rect.height);
}

function yardPosition(layout,seg,fraction){
  const path=layout.get(seg);if(!path || path.length<2)return null;
  const f=seg.fromNodeId<seg.toNodeId?fraction:1-fraction,start=seg.startFraction??0,end=seg.endFraction??1;
  if(f<start-1e-8 || f>end+1e-8)return null;
  const lengths=path.slice(1).map((p,i)=>Math.hypot(p.x-path[i].x,p.y-path[i].y));
  let offset=Math.max(0,(f-start)/(end-start||1))*lengths.reduce((a,b)=>a+b,0),i=0;
  while(i+1<lengths.length && offset>lengths[i])offset-=lengths[i++];
  const a=path[i],b=path[i+1],t=Math.min(1,offset/(lengths[i]||1));
  return {a,b,x:a.x+(b.x-a.x)*t,y:a.y+(b.y-a.y)*t};
}

function updateScale() {
  const targetPixels = 80;
  const world = gridStep(targetPixels / state.view.scale);
  const pixels = world * state.view.scale;
  document.getElementById("scaleBar").style.width = `${pixels}px`;
  document.getElementById("scaleText").textContent = world >= 1000 ? `${world / 1000} km` : `${world} m`;
}

function updateLists() {
  const trains = state.live.trains || [];
  const lines = state.live.lines || [];
  const stations = state.live.stations || [];
  document.getElementById("trainCount").textContent = trains.length;
  document.getElementById("lineCount").textContent = lines.length;
  document.getElementById("stationCount").textContent = stations.length;
  const configured = state.live.signalSections || [];
  const signalCount = document.getElementById("signalSectionCount"); if (signalCount) signalCount.textContent = configured.length;

  renderGroupedRows("trainList", trains, "trains", train => ({
    className: train.type,
    color: train.type === "physics" ? (train.atsActive ? train.color || "#51b8d8" : "#8e99a4") : "#e8edf1",
    name: train.trainNumber || (train.type === "physics" ? train.name || "未启动物理列车" : train.name || "未命名列车"),
    meta: `${Math.abs(train.speed).toFixed(2)} m/t`,
    select: () => select("train", train),
  }));
  const timetable = state.live.timetable || [];
  const timetableCount = document.getElementById("timetableCount");
  if (timetableCount) timetableCount.textContent = timetable.length;
  renderRows("timetableList", timetable, entry => ({
    color: "#f0b84b",
    name: entry.trainNumber,
    meta: stationName(entry.stationId),
    select: () => select("timetable", entry),
  }));
  const logs = [...(state.live.logs || [])].reverse().slice(0, 40);
  const logCount = document.getElementById("logCount");
  if (logCount) logCount.textContent = (state.live.logs || []).length;
  renderRows("logList", logs, entry => ({
    color: logColor(entry.action),
    name: logActionName(entry.action),
    meta: `${entry.actor} · ${formatLogTime(entry.timeMs)}`,
    select: () => select("log", entry),
  }));
  renderRows("lineList", lines, line => ({
    color: line.color,
    name: line.name,
    meta: line.edgeIds.length,
    select: () => select("line", line),
  }));
  renderGroupedRows("stationList", stations, "stations", station => ({
    color: station.color,
    name: station.name,
    meta: "范围",
    select: () => select("station", station),
  }));
  const stationsById = new Map(stations.map(station => [station.id, station]));
  renderGroupedRows("signalSectionList", configured, "signals", section => ({
    className: `signal-section ${signalAspect(section) >= 9 ? "closed" : signalAspect(section) >= 6 ? "occupied" : "free"}`,
    color: section.color || defaultSignalColor,
    aspect: signalAspect(section),
    name: section.name,
    meta: `${section.direction === "both" ? "不定向" : section.direction === "down" ? "下行" : "上行"} · ${aspectName(signalAspect(section))}`,
    select: () => select("signalSection", section),
  }), section => {
    const station = stationsById.get(section.stationId);
    if (!station) return [namedGroup(section.group)];
    const path = station.group ? [namedGroup(station.group)] : [];
    path.push({ key:"station:" + station.id, name:station.name, color:station.color });
    if (section.group) path.push(namedGroup(section.group));
    return path;
  });
  const activeStops = activeEmergencyStops();
  const stopCount = document.getElementById("emergencyStopCount");
  if (stopCount) stopCount.textContent = activeStops.length;
  renderRows("emergencyStopList", activeStops, stop => ({
    className: "emergency-row", color: "#ff5265", name: "紧急停止警报", meta: `${Math.round(stop.x)}, ${Math.round(stop.z)}`,
    select: () => { state.selected = { kind: "emergency", item: stop }; showEmergencyStop(stop); inspector.classList.add("open"); }
  }));
}

function namedGroup(name) {
  return { key:"group:" + (name || ""), name:name || "未分组" };
}

function renderGroupedRows(targetId, items, groupType, describe, pathFor = item => [namedGroup(item.group)]) {
  const target = document.getElementById(targetId);
  target.replaceChildren();
  if (!items.length) {
    const empty = document.createElement("div");
    empty.className = "list-empty";
    empty.textContent = "暂无数据";
    target.append(empty);
    return;
  }

  const root = { children:new Map(), items:[] };
  for (const item of items) {
    let parent = root;
    for (const group of pathFor(item)) {
      if (!parent.children.has(group.key))
        parent.children.set(group.key, { ...group, children:new Map(), items:[], count:0 });
      parent = parent.children.get(group.key);
      parent.count++;
    }
    parent.items.push(item);
  }

  const collapsedGroups = state.collapsedGroups[groupType];
  function appendContents(container, parent, path) {
    const sorted = [...parent.children.values()].sort((a,b) =>
      Number(b.key === "group:") - Number(a.key === "group:") || a.name.localeCompare(b.name,"zh-CN"));
    for (const group of sorted) {
      const groupPath = [...path,group.key], key = JSON.stringify(groupPath);
      const collapsed = collapsedGroups.has(key);
      const section = document.createElement("div");
      section.className = "list-group";
      const heading = document.createElement("button");
      heading.className = "group-heading";
      heading.type = "button";
      heading.setAttribute("aria-expanded", String(!collapsed));
      heading.innerHTML = `<span>${collapsed ? "▸" : "▾"}</span><b>${escapeHtml(group.name)}</b><small>${group.count}</small>`;
      if (group.color) heading.querySelector("b").style.borderLeft = "3px solid " + group.color;
      const rows = document.createElement("div");
      rows.className = "group-rows";
      rows.hidden = collapsed;
      appendContents(rows, group, groupPath);
      heading.addEventListener("click", () => {
        rows.hidden = !rows.hidden;
        heading.setAttribute("aria-expanded", String(!rows.hidden));
        heading.firstElementChild.textContent = rows.hidden ? "▸" : "▾";
        if (rows.hidden) collapsedGroups.add(key);
        else collapsedGroups.delete(key);
      });
      section.append(heading, rows);
      container.append(section);
    }
    for (const item of parent.items) container.append(createRow(describe(item)));
  }
  appendContents(target, root, []);
}

function renderRows(targetId, items, describe) {
  const target = document.getElementById(targetId);
  target.replaceChildren();
  if (!items.length) {
    const empty = document.createElement("div");
    empty.className = "list-empty";
    empty.textContent = "暂无数据";
    target.append(empty);
    return;
  }
  for (const item of items) {
    target.append(createRow(describe(item)));
  }
}

function createRow(description) {
  const button = document.createElement("button");
  button.className = `list-row ${description.className || ""}`;
  const swatch = document.createElement("span");
  swatch.className = "swatch";
  swatch.style.background = description.color;
  const name = document.createElement("span");
  name.className = "row-name";
  name.textContent = description.name || "";
  const meta = document.createElement("small");
  meta.textContent = description.meta;
  if (description.aspect !== undefined) {
    const lamp = document.createElement("i");
    lamp.className = "aspect-lamp lamp-" + description.aspect;
    meta.prepend(lamp);
  }
  button.append(swatch, name, meta);
  button.addEventListener("click", description.select);
  return button;
}

function select(kind, item, force = true) {
  state.signalPicker = null;
  inspector.classList.remove("signal-editor", "picking");
  document.getElementById("finishSignalPick")?.remove();
  if (kind === "signalSection") {
    state.mode = state.session?.readOnly ? "inspect" : "signal";
    state.stationEdgeAssignment = null;
    state.signalDraft = { ...item, endpointIds:[...(item.endpointIds || [item.startNodeId,item.endNodeId])] };
    document.querySelectorAll(".mode").forEach(button => button.classList.toggle("active", button.dataset.mode === state.mode));
    document.getElementById("modeHint").textContent = state.mode === "signal" ? modeNames.signal : modeNames.inspect;
  } else state.signalDraft = null;
  window.LineOverview?.close();
  if (kind === "line") setMode("inspect");
  else if (state.mode === "line") setMode("inspect");
  state.lineEndpoints = new Set(kind === "line" ? item.endpointIds : []);
  state.selectedLineEdges = new Set(kind === "line" ? item.edgeIds : []);
  if (state.selected?.kind === "station" && (kind !== "station" || state.selected.item.id !== item.id)) clearYardSelection();
  if (kind === "station" && state.selected?.item?.id !== item.id) {
    state.stationEdgeAssignment = null;
  }
  stationSchematic.hidden = kind !== "station";
  state.selected = { kind, item };
  updateInspector(force);
  inspector.classList.add("open");
  railPanel.classList.remove("open");
  if (kind === "train") centerOn(item.x, item.z, Math.max(state.view.scale, 1));
  if (kind === "player") centerOn(item.x, item.z, Math.max(state.view.scale, 1));
  if (kind === "station") {
    requestAnimationFrame(() => { focusStation(item); drawStationSchematic(); });
  }
  if (kind === "line" || kind === "signalSection") focusEdges(item.edgeIds || [], item.spans);
  draw();
}

function focusEdges(edgeIds, spans) {
  const selected = new Set(edgeIds);
  const points = (state.topology?.segments || [])
    .filter(segment => selected.has(segment.edgeId))
    .flatMap(segment => spans?.length ? spans.filter(span => span.edgeId === segment.edgeId)
      .flatMap(span => signalSpanPoints(segment,span)) : segment.points || []);
  if (!points.length) return;
  let minX=Infinity, maxX=-Infinity, minZ=Infinity, maxZ=-Infinity;
  for(const p of points){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);}
  if ((state.selected?.kind === "signalSection" || state.mode==="operations") && innerWidth <= 760) {
    const rect = shell.getBoundingClientRect();
    const availableHeight = Math.max(120, rect.height - inspector.getBoundingClientRect().height);
    state.view.scale = clamp(Math.min((rect.width - 70) / Math.max(1, maxX - minX), (availableHeight - 50) / Math.max(1, maxZ - minZ)), .02, 100);
    state.view.x = rect.width / 2 - (minX + maxX) / 2 * state.view.scale;
    state.view.y = availableHeight / 2 - (minZ + maxZ) / 2 * state.view.scale;
    draw();
    return;
  }
  fitBounds(minX,minZ,maxX,maxZ,42);
}

function updateInspector(force) {
  if (state.mode === "operations") return;
  if (!state.selected) {
    if (state.mode === "line" && !document.getElementById("lineForm")) showLineEditor();
    if (state.mode === "signal" && !document.getElementById("signalSectionForm")) showSignalSectionEditor();
    if (state.mode === "access" && !document.getElementById("accessForm")) showAccessEditor();
    return;
  }
  const { kind } = state.selected;
  let item = state.selected.item;
  if (!force && kind === "station") updateStationReservations((state.live.stations || []).find(s => s.id === item.id) || item);
  if (!force && inspector.querySelector("form")) return;
  if (!force && (kind === "station" || kind === "line" || kind === "stationDraft")) return;
  if (!force) {
    if (kind === "train") item = (state.live.trains || []).find(value => value.id === item.id) || item;
    if (kind === "player") item = (state.live.players || []).find(value => value.id === item.id) || item;
    if (kind === "station") item = (state.live.stations || []).find(value => value.id === item.id) || item;
    if (kind === "line") item = (state.live.lines || []).find(value => value.id === item.id) || item;
    state.selected.item = item;
  }
  if (kind === "segment") showSegment(item);
  if (kind === "junction") showJunction(item);
  if (kind === "train") showTrain(item);
  if (kind === "player") showPlayer(item);
  if (kind === "station") showStationEditor(item);
  if (kind === "line") window.LineOverview.open(item);
  if (kind === "signalSection") showSignalSectionEditor(item);
  if (kind === "emergency") showEmergencyStop(item);
  if (kind === "stationDraft") showStationEditor(item, true);
  if (kind === "timetable") showTimetable(item);
  if (kind === "log") showLog(item);
}

async function showAccessEditor() {
  if (!state.session?.admin) {
    notify("只有管理员可以修改玩家权限", true);
    setMode("inspect");
    return;
  }
  try {
    const result = await api("/api/v1/access");
    state.access = result;
    const players = result.players || [];
    inspector.innerHTML = `
      <div class="inspector-content access-editor" id="accessForm">
        <p class="inspector-kicker">SERVER ACCESS</p>
        <div class="editor-heading"><h2>WebUI 权限</h2><span class="status-pill free">管理端</span></div>
        <p class="editor-note">数据由服务器统一保存，所有玩家端会在下一次同步时更新权限。</p>
        <div class="access-list">${players.length ? players.map(player => `
          <div class="access-row" data-access-id="${escapeAttr(player.id)}">
            <div><b>${escapeHtml(player.name || player.id)}</b><small>${player.online ? "在线" : "离线"} · ${escapeHtml(player.id)}</small></div>
            ${player.admin ? `<select disabled aria-label="${escapeAttr(player.name)} 权限"><option selected>管理员（存档主人）</option></select>` : `<select data-access-role="${escapeAttr(player.id)}" aria-label="${escapeAttr(player.name)} 权限">
              <option value="dispatcher" ${player.role === "dispatcher" ? "selected" : ""}>调度员</option>
              <option value="visitor" ${player.role !== "dispatcher" ? "selected" : ""}>游客</option>
            </select>`}
          </div>`).join("") : `<div class="list-empty">还没有玩家登录</div>`}</div>
      </div>`;
    inspector.classList.add("open");
    inspector.querySelectorAll("[data-access-role]").forEach(select => select.addEventListener("change", () => {
      const player = players.find(item => item.id === select.dataset.accessRole);
      if (!player) return;
      select.disabled = true;
      mutate("/api/v1/access", { id: player.id, name: player.name, role: select.value }, "权限已更新", () => showAccessEditor())
        .finally(() => { select.disabled = false; });
    }));
  } catch (error) {
    notify(error.message, true);
  }
}

function stationName(id) {
  return (state.live.stations || []).find(station => station.id === id)?.name || shortId(id);
}

function showTimetable(entry) {
  const station = (state.live.stations || []).find(item => item.id === entry.stationId);
  inspector.innerHTML = `
    <div class="inspector-content">
      <p class="inspector-kicker">TIMETABLE</p>
      <h2>${escapeHtml(entry.trainNumber)}</h2>
      <div class="data-grid">
        <div class="data-row"><span>车站</span><b>${escapeHtml(stationName(entry.stationId))}</b></div>
        <div class="data-row"><span>入口</span><b>${escapeHtml(station?.approaches?.find(item => item.id === entry.approachId)?.name || shortId(entry.approachId))}</b></div>
        <div class="data-row"><span>股道</span><b>${escapeHtml(station?.tracks?.find(item => item.id === entry.trackId)?.name || shortId(entry.trackId))}</b></div>
        <div class="data-row"><span>自动排列</span><b>${entry.enabled ? "启用" : "停用"}</b></div>
      </div>
      <button class="danger wide-action" id="deleteTimetable">删除运行图项</button>
    </div>`;
  document.getElementById("deleteTimetable").addEventListener("click", () => mutate(`/api/v1/timetable/${entry.id}`, null, "运行图项已删除", () => { state.selected = null; closeInspector(); }, "DELETE"));
}

function showLog(entry) {
  inspector.innerHTML = `
    <div class="inspector-content">
      <p class="inspector-kicker">DISPATCH LOG</p>
      <h2>${escapeHtml(logActionName(entry.action))}</h2>
      <div class="data-grid">
        <div class="data-row"><span>操作</span><b>${escapeHtml(entry.action)}</b></div>
        <div class="data-row"><span>操作者</span><b>${escapeHtml(entry.actor)}</b></div>
        <div class="data-row"><span>对象</span><b>${escapeHtml(entry.target || "-")}</b></div>
        <div class="data-row"><span>内容</span><b>${escapeHtml(entry.detail || "-")}</b></div>
        <div class="data-row"><span>时间</span><b>${escapeHtml(formatLogTime(entry.timeMs))}</b></div>
        <div class="data-row"><span>Tick</span><b>${entry.tick}</b></div>
      </div>
    </div>`;
}

function logActionName(action) {
  return ({
    "section.close": "封锁区间",
    "section.open": "开放区间",
    "signal.create": "新建信号区间",
    "signal.update": "修改信号区间",
    "signal.delete": "删除信号区间",
    "switch.set": "锁定道岔",
    "switch.auto": "道岔自动",
    "station.create": "新建车站",
    "station.update": "修改车站",
    "station.delete": "删除车站",
    "route.open": "办理进路",
    "route.auto": "自动排列",
    "route.release": "解锁进路",
    "route.delay": "延时解锁",
    "route.force-release": "强制解锁",
    "route.phase": "进路状态",
    "timetable.put": "写入运行图",
    "timetable.delete": "删除运行图",
    "timetable.open": "按图排列",
    "train.group": "列车分组",
    "line.create": "新建线路",
    "line.update": "修改线路",
    "line.delete": "删除线路",
    "emergency.set": "按下急停",
    "emergency.clear": "复位急停",
    "ats.start": "ATS 启动",
    "ats.stop": "ATS 关闭",
    "ats.update": "ATS 更新",
  })[action] || action;
}

function logColor(action) {
  if (!action) return "#68737e";
  if (action.includes("emergency") || action.includes("force") || action.includes("close") || action.includes("delete") || action.includes("stop")) return "#e34b4b";
  if (action.includes("open") || action.includes("create") || action.includes("start")) return "#55c878";
  if (action.includes("delay") || action.includes("phase") || action.includes("update")) return "#f0b84b";
  return "#51b8d8";
}

function formatLogTime(timeMs) {
  if (!timeMs) return "-";
  const date = new Date(timeMs);
  if (Number.isNaN(date.getTime())) return String(timeMs);
  return date.toLocaleString("zh-CN", { hour12: false });
}

function showSignalSectionEditor(section = null) {
  state.signalDraft ||= { id:null, name:"", direction:"up", endpointIds:[], closed:false, group:"", color:defaultSignalColor };
  const draft = state.signalDraft;
  inspector.classList.add("signal-editor");
  inspector.innerHTML = `
    <form class="inspector-content" id="signalSectionForm">
      <p class="inspector-kicker">SIGNAL INTERVAL</p>
      <div class="editor-heading"><h2>${section ? escapeHtml(section.name) : "新建信号区间"}</h2><button class="icon-button" type="button" id="cancelSignal" title="关闭编辑器" aria-label="关闭编辑器">×</button></div>
      <div id="signalLiveStatus" class="data-grid"></div>
      <div class="field"><label for="signalName">区间名称</label><input id="signalName" maxlength="64" required value="${escapeAttr(draft.name)}"></div>
      <div class="field"><label for="signalGroup">区间分组</label><input id="signalGroup" list="groupOptions" maxlength="64" placeholder="未分组" value="${escapeAttr(draft.group || "")}"></div>
      ${groupOptionsHtml()}
      <div class="field"><label for="signalColor">区间标记色</label><input id="signalColor" type="color" value="${escapeAttr(draft.color || defaultSignalColor)}"></div>
      <div class="field"><label for="signalDirection">行车方向</label><select id="signalDirection"><option value="up">上行：首点 → 其余端点</option><option value="down">下行：其余端点 → 首点</option><option value="both">不定向（随进路）</option></select></div>
      <div class="field"><label>区间端点</label><div id="signalEndpoints"></div>
        <button class="secondary" type="button" id="pickSignalPoints">在地图上选取端点</button>
        <p class="muted">沿轨道点选，区间合并每对端点之间按轨道长度计算的最短路径。首点为上行起点。再次点击已选点可移除，按住 Alt 可贴近已有端点选点。</p>
        <p id="signalCoverageStatus" role="status"></p></div>
      <label class="checkbox-field"><input id="signalClosed" type="checkbox" ${draft.closed ? "checked" : ""}>人工封锁</label>
      <div class="action-row"><button class="action" type="submit" id="saveSignal">保存区间</button><button class="secondary" type="button" id="newSignal">新建区间</button></div>
      ${draft.id ? `<button class="danger wide-action" type="button" id="deleteSignal">删除区间</button>` : ""}
    </form>`;
  document.getElementById("signalDirection").value = draft.direction;
  for (const [elementId, property] of [["signalName", "name"], ["signalDirection", "direction"], ["signalGroup", "group"], ["signalColor", "color"]]) {
    document.getElementById(elementId).addEventListener("input", event => {
      draft[property] = event.target.value;
      if (property === "direction") updateSignalEndpoints();
      draw();
    });
  }
  document.getElementById("signalClosed").addEventListener("change", event => {
    draft.closed = event.target.checked;
    updateSignalEndpoints();
  });
  document.getElementById("pickSignalPoints").hidden = !!state.session.readOnly;
  document.getElementById("pickSignalPoints").onclick = () => beginSignalPick("boundaries");
  updateSignalEndpoints();
  document.getElementById("signalSectionForm").addEventListener("submit", async event => {
    event.preventDefault();
    if (state.session.readOnly) return;
    const labelOnly = section && !draft.reselecting && sameSignalEndpoints(draft, section)
        && draft.closed === section.closed && draft.direction === section.direction;
    if (!labelOnly && !draft.preview) {
      notify(document.getElementById("signalCoverageStatus").textContent, true); return;
    }
    const button = document.getElementById("saveSignal");
    button.disabled = true;
    try {
      const result = await api("/api/v1/signal-intervals", { method: "POST", body: JSON.stringify({
        ...(draft.id ? { id:draft.id } : {}), name:draft.name, group:draft.group || "", color:draft.color || defaultSignalColor,
        ...(labelOnly ? {} : { direction:draft.direction, endpointIds:draft.endpointIds, closed:draft.closed,
          previewKey:draft.preview.previewKey, topologyRevision:draft.preview.topologyRevision }),
      }) });
      await loadState();
      const updated = (state.live.signalSections || []).find(item => item.id === (draft.id || result.signalSection?.id));
      if (updated) select("signalSection", updated);
      notify("信号区间已保存");
    } catch (error) {
      if (error.status === 409 && state.signalDraft === draft) {
        draft.preview = null;
        draw();
        await loadTopology();
      }
      notify(error.message, true);
    }
    finally { button.disabled = false; }
  });
  document.getElementById("cancelSignal").addEventListener("click", () => { state.signalDraft = null; state.selected = null; setMode("inspect"); closeInspector(); });
  document.getElementById("newSignal").addEventListener("click", () => setMode("signal"));
  document.getElementById("deleteSignal")?.addEventListener("click", () => mutate(`/api/v1/signal-intervals/${encodeURIComponent(draft.id)}`, null, "信号区间已删除", () => { state.selected = null; state.signalDraft = null; setMode("inspect"); closeInspector(); }, "DELETE"));
  updateSignalLiveStatus();
  inspector.scrollTop = 0;
}

async function updateSignalEndpoints() {
  const draft = state.signalDraft, list = document.getElementById("signalEndpoints");
  if (!draft || !list) return;
  const requestId = draft.previewRequest = (draft.previewRequest || 0) + 1;
  draft.preview = null;
  list.replaceChildren();
  draft.endpointIds.forEach((id,index) => {
    const p=signalBoundaryPosition(id), row=document.createElement("div"), remove=document.createElement("button");
    row.className="data-row";
    row.textContent=(index===0 ? "起点" : "端点 "+(index+1))+" · "+(p ? [p.x,p.y,p.z].map(n=>n.toFixed(1)).join(", ") : "轨道已失效");
    remove.hidden=!!state.session.readOnly; remove.type="button"; remove.className="icon-button"; remove.textContent="×"; remove.title="移除此端点";
    remove.onclick=() => { draft.endpointIds.splice(index,1); updateSignalEndpoints(); draw(); };
    row.append(remove); list.append(row);
  });
  const status = document.getElementById("signalCoverageStatus");
  const section = state.selected?.kind === "signalSection" ? state.selected.item : null;
  if (section && !draft.reselecting && sameSignalEndpoints(draft, section)
      && draft.direction === section.direction && draft.closed === section.closed) {
    status.textContent = draft.endpointIds.length + " 个端点 · 已保存 " + section.edgeIds.length + " 条轨道";
    return;
  }
  if (draft.endpointIds.length < 2) { status.textContent = "请至少选择两个端点"; return; }
  if (!state.topology) { status.textContent = "正在加载轨道"; return; }
  status.textContent = "正在计算端点间的最短路径…";
  const current = () => state.signalDraft === draft && draft.previewRequest === requestId && status.isConnected;
  try {
    const preview = await api("/api/v1/signal-intervals/preview", { method:"POST", body:JSON.stringify({
      endpointIds:draft.endpointIds, direction:draft.direction,
    }) });
    if (!current()) return;
    draft.preview = preview;
    status.textContent = draft.endpointIds.length + " 个端点 · " + preview.count + " / 256 条轨道";
    draw();
  } catch (error) {
    if (current()) status.textContent = error.message;
  }
}

function pickSignalBoundary(x,y,allowSnap) {
  const draft=state.signalDraft;
  if (allowSnap) {
    const ids=new Set([...draft.endpointIds,...(state.live.signalSections || []).flatMap(s=>s.endpointIds||[])]);
    let closest=null, best=6;
    for (const id of ids) {
      const world=signalBoundaryPosition(id);
      if (!world) continue;
      const p=worldToScreen(world.x,world.z), d=Math.hypot(p.x-x,p.y-y);
      if (d<best) {closest=id; best=d;}
    }
    if (closest) return closest;
    const node=nearestPoint(state.topology.nodes||[],x,y,5);
    if (node) return node.id;
  }
  const hit = nearestSignalPosition(x, y);
  return hit ? signalBoundaryId(hit.segment, hit.fraction) : null;
}

function nearestSignalPosition(x,y) {
  const segment=nearestSegment(x,y,10);
  if (!segment) return null;
  let best=Infinity, fraction=0;
  for(let i=1;i<segment.points.length;i++){
    const a=worldToScreen(segment.points[i-1].x,segment.points[i-1].z), b=worldToScreen(segment.points[i].x,segment.points[i].z);
    const dx=b.x-a.x, dy=b.y-a.y, t=clamp(((x-a.x)*dx+(y-a.y)*dy)/(dx*dx+dy*dy||1),0,1);
    const d=Math.hypot(x-a.x-dx*t,y-a.y-dy*t);
    if(d<best){best=d;fraction=segment.startFraction+(segment.endFraction-segment.startFraction)*(i-1+t)/(segment.points.length-1);}
  }
  return {segment,fraction};
}

function updateSignalLiveStatus() {
  const target = document.getElementById("signalLiveStatus");
  if (!target) return;
  const section = (state.live.signalSections || []).find(item => item.id === state.signalDraft?.id);
  target.hidden = !section;
  if (!section) return;
  const aspect = signalAspect(section);
  const status = section.valid === false ? "路径失效" : section.emergency ? "急停封锁" : section.closed ? "人工封锁" : section.occupied ? "区间占用" : "区间空闲";
  const station = (state.live.stations || []).find(s => s.id === section.stationId);
  target.innerHTML = `<div class="data-row"><span>所属车站</span><b>${station ? escapeHtml(station.name) : "无"}</b></div><div class="data-row"><span>当前信号</span><b class="signal-status"><i class="aspect-lamp lamp-${aspect}"></i>${aspectName(aspect)} · ${aspect}</b></div><div class="data-row"><span>运行状态</span><b>${status}</b></div>`;
}

function beginSignalPick(kind) {
  state.signalDraft.reselecting = true;
  updateSignalEndpoints();
  state.signalPicker = kind;
  state.stationEdgeAssignment = null;
  inspector.classList.add("picking");
  document.getElementById("finishSignalPick")?.remove();
  const button = document.createElement("button");
  button.id = "finishSignalPick";
  button.className = "secondary finish-signal-pick";
  button.textContent = "完成选择";
  button.addEventListener("click", endSignalPick);
  shell.append(button);
  draw();
}

function endSignalPick() {
  state.signalPicker = null;
  inspector.classList.remove("picking");
  document.getElementById("finishSignalPick")?.remove();
  draw();
}

function showEmergencyStop(stop) {
  inspector.classList.remove("signal-editor", "picking");
  railPanel.classList.remove("open");
  inspector.innerHTML = `<div class="inspector-content"><p class="inspector-kicker">EMERGENCY STOP</p><div class="editor-heading"><h2>紧急停止警报</h2><button class="icon-button" id="closeEmergency" title="关闭" aria-label="关闭">×</button></div><div class="data-grid"><div class="data-row"><span>状态</span><b class="status-pill closed">急停生效</b></div><div class="data-row"><span>坐标</span><b>${Math.round(stop.x)}, ${Math.round(stop.y)}, ${Math.round(stop.z)}</b></div><div class="data-row"><span>维度</span><b>${escapeHtml(stop.dimension)}</b></div><div class="data-row"><span>覆盖半径</span><b>${stop.radius || 100} m</b></div></div><button class="secondary wide-action" id="focusEmergency">定位警报</button></div>`;
  document.getElementById("closeEmergency").addEventListener("click", () => { state.selected = null; closeInspector(); });
  document.getElementById("focusEmergency").addEventListener("click", () => {
    if (stop.dimension !== (state.topology?.dimension || "minecraft:overworld")) { notify("当前地图未显示该维度", true); return; }
    const radius = stop.radius || 100;
    fitBounds(stop.x - radius, stop.z - radius, stop.x + radius, stop.z + radius, 30);
    if (innerWidth <= 760) inspector.classList.remove("open");
  });
  document.getElementById("focusEmergency").click();
}

function showSegment(segment) {
  const section = segment.groupId ? state.sectionById.get(segment.groupId) : null;
  inspector.innerHTML = `
    <div class="inspector-content">
      <p class="inspector-kicker">SIGNAL SECTION</p>
      <h2>${escapeHtml(shortId(segment.groupId || segment.id))}</h2>
      <div class="data-grid">
        <div class="data-row"><span>状态</span><b class="status-pill ${section?.closed || section?.routeLocked ? "closed" : section?.occupied ? "occupied" : "free"}">${section?.closed ? "人工封锁" : section?.routeLocked ? "冲突锁闭" : section?.occupied ? "区间占用" : section?.reserved ? "进路预留" : "区间空闲"}</b></div>
        <div class="data-row"><span>Create 列车</span><b>${section?.createTrains?.length || 0}</b></div>
        <div class="data-row"><span>物理列车</span><b>${section?.physicalTrains?.length || 0}</b></div>
        <div class="data-row"><span>轨道材质</span><b>${escapeHtml(segment.material)}</b></div>
      </div>
      ${section ? `<button class="${section.closed ? "secondary" : "action"}" id="sectionToggle">${section.closed ? "解除区间封锁" : "封锁区间"}</button>` : ""}
    </div>`;
  for(const line of (state.live.lines||[]).filter(l=>l.edgeIds.includes(segment.edgeId))){
    const button=document.createElement("button");button.className="secondary wide-action";
    button.textContent=line.name+" · 线路总览";button.onclick=()=>select("line",line);
    inspector.firstElementChild.append(button);
  }
  document.getElementById("sectionToggle")?.addEventListener("click", () => mutate("/api/v1/sections", {
    sectionId: section.id,
    closed: !section.closed,
  }, section.closed ? "区间已开放" : "区间已封锁"));
}

function showJunction(junction) {
  const selectedRoute = state.live.switches?.[junction.id] || null;
  inspector.innerHTML = `
    <div class="inspector-content">
      <p class="inspector-kicker">JUNCTION</p>
      <h2>道岔 ${escapeHtml(shortId(junction.id))}</h2>
      <div class="data-grid">
        <div class="data-row"><span>坐标</span><b>${Math.round(junction.x)}, ${Math.round(junction.y)}, ${Math.round(junction.z)}</b></div>
        <div class="data-row"><span>控制</span><b>${selectedRoute ? "进路锁定" : "自动选择"}</b></div>
      </div>
      <div class="route-list" id="routeList"></div>
      <div class="action-row"><button class="secondary" id="switchAuto">自动</button><button class="danger" id="closeInspector">关闭</button></div>
      <button class="secondary wide-action" id="resetAllSwitches" type="button">全图道岔恢复自动</button>
    </div>`;
  const routeList = document.getElementById("routeList");
  junction.routes.forEach((route, index) => {
    const button = document.createElement("button");
    button.className = `route-button ${selectedRoute === route.id ? "active" : ""}`;
    button.innerHTML = `<b>进路 ${index + 1}</b><span>${escapeHtml(route.label)}</span>`;
    button.addEventListener("click", () => mutate("/api/v1/switches", { nodeId: junction.id, routeId: route.id }, "道岔进路已设置"));
    routeList.append(button);
  });
  document.getElementById("switchAuto").addEventListener("click", () => mutate("/api/v1/switches", { nodeId: junction.id, routeId: null }, "道岔已恢复自动"));
  document.getElementById("resetAllSwitches").addEventListener("click", () => mutate(
    "/api/v1/switches/reset", {}, "全图道岔已恢复自动", result => {
      if (result?.lockedCount) notify(`${result.lockedCount} 个道岔仍由已开通进路锁闭`);
    }
  ));
  document.getElementById("closeInspector").addEventListener("click", closeInspector);
}

function showTrain(train) {
  inspector.innerHTML = `
    <form class="inspector-content" id="trainGroupForm">
      <p class="inspector-kicker">${train.type === "physics" ? "SIMURAIL PHYSICS" : "CREATE TRAIN"}</p>
      <h2>${escapeHtml(train.trainNumber || train.name || (train.type === "physics" ? "未启动物理列车" : "未命名列车"))}</h2>
      <div class="data-grid">
        <div class="data-row"><span>状态</span><b>${escapeHtml(train.state)}</b></div>
        ${train.type === "physics" ? `<div class="data-row"><span>ATS</span><b>${train.atsActive ? "启动" : "关闭"}</b></div>` : ""}
        ${train.trainNumber ? `<div class="data-row"><span>车次</span><b>${escapeHtml(train.trainNumber)}</b></div>` : ""}
        ${train.type === "physics" ? `<div class="data-row"><span>司机</span><b>${escapeHtml(train.driverName || "未设置")}</b></div>` : ""}
        <div class="data-row"><span>速度</span><b>${Math.abs(train.speed).toFixed(3)} m/t</b></div>
        <div class="data-row"><span>车头</span><b>${(train.headX ?? train.x).toFixed(1)}, ${(train.headZ ?? train.z).toFixed(1)}</b></div>
        <div class="data-row"><span>ID</span><b>${escapeHtml(shortId(train.id))}</b></div>
      </div>
      <div class="field"><label for="trainGroup">所属组</label><input id="trainGroup" maxlength="64" list="groupOptions" placeholder="未分组" value="${escapeAttr(train.group || "")}"></div>
      ${groupOptionsHtml()}
      <div class="action-row"><button class="secondary" type="button" id="focusTrain">定位列车</button><button class="action" type="submit">保存分组</button></div>
    </form>`;
  document.getElementById("focusTrain").addEventListener("click", () => centerOn(train.x, train.z, Math.max(state.view.scale, 1.2)));
  document.getElementById("trainGroupForm").addEventListener("submit", event => {
    event.preventDefault();
    mutate("/api/v1/train-groups", {
      trainId: train.id,
      group: document.getElementById("trainGroup").value,
    }, "列车分组已保存", () => {
      const updated = (state.live.trains || []).find(candidate => candidate.id === train.id);
      if (updated) {
        state.selected.item = updated;
        showTrain(updated);
      }
    });
  });
}

function showPlayer(player) {
  inspector.innerHTML = `
    <div class="inspector-content">
      <p class="inspector-kicker">PLAYER</p>
      <h2>${escapeHtml(player.name)}</h2>
      <div class="data-grid">
        <div class="data-row"><span>玩家 ID</span><b>${escapeHtml(player.id)}</b></div>
        <div class="data-row"><span>维度</span><b>${escapeHtml(player.dimension)}</b></div>
        <div class="data-row"><span>坐标</span><b>${player.x.toFixed(1)}, ${player.y.toFixed(1)}, ${player.z.toFixed(1)}</b></div>
      </div>
      <button class="secondary wide-action" id="focusPlayer">定位玩家</button>
    </div>`;
  document.getElementById("focusPlayer").addEventListener("click", () => centerOn(player.x, player.z, Math.max(state.view.scale, 1.2)));
}

function showStationEditor(station, draft = false) {
  const approaches = station.approaches || [];
  const tracks = station.tracks || [];
  const routes = stationRoutes(station.id);
  inspector.innerHTML = `
    <form class="inspector-content" id="stationForm">
      <p class="inspector-kicker">${draft ? "NEW STATION" : "STATION ZONE"}</p>
      <h2>${draft ? "新建站点范围" : escapeHtml(station.name)}</h2>
      <div class="field"><label for="stationName">站点名称</label><input id="stationName" maxlength="64" required value="${escapeAttr(station.name || "")}"></div>
      <div class="field"><label for="stationColor">标记颜色</label><input id="stationColor" type="color" value="${station.color || "#55C878"}"></div>
      <div class="field"><label for="stationGroup">所属组</label><input id="stationGroup" maxlength="64" list="groupOptions" placeholder="未分组" value="${escapeAttr(station.group || "")}"></div>
      ${groupOptionsHtml()}
      <div class="data-grid">
        <div class="data-row"><span>X 范围</span><b>${station.minX.toFixed(1)} — ${station.maxX.toFixed(1)}</b></div>
        <div class="data-row"><span>Z 范围</span><b>${station.minZ.toFixed(1)} — ${station.maxZ.toFixed(1)}</b></div>
        <div class="data-row"><span>选区顶点</span><b>${(station.polygon || rectanglePolygon(station)).length}</b></div>
      </div>
      ${draft ? "" : "<button class=\"secondary wide-action\" type=\"button\" id=\"redrawStationPolygon\">重新选择站点范围</button>"}
      <div class="action-row"><button class="action" type="submit">保存</button>${draft ? "<button class=\"secondary\" type=\"button\" id=\"cancelDraft\">取消</button>" : "<button class=\"danger\" type=\"button\" id=\"deleteStation\">删除</button>"}</div>
    </form>
    ${draft ? "" : `
      <div class="station-panel">
        <div class="station-section-title"><b>进路操作</b><span id="stationReservationCount"></span></div>
        <div class="station-config-list" id="stationReservations" data-station="${station.id}"></div>
        <div class="station-route-options" id="stationApproachRoutes">
          ${approaches.map(item => `<button class="route-chip ${state.stationRouteApproach === item.id ? "selected" : ""}" data-approach-route="${item.id}">${item.direction === "up" ? "上行" : "下行"} · ${escapeHtml(item.name)}</button>`).join("") || `<div class="list-empty">尚未配置上/下行线路</div>`}
        </div>
        <label><input type="checkbox" id="couplingRoute"> 连挂进路（允许目标车辆占用股道）</label><div class="station-route-options" id="stationTrackRoutes">
          ${tracks.map(item => `<button class="route-chip track" data-track-route="${item.id}">${escapeHtml(item.name)}</button>`).join("") || `<div class="list-empty">尚未配置股道</div>`}
        </div>
        <button class="danger wide-action" id="releaseStationRoute" type="button" hidden>取消全部进路</button>
      </div>
      <div class="station-panel">
        <div class="station-section-title"><b>运行图</b><span>${(state.live.timetable || []).filter(entry => entry.stationId === station.id).length}</span></div>
        <form class="station-subform" id="timetableForm">
          <div class="field"><label for="timetableNumber">车次</label><input id="timetableNumber" maxlength="16" required></div>
          <div class="field"><label for="timetableApproach">入口</label><select id="timetableApproach">${approaches.map(item => `<option value="${item.id}">${escapeHtml(item.name)}</option>`).join("")}</select></div>
          <div class="field"><label for="timetableTrack">股道</label><select id="timetableTrack">${tracks.map(item => `<option value="${item.id}">${escapeHtml(item.name)}</option>`).join("")}</select></div>
          <button class="action wide-action" type="submit">加入运行图</button>
        </form>
      </div>
      <div class="station-panel">
        <div class="station-section-title"><b>上 / 下行线路</b><span>${approaches.length}</span></div>
        <div class="station-config-list">
          ${approaches.map(item => `<div class="station-config-row"><span>${item.direction === "up" ? "上行" : "下行"} · ${escapeHtml(item.name)}</span><button data-edit-approach="${item.id}">编辑</button><button class="danger-text" data-delete-approach="${item.id}">删除</button></div>`).join("")}
        </div>
        <form class="station-subform" id="approachForm">
          <input type="hidden" id="approachId">
          <div class="field"><label for="approachDirection">方向</label><select id="approachDirection"><option value="up">上行</option><option value="down">下行</option></select></div>
          <div class="field"><label for="approachName">线路名称</label><input id="approachName" maxlength="64" required></div>
          <button class="secondary edge-picker" id="approachEdgePicker" type="button">选择轨道</button>
          <button class="action wide-action" type="submit">保存线路</button>
        </form>
      </div>
      <div class="station-panel">
        <div class="station-section-title"><b>股道</b><span>${tracks.length}</span></div>
        <div class="station-config-list">
          ${tracks.map(item => `<div class="station-config-row"><span>${escapeHtml(item.name)} · ${trackEdgeIds(item).length} 根</span><button data-edit-track="${item.id}">编辑</button><button class="danger-text" data-delete-track="${item.id}">删除</button></div>`).join("")}
        </div>
        <form class="station-subform" id="trackForm">
          <input type="hidden" id="trackId">
          <div class="field"><label for="trackName">股道名称</label><input id="trackName" maxlength="64" required></div>
          <div class="field"><label for="trackPattern">列车名称特征</label><input id="trackPattern" maxlength="256"></div>
          <div class="field"><label for="trackMode">股道范围</label><select id="trackMode"><option value="manual">逐段多选</option><option value="points">两端点最短路径</option><option value="signal">跟随本站信号区间</option></select></div>
          <div class="field" id="trackSignalField" hidden><label for="trackSignal">本站信号区间</label><select id="trackSignal"><option value="">请选择</option>${(state.live.signalSections || []).filter(s => s.stationId === station.id && s.valid).map(s => `<option value="${escapeHtml(s.id)}">${escapeHtml(s.name)}</option>`).join("")}</select></div>
          <button class="secondary edge-picker" id="trackEdgePicker" type="button">选择多根轨道</button>
          <div class="edge-selection-summary" id="trackSelectionSummary">尚未选择轨道</div>
          <button class="action wide-action" type="submit">保存股道</button>
        </form>
      </div>`}
    `;
  const passenger = passengerEditor(document.getElementById("stationForm"), station, true);
  document.getElementById("stationForm").addEventListener("submit", event => {
    event.preventDefault();
    let signs;
    try { signs=passenger(); } catch(error){notify(error.message,true);return;}
    mutate("/api/v1/stations", {
      ...signs,
      id: draft ? null : station.id,
      name: document.getElementById("stationName").value,
      color: document.getElementById("stationColor").value,
      group: document.getElementById("stationGroup").value,
      ...(draft ? {polygon: station.polygon || rectanglePolygon(station), approaches, tracks} : {}),
      minX: station.minX, minZ: station.minZ, maxX: station.maxX, maxZ: station.maxZ,
    }, "站点范围已保存", () => { state.selection = null; state.selected = null; closeInspector(); });
  });
  document.getElementById("cancelDraft")?.addEventListener("click", () => { state.selection = null; state.selected = null; closeInspector(); draw(); });
  document.getElementById("deleteStation")?.addEventListener("click", () => mutate(`/api/v1/stations/${station.id}`, null, "站点已删除", () => { state.selected = null; closeInspector(); }, "DELETE"));
  document.getElementById("redrawStationPolygon")?.addEventListener("click", () => {
    state.stationPolygonTarget = station;
    state.stationPolygonDraft = [];
    setMode("station");
    notify("在地图上重新绘制站点范围，双击或按 Enter 完成，按 Esc 取消");
  });
  if (!draft) bindStationRouting(station);
}

function bindStationRouting(station) {
  const showDiagram=()=>{stationSchematic.hidden=false;drawStationSchematic();};
  for (const kind of ["approach","track"]) {
    document.querySelectorAll(`[data-${kind}-route]`).forEach(button => button.onclick = () => {
      showDiagram();selectYardChip(station,kind,button.getAttribute(`data-${kind}-route`));
    });
  }
  updateStationReservations(station);
  document.getElementById("stationReservations")?.addEventListener("click", event => {
    const button = event.target.closest("[data-release-route],[data-force-release]");
    if (!button) return;
    const force = !!button.dataset.forceRelease;
    mutate("/api/v1/station-routes/release", {routeId: button.dataset.forceRelease || button.dataset.releaseRoute, force},
      force ? "已强制解锁进路" : "已申请解锁", () => refreshStationEditor(station.id));
  });
  document.getElementById("releaseStationRoute")?.addEventListener("click", () => mutate(
    "/api/v1/station-routes/release", { stationId: station.id }, "车站进路已取消", () => refreshStationEditor(station.id)
  ));
  document.getElementById("timetableForm")?.addEventListener("submit", event => {
    event.preventDefault();
    mutate("/api/v1/timetable", {
      stationId: station.id,
      trainNumber: document.getElementById("timetableNumber").value,
      approachId: document.getElementById("timetableApproach").value,
      trackId: document.getElementById("timetableTrack").value,
      enabled: true,
    }, "运行图已保存", () => refreshStationEditor(station.id));
  });

  document.getElementById("approachEdgePicker").addEventListener("click", () => {
    setMode("inspect");
    state.stationEdgeAssignment = {
      stationId: station.id, kind: "approach", buttonId: "approachEdgePicker",
      edgeId: state.stationEdgeAssignment?.kind === "approach" ? state.stationEdgeAssignment.edgeId : "",
    };
    notify("请在地图上选择线路入口轨道");
  });
  const mode = document.getElementById("trackMode"), signal = document.getElementById("trackSignal");
  function trackSelection() {
    const assignment = {stationId:station.id, kind:"track", mode:mode.value, endpointIds:[], edgeIds:[], spans:[], selecting:false};
    state.stationEdgeAssignment = assignment;
    return assignment;
  }
  function followSignal() {
    const a = trackSelection();
    const section = (state.live.signalSections || []).find(s => s.stationId === station.id && s.valid && s.id === signal.value);
    if (section) Object.assign(a,{sectionId:section.id,edgeIds:[...section.edgeIds],spans:section.spans});
    updateTrackPickerStatus();draw();
  }
  mode.onchange = () => { if (mode.value === "signal") followSignal(); else {trackSelection();updateTrackPickerStatus();draw();} };
  signal.onchange = followSignal;
  document.getElementById("trackEdgePicker").onclick = () => {
    let a = state.stationEdgeAssignment;
    if (!a || a.kind !== "track" || a.stationId !== station.id) a = trackSelection();
    a.selecting = !a.selecting;
    if (a.selecting) stationSchematic.hidden = true;
    if (a.selecting && a.mode === "points") { a.endpointIds=[];a.edgeIds=[];a.spans=[];a.error=""; }
    updateTrackPickerStatus();draw();
  };

  document.querySelectorAll("[data-edit-approach]").forEach(button => button.addEventListener("click", () => {
    const item = station.approaches.find(candidate => candidate.id === button.dataset.editApproach);
    document.getElementById("approachId").value = item.id;
    document.getElementById("approachDirection").value = item.direction;
    document.getElementById("approachName").value = item.name;
    document.getElementById("approachEdgePicker").textContent = `轨道 ${shortId(item.edgeId)}`;
    state.stationEdgeAssignment = { stationId: station.id, kind: "approach", buttonId: "approachEdgePicker", edgeId: item.edgeId };
  }));
  document.querySelectorAll("[data-edit-track]").forEach(button => button.addEventListener("click", () => {
    const item = station.tracks.find(candidate => candidate.id === button.dataset.editTrack);
    document.getElementById("trackId").value = item.id;
    document.getElementById("trackName").value = item.name;
    document.getElementById("trackPattern").value = item.matchPattern || "";
    state.stationEdgeAssignment = {
      stationId: station.id, kind: "track", buttonId: "trackEdgePicker",
      edgeIds: [...trackEdgeIds(item)], selecting: false, mode:item.sectionId ? "signal" : item.endpointIds?.length ? "points" : "manual",
      endpointIds:item.endpointIds || [], sectionId:item.sectionId, spans:item.spans || [],

    };
    mode.value=state.stationEdgeAssignment.mode;signal.value=item.sectionId || "";
    updateTrackPickerStatus();draw();
  }));

  document.getElementById("approachForm").addEventListener("submit", event => {
    event.preventDefault();
    const edgeId = state.stationEdgeAssignment?.kind === "approach" ? state.stationEdgeAssignment.edgeId : "";
    if (!edgeId) { notify("尚未选择线路入口轨道", true); return; }
    const id = document.getElementById("approachId").value;
    const next = station.approaches.filter(item => item.id !== id);
    next.push({
      ...(id ? { id } : {}), name: document.getElementById("approachName").value,
      direction: document.getElementById("approachDirection").value, edgeId,
    });
    persistStation(station, { approaches: next }, "线路信息已保存");
  });
  document.getElementById("trackForm").addEventListener("submit", event => {
    event.preventDefault();
    const edgeIds = state.stationEdgeAssignment?.kind === "track" ? state.stationEdgeAssignment.edgeIds || [] : [];
    if (!edgeIds.length) { notify("尚未选择股道轨道", true); return; }
    const id = document.getElementById("trackId").value;
    const next = station.tracks.filter(item => item.id !== id);
    next.push({
      ...(id ? { id } : {}), name: document.getElementById("trackName").value,
      edgeIds, endpointIds:mode.value === "points" ? state.stationEdgeAssignment.endpointIds : [],
      sectionId:mode.value === "signal" ? state.stationEdgeAssignment.sectionId : null, matchPattern: document.getElementById("trackPattern").value,
    });
    persistStation(station, { tracks: next }, "股道信息已保存");
  });
  document.querySelectorAll("[data-delete-approach]").forEach(button => button.addEventListener("click", () => persistStation(
    station, { approaches: station.approaches.filter(item => item.id !== button.dataset.deleteApproach) }, "线路信息已删除"
  )));
  document.querySelectorAll("[data-delete-track]").forEach(button => button.addEventListener("click", () => persistStation(
    station, { tracks: station.tracks.filter(item => item.id !== button.dataset.deleteTrack) }, "股道信息已删除"
  )));
}

function updateTrackPickerStatus() {
  const assignment = state.stationEdgeAssignment?.kind === "track" ? state.stationEdgeAssignment : null;
  const count = assignment?.edgeIds?.length || 0;
  const button = document.getElementById("trackEdgePicker");
  const summary = document.getElementById("trackSelectionSummary");
  const mode=document.getElementById("trackMode")?.value || "manual";
  document.getElementById("trackSignalField").hidden = mode !== "signal";
  button.hidden = mode === "signal";
  if (mode !== "manual") {
    button.textContent=assignment?.selecting ? "取消选点" : "在地图上重选两端点";
    summary.textContent=assignment?.error || (count ? `已选 ${count} 根轨道` : mode === "signal" ? "请选择本站信号区间" : assignment?.endpointIds?.length === 2 ? "正在计算站内路径…" : assignment?.endpointIds?.length === 1 ? "请点击终点" : "请在轨道上点击起点和终点");
    return;
  }
  if (button) {
    button.textContent = assignment?.selecting ? `完成选择 (${count})` : count ? `已选 ${count} 根 · 继续选择` : "选择多根轨道";
    button.classList.toggle("selecting", Boolean(assignment?.selecting));
  }
  if (summary) {
    summary.textContent = count ? `已选择 ${count} 根轨道；地图中的亮青色宽线为当前选择。` : "尚未选择轨道";
  }
}

async function pickBerthPoint(point) {
  const a=state.stationEdgeAssignment, id=pickSignalBoundary(point.x,point.y,false);
  if (!id || a.endpointIds.includes(id)) return;
  a.endpointIds=[...a.endpointIds,id];
  updateTrackPickerStatus();draw();
  if (a.endpointIds.length !== 2) return;
  const points=a.endpointIds; a.selecting=false;
  updateTrackPickerStatus();
  try {
    const spans=await api("/api/v1/stations/track-preview",{method:"POST",body:JSON.stringify({stationId:a.stationId,endpointIds:points})});
    if (state.stationEdgeAssignment !== a || a.endpointIds !== points) return;
    a.spans=spans; a.edgeIds=[...new Set(spans.map(s=>s.edgeId))];
  } catch(e) {
    if (state.stationEdgeAssignment !== a || a.endpointIds !== points) return;
    a.error=e.message;
  }
  updateTrackPickerStatus();draw();
}

function toggleStationTrackEdge(edgeId) {
  const assignment = state.stationEdgeAssignment;
  if (assignment?.kind !== "track" || !assignment.selecting) return;
  const selected = new Set(assignment.edgeIds || []);
  if (selected.has(edgeId)) selected.delete(edgeId);
  else selected.add(edgeId);
  assignment.edgeIds = [...selected];
  updateTrackPickerStatus();
  draw();
}

function persistStation(station, changes, message) {
  const payload = {
    id: station.id, name: station.name, color: station.color, group: station.group || "",
    polygon: station.polygon || rectanglePolygon(station),
    minX: station.minX, minZ: station.minZ, maxX: station.maxX, maxZ: station.maxZ,
    approaches: station.approaches || [], tracks: station.tracks || [], ...changes,
  };
  mutate("/api/v1/stations", payload, message, () => refreshStationEditor(station.id));
}

function refreshStationEditor(stationId) {
  state.stationEdgeAssignment = null;
  const updated = (state.live.stations || []).find(station => station.id === stationId);
  if (!updated) return;
  state.selected = { kind: "station", item: updated };
  showStationEditor(updated);
  draw();
}

function groupOptionsHtml() {
  const groups = new Set();
  for (const train of state.live.trains || []) if (train.group) groups.add(train.group);
  for (const station of state.live.stations || []) if (station.group) groups.add(station.group);
  for (const section of state.live.signalSections || []) if (section.group) groups.add(section.group);
  const options = [...groups].sort((left, right) => left.localeCompare(right, "zh-CN"));
  return `<datalist id="groupOptions">${options.map(group => `<option value="${escapeAttr(group)}"></option>`).join("")}</datalist>`;
}

function updateLineCoverage() {
  const { edges, unreachable } = lineCoverage(state.topology?.segments || [], [...state.lineEndpoints]);
  state.selectedLineEdges = edges;
  updateLineControls(unreachable);
}

function updateLineControls(unreachable = []) {
  const status = document.getElementById("lineCoverageStatus");
  if (!status) return;
  document.getElementById("selectedEdgeCount").textContent = state.selectedLineEdges.size;
  const count = state.lineEndpoints.size;
  let message = count ? `已选 ${count} 个端点` : "在地图上选择端点";
  if (count === 1) message += "，再选一个以连接轨道";
  if (unreachable.length) message += `，有 ${unreachable.length} 个端点无法连通，请取消或重选`;
  if (!count && state.selectedLineEdges.size) message = "旧线路已载入。选择端点可重新划定范围";
  status.textContent = message;
  document.getElementById("saveLine").disabled = state.session.readOnly || !state.selectedLineEdges.size;
}

function showLineEditor(line = null) {
  inspector.innerHTML = `
    <form class="inspector-content" id="lineForm">
      <p class="inspector-kicker">RAIL LINE</p>
      <h2>${line ? escapeHtml(line.name) : "线路标记"}</h2>
      <div class="field"><label for="lineName">线路名称</label><input id="lineName" maxlength="64" required value="${escapeAttr(line?.name || "")}"></div>
      <div class="field"><label for="lineColor">线路颜色</label><input id="lineColor" type="color" value="${line?.color || "#51B8D8"}"></div>
      <div class="data-grid"><div class="data-row"><span>已选轨道</span><b id="selectedEdgeCount">${state.selectedLineEdges.size}</b></div></div>
      <p id="lineCoverageStatus" role="status"></p>
      <div class="action-row"><button class="action" id="saveLine" type="submit">保存</button><button class="secondary" type="button" id="clearEdges">清空端点</button></div>
      ${line ? "<button class=\"danger wide-action\" type=\"button\" id=\"deleteLine\">删除线路</button>" : ""}
    </form>`;
  if (state.lineEndpoints.size && state.mode === "line") updateLineCoverage();
  else updateLineControls();
  function finishLineEditing() {
    state.selected = null;
    setMode("inspect");
    closeInspector();
  }
  const passenger = passengerEditor(document.getElementById("lineForm"), line, false);
  document.getElementById("lineForm").addEventListener("submit", event => {
    event.preventDefault();
    if (document.getElementById("saveLine").disabled) return;
    mutate("/api/v1/lines", {
      ...passenger(),
      id: line?.id || null,
      name: document.getElementById("lineName").value,
      color: document.getElementById("lineColor").value,
      edgeIds: [...state.selectedLineEdges],
      endpointIds: [...state.lineEndpoints],
      topologyRevision: state.topology?.revision,
    }, "线路已保存", finishLineEditing);
  });
  document.getElementById("clearEdges").addEventListener("click", () => { state.lineEndpoints.clear(); updateLineCoverage(); draw(); });
  document.getElementById("deleteLine")?.addEventListener("click", () => mutate(`/api/v1/lines/${line.id}`, null, "线路已删除", finishLineEditing, "DELETE"));
}

async function mutate(path, body, successMessage, after, method = "POST") {
  try {
    const result = await api(path, { method, body: body === null ? undefined : JSON.stringify(body) });
    notify(result?.delayed ? "接近锁闭中，已开始延时解锁" : successMessage);
    await loadState();
    after?.(result);
  } catch (error) {
    notify(error.message, true);
  }
}

function setMode(mode) {
  if (protectedModes.has(mode) && state.session?.readOnly) {
    notify("游客模式只能查看服务器数据", true);
    return;
  }
  window.LineOverview?.close();
  endSignalPick();
  inspector.classList.remove("signal-editor");
  if (state.mode === "line" || mode === "line") {
    state.lineEndpoints.clear();
    state.selectedLineEdges.clear();
    if (state.selected?.kind === "line") state.selected = null;
    if (mode !== "line") closeInspector();
  }
  if (mode !== "signal") {
    state.signalDraft = null;
    if (state.selected?.kind === "signalSection" || document.getElementById("signalSectionForm")) {
      state.selected = null;
      closeInspector();
    }
  }
  if (state.mode === "station" && mode !== "station") {
    state.stationPolygonDraft = [];
    state.stationPolygonTarget = null;
  }
  state.mode = mode;
  state.selection = null;
  document.querySelectorAll(".mode").forEach(button => button.classList.toggle("active", button.dataset.mode === mode));
  document.getElementById("modeHint").textContent = modeNames[mode];
  canvas.classList.toggle("crosshair", mode === "station");
  if (mode === "line") {
    state.selected = null;
    state.stationEdgeAssignment = null;
    stationSchematic.hidden = true;
    showLineEditor();
    inspector.classList.add("open");
  }
  if (mode === "signal") {
    state.selected = null;
    state.signalDraft = null;
    state.stationEdgeAssignment = null;
    stationSchematic.hidden = true;
    showSignalSectionEditor();
    inspector.classList.add("open");
    railPanel.classList.remove("open");
  }
  if (mode === "operations") {
    state.selected = null; state.stationEdgeAssignment = null; stationSchematic.hidden = true;
    window.RailwayTimetable?.open(); inspector.classList.add("open");
  }
  if (mode === "access") {
    state.selected = null;
    stationSchematic.hidden = true;
    showAccessEditor();
    inspector.classList.add("open");
    railPanel.classList.remove("open");
  }
  draw();
}

function hitTest(x, y) {
  if (!state.topology) return null;
  if (state.mode === "line") {
    const node = nearestPoint(state.topology.nodes || [], x, y, 12);
    return node ? { kind: "line-node", item: node } : null;
  }
  if (state.mode === "switch") {
    const junction = nearestPoint(state.topology.junctions, x, y, 13);
    return junction ? { kind: "junction", item: junction } : null;
  }
  if (state.mode === "inspect") {
    const player = nearestPoint(state.live.players || [], x, y, 14);
    if (player) return { kind: "player", item: player };
    const train = nearestPoint(state.live.trains || [], x, y, 13);
    if (train) return { kind: "train", item: train };
    const station = hitStation(x, y);
    if (station) return { kind: "station", item: station };
  }
  if (state.mode === "section" || state.mode === "signal" || state.mode === "inspect") {
    const segment = nearestSegment(x, y, 10);
    if(state.mode==="inspect" && segment){
      const lines=(state.live.lines||[]).filter(l=>l.edgeIds.includes(segment.edgeId));
      if(lines.length===1)return {kind:"line",item:lines[0]};
    }
    return segment ? { kind: "segment", item: segment } : null;
  }
  return null;
}

function nearestPoint(items, x, y, threshold) {
  let best = null;
  let distance = threshold;
  for (const item of items) {
    if (item.dimension && item.dimension !== "minecraft:overworld") continue;
    const p = worldToScreen(item.x, item.z);
    const current = Math.hypot(p.x - x, p.y - y);
    if (current < distance) { distance = current; best = item; }
  }
  return best;
}

function nearestSegment(x, y, threshold) {
  let best = null;
  let bestDistance = threshold;
  for (const segment of state.topology.segments) {
    for (let index = 1; index < segment.points.length; index++) {
      const a = worldToScreen(segment.points[index - 1].x, segment.points[index - 1].z);
      const b = worldToScreen(segment.points[index].x, segment.points[index].z);
      const distance = pointSegmentDistance(x, y, a.x, a.y, b.x, b.y);
      if (distance < bestDistance) { bestDistance = distance; best = segment; }
    }
  }
  return best;
}

function hitStation(x, y) {
  for (const station of [...(state.live.stations || [])].reverse()) {
    const world = screenToWorld(x, y);
    if (pointInPolygon(world.x, world.z, station.polygon || rectanglePolygon(station))) return station;
  }
  return null;
}

function rectanglePolygon(station) {
  return [
    { x: station.minX, z: station.minZ }, { x: station.maxX, z: station.minZ },
    { x: station.maxX, z: station.maxZ }, { x: station.minX, z: station.maxZ },
  ];
}

function pointInPolygon(x, z, polygon) {
  let inside = false;
  for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
    const a = polygon[i], b = polygon[j];
    if ((a.z > z) !== (b.z > z) && x < (b.x - a.x) * (z - a.z) / (b.z - a.z) + a.x) inside = !inside;
  }
  return inside;
}

function pointSegmentDistance(px, py, x1, y1, x2, y2) {
  const dx = x2 - x1;
  const dy = y2 - y1;
  if (dx === 0 && dy === 0) return Math.hypot(px - x1, py - y1);
  const t = clamp(((px - x1) * dx + (py - y1) * dy) / (dx * dx + dy * dy), 0, 1);
  return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
}

canvas.addEventListener("pointerdown", event => {
  canvas.setPointerCapture(event.pointerId);
  const point = pointerPosition(event);
  state.pointer = point;
  state.drag = { start: point, viewX: state.view.x, viewY: state.view.y, moved: false };
  if (state.mode === "station") {
    canvas.classList.add("crosshair");
  } else {
    canvas.classList.add("dragging");
  }
});

canvas.addEventListener("pointermove", event => {
  const point = pointerPosition(event);
  state.pointer = point;
  const world = screenToWorld(point.x, point.y);
  document.getElementById("coordinates").textContent = `X ${world.x.toFixed(1)} · Z ${world.z.toFixed(1)}`;
  if (!state.drag) {
    if(state.mode==="operations")requestTimetableHoverDraw();
    else if(state.mode==="station" && state.stationPolygonDraft.length)draw();
    return;
  }
  const dx = point.x - state.drag.start.x;
  const dy = point.y - state.drag.start.y;
  if (Math.hypot(dx, dy) > 3) state.drag.moved = true;
  if (state.mode === "station") {
    draw();
    return;
  } else {
    state.view.x = state.drag.viewX + dx;
    state.view.y = state.drag.viewY + dy;
  }
  draw();
});

let timetableHoverFrame=0;
function requestTimetableHoverDraw(){
  if(timetableHoverFrame)return;
  timetableHoverFrame=requestAnimationFrame(()=>{timetableHoverFrame=0;if(state.mode==="operations")draw();});
}
canvas.addEventListener("pointerleave",()=>{state.pointer=null;if(state.mode==="operations")draw();});

canvas.addEventListener("pointerup", event => {
  const point = pointerPosition(event);
  if (state.mode === "operations") {
    if (state.drag && !state.drag.moved && event.button === 0) window.RailwayTimetable?.click(point);
    state.drag=null; canvas.classList.remove("dragging"); draw(); return;
  }
  canvas.classList.remove("dragging");
  if (!state.drag) return;
  if (state.mode === "station") {
    if (!state.drag.moved) addStationPolygonPoint(point);
  } else if (!state.drag.moved) {
    if (state.stationEdgeAssignment?.kind === "approach"
      || state.stationEdgeAssignment?.kind === "track" && state.stationEdgeAssignment.selecting) {
      if (state.stationEdgeAssignment.mode === "points") {
        if(event.button === 0) pickBerthPoint(point);
        state.drag=null; return;
      }
      const segment = nearestSegment(point.x, point.y, 12);
      if (segment) {
        if (state.stationEdgeAssignment.kind === "track") {
          toggleStationTrackEdge(segment.edgeId);
        } else {
          state.stationEdgeAssignment.edgeId = segment.edgeId;
          const button = document.getElementById(state.stationEdgeAssignment.buttonId);
          if (button) button.textContent = `轨道 ${shortId(segment.edgeId)}`;
        }
        state.drag = null;
        draw();
        return;
      }
    }
    if (state.mode === "signal" && event.button === 0 && state.signalDraft) {
      if (!state.signalPicker && state.signalDraft.endpointIds.length === 0) {
        const hit = nearestSignalPosition(point.x, point.y);
        if (hit) {
          const at = hit.segment.fromNodeId < hit.segment.toNodeId ? hit.fraction : 1-hit.fraction;
          const saved = (state.live.signalSections || []).find(section => section.spans?.some(s =>
              s.edgeId === hit.segment.edgeId && at >= Math.min(s.start,s.end) && at <= Math.max(s.start,s.end)));
          if (saved) { select("signalSection",saved); state.drag=null; return; }
        }
      }
      const id = pickSignalBoundary(point.x,point.y,!event.altKey);
      if (id) {
        const ids = state.signalDraft.endpointIds, index = ids.indexOf(id);
        if (index < 0) ids.push(id); else ids.splice(index,1);
        updateSignalEndpoints();
      }
      state.drag = null; draw(); return;
    }
    const hit = hitTest(point.x, point.y);
    if (hit) {
      if (state.mode === "line" && hit.kind === "line-node") {
        if (event.button === 0) {
          if (!state.lineEndpoints.delete(hit.item.id)) state.lineEndpoints.add(hit.item.id);
          updateLineCoverage();
        }
      } else {
        select(hit.kind, hit.item);
      }
    }
  }
  state.drag = null;
  draw();
});

canvas.addEventListener("contextmenu", event => {
  if (state.mode !== "operations") return;
  event.preventDefault(); window.RailwayTimetable?.context(pointerPosition(event));
});
canvas.addEventListener("pointercancel", () => { state.drag = null; canvas.classList.remove("dragging"); });
canvas.addEventListener("dblclick", event => {
  if (state.mode !== "station") return;
  event.preventDefault();
  if (state.stationPolygonDraft.length >= 2) {
    const last = state.stationPolygonDraft.at(-1);
    const previous = state.stationPolygonDraft.at(-2);
    if (Math.hypot(last.x - previous.x, last.z - previous.z) < 1 / Math.max(state.view.scale, .01) * 5) {
      state.stationPolygonDraft.pop();
    }
  }
  finishStationPolygon();
});
canvas.addEventListener("wheel", event => {
  event.preventDefault();
  zoomAt(event.offsetX, event.offsetY, Math.exp(-event.deltaY * 0.0015));
}, { passive: false });

function addStationPolygonPoint(screenPoint) {
  if (state.stationPolygonDraft.length >= 3) {
    const first = worldToScreen(state.stationPolygonDraft[0].x, state.stationPolygonDraft[0].z);
    if (Math.hypot(first.x - screenPoint.x, first.y - screenPoint.y) <= 10) {
      finishStationPolygon();
      return;
    }
  }
  const point = screenToWorld(screenPoint.x, screenPoint.y);
  state.stationPolygonDraft.push({ x: point.x, z: point.z });
  document.getElementById("modeHint").textContent = `多边形车站选区 · ${state.stationPolygonDraft.length} 点`;
  draw();
}

function finishStationPolygon() {
  if (state.stationPolygonDraft.length < 3) return;
  const polygon = state.stationPolygonDraft.map(point => ({ ...point }));
  state.stationPolygonDraft = [];
  const target = state.stationPolygonTarget;
  state.stationPolygonTarget = null;
  if (target) {
    const xs = polygon.map(point => point.x);
    const zs = polygon.map(point => point.z);
    setMode("inspect");
    select("station", {
      ...target,
      polygon,
      minX: Math.min(...xs), minZ: Math.min(...zs),
      maxX: Math.max(...xs), maxZ: Math.max(...zs),
    });
    document.getElementById("modeHint").textContent = modeNames.inspect;
    return;
  }
  createStationDraft(polygon);
  document.getElementById("modeHint").textContent = modeNames.station;
}

function createStationDraft(polygon) {
  const xs = polygon.map(point => point.x);
  const zs = polygon.map(point => point.z);
  const draft = {
    name: "",
    color: "#55C878",
    group: "",
    polygon,
    minX: Math.min(...xs), minZ: Math.min(...zs),
    maxX: Math.max(...xs), maxZ: Math.max(...zs),
    approaches: [], tracks: [],
  };
  select("stationDraft", draft);
}

window.addEventListener("keydown", event => {
  if (state.mode !== "station" || event.target instanceof HTMLInputElement || event.target instanceof HTMLSelectElement) return;
  if (event.key === "Enter") finishStationPolygon();
  if (event.key === "Escape") {
    state.stationPolygonDraft = [];
    if (state.stationPolygonTarget) setMode("inspect");
    draw();
  }
  if (event.key === "Backspace") { state.stationPolygonDraft.pop(); draw(); }
});

function zoomAt(x, y, factor) {
  const before = screenToWorld(x, y);
  state.view.scale = clamp(state.view.scale * factor, 0.01, 30);
  state.view.x = x - before.x * state.view.scale;
  state.view.y = y - before.z * state.view.scale;
  draw();
}

function centerOn(x, z, scale) {
  const rect = shell.getBoundingClientRect();
  state.view.scale = clamp(scale, .01, 30);
  state.view.x = rect.width / 2 - x * state.view.scale;
  state.view.y = rect.height / 2 - z * state.view.scale;
  draw();
}

function closeInspector() {
  endSignalPick();
  inspector.classList.remove("signal-editor");
  inspector.classList.remove("open");
  if (state.selected?.kind !== "station") stationSchematic.hidden = true;
  if (innerWidth > 760) inspector.innerHTML = `<div class="inspector-empty"><span>⌖</span><strong>未选择对象</strong></div>`;
  draw();
}

function pointerPosition(event) {
  const rect = canvas.getBoundingClientRect();
  return { x: event.clientX - rect.left, y: event.clientY - rect.top };
}

function notify(message, error = false) {
  toast.textContent = message;
  toast.className = `toast show ${error ? "error" : ""}`;
  clearTimeout(notify.timer);
  notify.timer = setTimeout(() => { toast.className = "toast"; }, 2600);
}

function shortId(value) {
  if (!value) return "无信号分区";
  return value.length > 18 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value;
}

function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>'"]/g, char => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "'": "&#39;", '"': "&quot;" })[char]);
}

function escapeAttr(value) { return escapeHtml(value); }
function clamp(value, min, max) { return Math.max(min, Math.min(max, value)); }
function hexAlpha(hex, alpha) {
  const value = String(hex || "#ffffff").replace("#", "");
  const r = parseInt(value.slice(0, 2), 16), g = parseInt(value.slice(2, 4), 16), b = parseInt(value.slice(4, 6), 16);
  return `rgba(${r},${g},${b},${alpha})`;
}

document.querySelectorAll(".mode").forEach(button => button.addEventListener("click", () => setMode(button.dataset.mode)));
document.getElementById("zoomIn").addEventListener("click", () => zoomAt(shell.clientWidth / 2, shell.clientHeight / 2, 1.35));
document.getElementById("zoomOut").addEventListener("click", () => zoomAt(shell.clientWidth / 2, shell.clientHeight / 2, 1 / 1.35));
document.getElementById("fitMap").addEventListener("click", fitMap);
document.getElementById("togglePanel").addEventListener("click", () => railPanel.classList.toggle("open"));
accessButton.addEventListener("click", () => setMode("access"));
document.getElementById("closeSchematic").addEventListener("click", () => {
  stationSchematic.hidden = true;
  const station = currentSelectedStation();
  if (station) focusStation(station);
});
document.getElementById("authForm").addEventListener("submit", event => {
  event.preventDefault();
  state.token = tokenInput.value.trim();
  localStorage.setItem("omiyasignals.token", state.token);
  connect();
});

new ResizeObserver(resizeCanvas).observe(shell);
resizeCanvas();
bootstrap();
