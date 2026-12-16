"use strict";

window.LineOverview = (() => {
  const el = id => document.getElementById(id);
  const panel = el("lineOverview"), plot = el("linePlot"), diagram = el("lineDiagram");
  const colors = ["#74cef5","#e7ac65","#9bd58c","#c39beb","#ec91ad","#7bd9c1"];
  let lineId = null, geometry, geometryKey, topology, selectedTrain = "", axisKey = "", serviceDay = null;
  let sectionId = null, preview = false, selection = null, signature = "", requestFrame = 0;
  let selectedTrip = "", timeZoom = 1;
  const viewport = el("lineMapViewport"), stage = el("lineMapStage");
  const emptyLayout = () => ({revision:0, stations:{}, sections:{}});
  let layoutDraft = null, saving = false, drag = null, zoom = 1, bounds = null;
  let highlightedEdges = new Set(), mapFrame = 0;
  const svg = (parent, tag, attrs, title) => {
    const node = document.createElementNS("http://www.w3.org/2000/svg",tag);
    for (const [key,value] of Object.entries(attrs)) node.setAttribute(key,value);
    parent.append(node);
    if (title) svg(node,"title",{}).textContent=title;
    return node;
  };
  function button(parent,label,click) {
    const b=document.createElement("button"); b.type="button"; b.className="secondary"; b.textContent=label;
    b.onclick=click; parent.append(b); return b;
  }
  function options(select,items,value) {
    const list=items.map(([key,label])=>new Option(label,key));
    select.replaceChildren(...list);
    if(items.some(([key])=>key===value))select.value=value;
  }
  function preference(key,value) {
    const storageKey="omiyasignals.line."+location.host+"."+lineId+"."+key;
    try { if(value===undefined)return localStorage.getItem(storageKey); localStorage.setItem(storageKey,value); } catch {}
  }
  function add(map,key,value) {
    if(!map.has(key))map.set(key,[]);
    map.get(key).push(value);
  }
  const stationW=248, stationH=136;
  const canonical=(seg,f)=>seg.fromNodeId<seg.toNodeId?f:1-f;
  function nodeKey(seg,f) {return f===0?seg.fromNodeId:f===1?seg.toNodeId:seg.edgeId+"#"+canonical(seg,f);}
  function getGeometry(line) {
    const key=JSON.stringify([line.id,line.edgeIds,line.endpointIds,(state.live.signalSections||[]).length,state.live.stations,state.live.layouts,(state.live.lines||[]).map(l=>[l.id,l.name,l.color,l.edgeIds])]);
    if(topology===state.topology && geometryKey===key)return geometry;
    geometryKey=key;topology=state.topology;
    const all=topology?.segments||[], ids=new Set(line.edgeIds), segments=all.filter(s=>ids.has(s.edgeId));
    const edges=new Map(),adj=new Map(),yards=[],owner=new Map(),ports=new Map(),links=[];
    for(const seg of segments){
      let edge=edges.get(seg.edgeId);
      if(!edge){
        edge={id:seg.edgeId,a:seg.fromNodeId,b:seg.toNodeId,length:0,parts:[]};
        edges.set(edge.id,edge);add(adj,edge.a,edge);add(adj,edge.b,edge);
      }
      edge.parts.push(seg);edge.length+=linePathLength(seg.points);
    }
    for(const edge of edges.values())edge.length=edge.parts[0].edgeLength||edge.length;
    for(const station of state.live.stations||[]){
      const parts=stationSegments(station);
      if(!parts.some(s=>ids.has(s.edgeId)))continue;
      const layout=stationLayout(parts,stationW,stationH,state.live.layouts?.[station.id]||emptyYard());
      const yard={station,parts,layout};
      yards.push(yard);
      for(const s of parts)if(ids.has(s.edgeId)&&!owner.has(s))owner.set(s,yard);
    }
    const width=Math.max(750,segments.length*9),height=Math.max(220,yards.length*35);
    const full=stationLayout(segments,width,height,emptyYard());
    const samples=new Map();
    for(const [s,yard] of owner){
      const points=full.get(s); if(points)for(const p of points)add(samples,yard,p);
    }
    for(const yard of yards){
      const pts=samples.get(yard)||[{x:0,y:0}];
      yard.center=pts.reduce((c,p)=>({x:c.x+p.x/pts.length,y:c.y+p.y/pts.length}),{x:0,y:0});
    }
    yards.sort((a,b)=>a.center.x-b.center.x||a.station.id.localeCompare(b.station.id));
    const baseX=Array.from(full.values()).reduce((min,pts)=>pts.reduce((m,p)=>Math.min(m,p.x),min),width/2);
    const baseY=Array.from(full.values()).reduce((min,pts)=>pts.reduce((m,p)=>Math.min(m,p.y),min),height/2);
    // Reserve horizontal space for entire station diagrams without changing their internal scale.
    const maxBaseX=Array.from(full.values()).reduce((max,pts)=>pts.reduce((m,p)=>Math.max(m,p.x),max),baseX);
    const sectionCount=(state.live.signalSections||[]).filter(s=>s.edgeIds.some(id=>ids.has(id))).length;
    const scale=Math.max(1,(420+72*sectionCount)/Math.max(1,maxBaseX-baseX));
    function precedingYards(x){
      let low=0,high=yards.length;
      while(low<high){const mid=Math.floor((low+high)/2);if(yards[mid].center.x<x)low=mid+1;else high=mid;}
      return low;
    }
    const world=p=>({x:45+(p.x-baseX)*scale+precedingYards(p.x)*(stationW+48),y:110+(p.y-baseY)*scale});
    yards.forEach((yard,i)=>{
      yard.baseX=45+(yard.center.x-baseX)*scale+i*(stationW+48); yard.baseY=world(yard.center).y-stationH/2;
      for(const s of yard.parts){
        const path=yard.layout.get(s);if(!path)continue;
        for(const [f,p] of [[s.startFraction??0,path[0]],[s.endFraction??1,path.at(-1)]])
          add(ports,nodeKey(s,f),{yard,p});
      }
    });
    const stationsByEdge=new Map();
    for(const yard of yards)for(const s of yard.parts)if(!stationsByEdge.has(s.edgeId))stationsByEdge.set(s.edgeId,yard.station);
    for(const other of state.live.lines||[]){
      if(other.id===line.id)continue;
      const otherIds=new Set(other.edgeIds), away=new Map();
      for(const s of all)if(otherIds.has(s.edgeId)&&!ids.has(s.edgeId)){
        if(!away.has(s.edgeId))away.set(s.edgeId,s);
      }
      const outgoing=new Map();
      for(const s of away.values()){add(outgoing,s.fromNodeId,s);add(outgoing,s.toNodeId,s);}
      for(const [node,exits] of outgoing)if(adj.has(node)){
        // Walk away from this junction to the first station on the other line.
        const queue=[node],seen=new Set(queue);let nextStation=null;
        const stationEdges=new Map();
        for(const st of state.live.stations||[])for(const track of st.tracks||[])for(const id of trackEdgeIds(track))stationEdges.set(id,st);
        const here=adj.get(node).map(e=>stationsByEdge.get(e.id)?.id);
        for(let i=0;i<queue.length&&!nextStation;i++)for(const s of outgoing.get(queue[i])||[]){
          const dest=stationEdges.get(s.edgeId);
          if(dest&&!here.includes(dest.id)){nextStation=dest;break;}
          const n=s.fromNodeId===queue[i]?s.toNodeId:s.fromNodeId;
          if(!seen.has(n)){seen.add(n);queue.push(n);}
        }
        links.push({node,other,nextStation});
      }
    }
    const axes=makeAxes(line,edges,adj,stationsByEdge);
    const outside=segments.filter(s=>!owner.has(s));
    const route=prepareLineRouting(outside,ports,nodeKey,s=>full.get(s)?.map(world));
    geometry={outside,edges,yards,ports,route,links,axes,stationsByEdge};
    return geometry;
  }

  // One continuous mileage axis per branch, including reconnecting chords and isolated loops.
  function makeAxes(line,edges,adj,stationsByEdge) {
    const visited=new Set(),used=new Set(),axes=[];
    const starts=[...line.endpointIds||[],...[...adj].filter(([,edges])=>edges.length===1).map(([n])=>n),...adj.keys()];
    for(const start of starts){
      if(visited.has(start)||!adj.has(start))continue;
      const parents=new Map(),queue=[start],ends=[];visited.add(start);
      for(let i=0;i<queue.length;i++){
        const node=queue[i];let children=0;
        for(const e of adj.get(node)){
          if(used.has(e.id))continue;
          used.add(e.id);const to=e.a===node?e.b:e.a,leg={e,from:node,to};
          if(visited.has(to)){ends.push({node,extra:leg});continue;}
          parents.set(to,leg);visited.add(to);queue.push(to);children++;
        }
        if(!children&&node!==start)ends.push({node});
      }
      let paths=ends.map(({node,extra})=>{
        const path=extra?[extra]:[];
        for(let n=node;parents.has(n);){const leg=parents.get(n);path.push(leg);n=leg.from;}
        path.reverse();return path;
      }).sort((a,b)=>b.length-a.length);
      if(queue.every(node=>adj.get(node).length===2)){
        // Unroll a ring once from its configured zero, instead of splitting it at the BFS meeting point.
        const ring=[];let node=start,previous=null;
        do {
          const edge=adj.get(node).find(e=>e!==previous);
          if(!edge)break;
          const to=edge.a===node?edge.b:edge.a;
          ring.push({e:edge,from:node,to});previous=edge;node=to;
        } while(node!==start && ring.length<=queue.length);
        paths=[ring];
      }
      const covered=new Set();
      for(const path of paths){
        if(!path.some(l=>!covered.has(l.e.id)))continue;
        let length=0;const legs=new Map(),stations=new Map();
        for(const leg of path){
          covered.add(leg.e.id);legs.set(leg.e.id,{...leg,at:length});
          const st=stationsByEdge.get(leg.e.id);
          if(st){const mid=length+leg.e.length/2;const range=stations.get(st.id)||{name:st.name,min:mid,max:mid};
            range.min=Math.min(range.min,mid);range.max=Math.max(range.max,mid);stations.set(st.id,range);}
          length+=leg.e.length;
        }
        const names=[...stations.values()].map(s=>s.name);
        const nodeLabel=n=>{const p=state.nodeById.get(n);return p?Math.round(p.x)+","+Math.round(p.z):shortId(n);};
        const key=path.at(-1).e.id+"@"+path.at(-1).to;
        axes.push({key,legs,length,stations,label:(names[0]||nodeLabel(start))+" → "+(names.length>1?names.at(-1):nodeLabel(path.at(-1).to))+" · "+(length/1000).toFixed(2)+" km"});
      }
    }
    return axes;
  }

  function yardPoint(yard,p){
    return yard.flipped?{x:stationW-p.x,y:stationH-p.y}:p;
  }
  function portPoint(port){
    const p=yardPoint(port.yard,port.p);return {x:port.yard.x+p.x,y:port.yard.y+p.y};
  }
  function rotated(yard){
    if(!yard.flipped)return yard.layout;
    const layout=new Map();
    for(const [s,pts] of yard.layout)layout.set(s,pts.map(p=>yardPoint(yard,p)));
    layout.handles=new Map();layout.continuations=yard.layout.continuations.map(pair=>pair.map(p=>yardPoint(yard,p)));
    return layout;
  }
  function chartText(parent,x,y,value,anchor="start"){
    svg(parent,"text",{x,y,"text-anchor":anchor}).textContent=value;
  }
  const coords=points=>points.map(p=>p.x+","+p.y).join(" ");
  function describeSection(id,spanAspect){
    const section=state.live.signalSections.find(s=>s.id===id);
    if(!section)return "";
    const aspect=section.closed||section.emergency||section.valid===false?9:spanAspect??signalAspect(section);
    return section.name+" · "+aspectName(aspect)+" · "+(section.occupied?"占用":"空闲")+(section.closed?" · 封锁":"");
  }
  function renderMap(g,highlight,layout){
    diagram.replaceChildren();const root=svg(diagram,"svg",{role:"img","aria-label":"全线八向图"});
    let minX=Infinity,minY=Infinity,maxX=0,maxY=0;
    for(const yard of g.yards){
      const offset=layout.stations[yard.station.id];
      yard.x=yard.baseX+(offset?.x||0);yard.y=yard.baseY+(offset?.y||0);
      yard.flipped=preference("rotate."+yard.station.id)==="1";
    }
    const spans=new Map(),nodes=new Map(),joins=new Map();
    const connectors=svg(root,"g",{"aria-hidden":"true",fill:"none",stroke:"#94a4af","stroke-width":3});
    for(const sec of state.live.signalSections||[])for(const span of sec.spans||[])add(spans,span.edgeId,{sec,span});
    const placement=JSON.stringify(g.yards.map(y=>[y.x,y.y,y.flipped]));
    if(g.placement!==placement){
      g.portPoints=new Map();
      for(const [key,ports] of g.ports)g.portPoints.set(key,ports.map(portPoint));
      g.paths=g.route(g.portPoints);
      g.placement=placement;
    }
    const {paths,portPoints}=g;
    for(const s of g.outside){
      const path=paths.get(s);
      if(!path?.length)continue;
      if((s.startFraction??0)===0)nodes.set(s.fromNodeId,path[0]);
      if((s.endFraction??1)===1)nodes.set(s.toNodeId,path.at(-1));
      for(const p of path){minX=Math.min(minX,p.x);minY=Math.min(minY,p.y);maxX=Math.max(maxX,p.x);maxY=Math.max(maxY,p.y);}
      const start=s.startFraction??0,end=s.endFraction??1;
      const coverage=(spans.get(s.edgeId)||[]).map(({sec,span})=>{
        const a=canonical(s,span.start),b=canonical(s,span.end);
        return {sec,span,lo:Math.max(start,Math.min(a,b)),hi:Math.min(end,Math.max(a,b))};
      }).filter(item=>item.lo<item.hi);
      const cuts=[...new Set([start,end,...coverage.flatMap(r=>[r.lo,r.hi])])].sort((a,b)=>a-b);
      for(let i=1;i<cuts.length;i++){
        const lo=cuts[i-1],hi=cuts[i],base=clipLinePath(path,(lo-start)/(end-start),(hi-start)/(end-start));
        if(!base.length)continue;
        const active=coverage.filter(r=>r.lo<hi && r.hi>lo);
        if(active.length>1)active.sort((a,b)=>Number(a.sec.id===sectionId)-Number(b.sec.id===sectionId));
        if(!active.length)active.push({});
        for(const {sec,span} of active){
          const dy=sec?layout.sections[sec.id]||0:0;
          const part=base.map(p=>({x:p.x,y:p.y+dy}));
          for(const p of part){minY=Math.min(minY,p.y-5);maxY=Math.max(maxY,p.y+5);}
          for(const [f,p] of [[lo,base[0]],[hi,base.at(-1)]]){
            const key=nodeKey(s,f);
            if(!joins.has(key))joins.set(key,{p,low:dy,high:dy});
            const joint=joins.get(key);
            joint.low=Math.min(joint.low,dy);joint.high=Math.max(joint.high,dy);
            if(g.ports.has(key)){joint.low=Math.min(joint.low,0);joint.high=Math.max(joint.high,0);}
          }
          const selected=highlight.has(s.edgeId);
          svg(root,"polyline",{points:coords(part),fill:"none",stroke:selected?"#89e3ff":"#94a4af","stroke-width":selected?8:3});
          if(!sec)continue;
          const desc=describeSection(sec.id,span.aspect),color=aspectColor(sec.closed||sec.emergency||sec.valid===false?9:span.aspect??signalAspect(sec));
          svg(root,"polyline",{points:coords(part),stroke:color,"stroke-width":sectionId===sec.id?6:3,fill:"none"});
          for(const [f,p] of [[lo,part[0]],[hi,part.at(-1)]]){
            // Only mark real interval boundaries; adjacent rail edges are not signal boundaries.
            const isCut=(sec.endpointIds?.length?sec.endpointIds:[sec.startNodeId,sec.endNodeId]).filter(Boolean).some(id=>{const cut=signalCut(id);return cut?cut.edgeId===s.edgeId&&Math.abs(cut.fraction-canonical(s,f))<1e-5:id===nodeKey(s,f);});
            if(isCut)svg(root,"line",{x1:p.x,x2:p.x,y1:p.y-5,y2:p.y+5,stroke:color,"stroke-width":2});
          }
          const hit=svg(root,"polyline",{points:coords(part),stroke:"transparent","stroke-width":13,fill:"none",class:"interactive","data-section-id":sec.id},desc);
          hit.onclick=()=>{sectionId=sec.id;el("lineSelection").textContent=desc;el("lineIntervals").value=sec.id;};
        }
      }
    }
    for(const [key,{p,low,high}] of joins){
      if(low!==high)svg(connectors,"line",{x1:p.x,x2:p.x,y1:p.y+low,y2:p.y+high});
      if(nodes.has(key))nodes.set(key,{x:p.x,y:p.y+low});
    }
    for(const yard of g.yards){
      minX=Math.min(minX,yard.x);minY=Math.min(minY,yard.y-20);
      maxX=Math.max(maxX,yard.x+stationW);maxY=Math.max(maxY,yard.y+stationH+18);
      const group=document.createElement("div");group.className="line-yard";group.style.left=yard.x+"px";group.style.top=yard.y+"px";diagram.append(group);
      group.dataset.stationId=yard.station.id;
      const inspect=()=>{if(!layoutDraft){setMode("inspect");select("station",yard.station);}};
      button(group,yard.station.name,inspect);
      const flip=button(group,"↻",()=>{const key="rotate."+yard.station.id;preference(key,preference(key)==="1"?"0":"1");update(true);});
      flip.title="旋转站场 180°";flip.setAttribute("aria-label","旋转"+yard.station.name+" 180°");
      const canvas=document.createElement("canvas");group.append(canvas);
      const ratio=Math.min(6,Math.max(1,(devicePixelRatio||1)*zoom));canvas.width=Math.round(stationW*ratio);canvas.height=Math.round(stationH*ratio);
      const ctx=canvas.getContext("2d");ctx.setTransform(ratio,0,0,ratio,0,0);
      const layout=rotated(yard);
      paintStationTracks(ctx,yard.station,yard.parts,layout,{width:stationW,height:stationH},ratio,{highlight});
      if(sectionId)for(const part of yard.parts)for(const {sec,span} of spans.get(part.edgeId)||[]){
        if(sec.id!==sectionId)continue;
        const a=canonical(part,span.start),b=canonical(part,span.end);
        const start=part.startFraction??0,end=part.endFraction??1,path=layout.get(part);
        if(!path || Math.max(a,b)<=start || Math.min(a,b)>=end)continue;
        const portion=clipLinePath(path,Math.max(0,(Math.min(a,b)-start)/(end-start)),Math.min(1,(Math.max(a,b)-start)/(end-start)));
        ctx.beginPath();portion.forEach((p,i)=>i?ctx.lineTo(p.x,p.y):ctx.moveTo(p.x,p.y));ctx.strokeStyle=aspectColor(signalAspect(sec));ctx.lineWidth=4;ctx.stroke();
      }
      canvas.onclick=inspect;
    }
    const links=el("lineLinks");links.replaceChildren();
    const linkRows=new Map();
    for(const {node,other,nextStation} of g.links){
      const p=nodes.get(node)||portPoints.get(node)?.[0];
      const label="往 "+other.name+(nextStation?" · "+nextStation.name:"");
      const go=()=>{
        const train=selectedTrain,day=serviceDay,cycle=el("lineCycle").value;
        const route=RailwayTimetable.overview().snapshot?.services.find(s=>s.trainNumber===train)?.route;
        select("line",other);selectedTrain=train;serviceDay=day;el("lineCycle").value=cycle;
        if(train){
          const snap=RailwayTimetable.overview().snapshot;
          const version=snap?.runs.find(r=>r.trainNumber===train)?.route||[...snap?.previousPublications||[],...snap?.routes||[]].find(r=>r.id===route && r.published);
          if(version){
            const candidates=getGeometry(other).axes.map(axis=>({axis,count:version.steps.filter(s=>axis.legs.has(s.edgeId)).length}));
            candidates.sort((a,b)=>b.count-a.count);
            if(candidates[0]?.count)axisKey=candidates[0].axis.key;
          }
        }
        update(true);
      };
      if(p){
        const level=linkRows.get(node)||0;linkRows.set(node,level+1);
        const yard=g.ports.get(node)?.[0].yard;
        const y=(yard?yard.y-25:p.y-29)-level*18,x=p.x+Math.abs(p.y-y)+12;
        minX=Math.min(minX,p.x);minY=Math.min(minY,y-12);
        const mark=svg(root,"g",{class:"interactive"},label);mark.onclick=go;
        svg(mark,"polyline",{points:coords([p,{x:x-12,y},{x,y}]),fill:"none",stroke:other.color||"#80b9e3","stroke-width":2});
        chartText(mark,x+4,y+3,label);maxX=Math.max(maxX,x+label.length*14+12);
      }
      button(links,label,go);
    }
    const intervalSelect=el("lineIntervals"),entries=(state.live.signalSections||[]).filter(sec=>sec.edgeIds.some(id=>g.edges.has(id)));
    options(intervalSelect,[["","选择信号区间"],...entries.map(sec=>[sec.id,describeSection(sec.id)])],sectionId||"");
    intervalSelect.hidden=!entries.length;
    const left=Number.isFinite(minX)?minX-20:0,top=Number.isFinite(minY)?minY-12:0;
    const w=Math.max(440,maxX-left+24),h=Math.max(170,maxY-top+16);
    root.setAttribute("viewBox",[left,top,w,h].join(" "));
    for(const yard of diagram.querySelectorAll(".line-yard")){
      yard.style.left=(parseFloat(yard.style.left)-left)+"px";yard.style.top=(parseFloat(yard.style.top)-top)+"px";
    }
    root.setAttribute("width",w);root.setAttribute("height",h);diagram.style.width=w+"px";diagram.style.height=h+"px";
    const old=bounds;
    bounds={left,top,w,h,padX:viewport.clientWidth,padY:viewport.clientHeight};
    sizeStage();
    // Reframing the SVG after moving its outermost object must not move the camera.
    if(old){
      viewport.scrollLeft+=bounds.padX-old.padX+(old.left-left)*zoom;
      viewport.scrollTop+=bounds.padY-old.padY+(old.top-top)*zoom;
    }else{
      viewport.scrollLeft=bounds.padX;
      viewport.scrollTop=bounds.padY-Math.max(0,(viewport.clientHeight-h*zoom)/2);
    }
  }

  const daySeconds=86400;
  function sizeStage(){
    diagram.style.left=bounds.padX+"px";diagram.style.top=bounds.padY+"px";
    diagram.style.transform="scale("+zoom+")";
    stage.style.width=Math.ceil(bounds.w*zoom+2*bounds.padX)+"px";
    stage.style.height=Math.ceil(bounds.h*zoom+2*bounds.padY)+"px";
    el("lineScale").textContent=Math.round(zoom*100)+"%";
  }
  function redrawMap(){
    if(mapFrame)return;
    mapFrame=requestAnimationFrame(()=>{
      mapFrame=0;
      const line=state.live.lines?.find(l=>l.id===lineId);
      if(line&&!panel.hidden)renderMap(getGeometry(line),highlightedEdges,layoutDraft||line.layout||emptyLayout());
    });
  }
  function zoomAt(next,x,y){
    if(!bounds||drag)return;
    next=Math.max(.25,Math.min(6,next));
    if(next===zoom)return;
    const u=(viewport.scrollLeft+x-bounds.padX)/zoom,v=(viewport.scrollTop+y-bounds.padY)/zoom;
    zoom=next;sizeStage();
    viewport.scrollLeft=bounds.padX+u*zoom-x;viewport.scrollTop=bounds.padY+v*zoom-y;
    redrawMap();
  }
  viewport.addEventListener("wheel",e=>{
    e.preventDefault();
    const r=viewport.getBoundingClientRect();
    const pixels=e.deltaY*(e.deltaMode===1?16:e.deltaMode===2?viewport.clientHeight:1);
    zoomAt(zoom*Math.exp(-pixels*.0015),e.clientX-r.left-viewport.clientLeft,e.clientY-r.top-viewport.clientTop);
  },{passive:false});
  el("lineScale").onclick=()=>zoomAt(1,viewport.clientWidth/2,viewport.clientHeight/2);
  el("lineLayoutEdit").onclick=()=>{
    if(state.session.readOnly||saving)return;
    const line=state.live.lines.find(l=>l.id===lineId);
    if(!line)return;
    layoutDraft=layoutDraft?null:structuredClone(line.layout||emptyLayout());
    update(true);
  };
  el("lineLayoutSave").onclick=async()=>{
    if(!layoutDraft||saving||state.session.readOnly)return;
    const draft=layoutDraft,id=lineId;
    saving=true;update(true);
    try{
      const saved=await api("/api/v1/line-layout",{method:"POST",body:JSON.stringify({...draft,lineId:id})});
      const line=state.live.lines.find(l=>l.id===id);
      if(line)line.layout=saved;
      if(layoutDraft===draft)layoutDraft=null;
      await loadState();notify("全线八向图布局已保存");
    }catch(error){notify(error.message,true);}
    finally{saving=false;update(true);}
  };
  viewport.addEventListener("pointerdown",e=>{
    if(!bounds||drag||saving||e.button!==0||!stage.contains(e.target))return;
    if(e.target.closest(".line-yard button+button"))return;
    const station=e.target.closest("[data-station-id]")?.dataset.stationId;
    const section=e.target.closest("[data-section-id]")?.dataset.sectionId;
    if(e.target.closest("button,.interactive,canvas")&&!(layoutDraft&&(station||section)))return;
    const kind=layoutDraft&&!state.session.readOnly?(station?"stations":section?"sections":"pan"):"pan";
    const id=station||section;
    drag={pointer:e.pointerId,kind,id,initial:layoutDraft?.[kind]?.[id],
      x:e.clientX,y:e.clientY,left:viewport.scrollLeft,top:viewport.scrollTop};
    viewport.setPointerCapture(e.pointerId);
  });
  function movePointer(e){
    if(!drag||drag.pointer!==e.pointerId)return;
    const dx=e.clientX-drag.x,dy=e.clientY-drag.y;
    if(drag.kind==="pan"){
      viewport.scrollLeft=drag.left-dx;viewport.scrollTop=drag.top-dy;return;
    }
    if(!layoutDraft||state.session.readOnly)return;
    const coord=value=>Math.max(-1000000,Math.min(1000000,Math.round(value)));
    if(drag.kind==="stations"){
      const x=coord((drag.initial?.x||0)+dx/zoom),y=coord((drag.initial?.y||0)+dy/zoom);
      if(x||y)layoutDraft.stations[drag.id]={x,y};else delete layoutDraft.stations[drag.id];
    }else{
      const y=coord((drag.initial||0)+dy/zoom);
      if(y)layoutDraft.sections[drag.id]=y;else delete layoutDraft.sections[drag.id];
    }
    redrawMap();
  }
  viewport.addEventListener("pointermove",movePointer);
  viewport.addEventListener("pointerup",e=>{
    if(drag?.pointer!==e.pointerId)return;
    movePointer(e);drag=null;
  });
  viewport.addEventListener("lostpointercapture",e=>{
    if(drag?.pointer!==e.pointerId)return;
    if(layoutDraft && drag.kind!=="pan"){
      if(drag.initial===undefined)delete layoutDraft[drag.kind][drag.id];
      else layoutDraft[drag.kind][drag.id]=drag.initial;
      redrawMap();
    }
    drag=null;
  });
  const clock=t=>{const s=Math.floor(t)%daySeconds;return [Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(n=>String(n).padStart(2,"0")).join(":");};
  function timeLabel(t,day){
    const offset=Math.floor(t/daySeconds)-day;
    return (offset?(offset>0?"+":"")+offset+"日 ":"")+clock(t);
  }
  function collectSeries(g,snap,draft,day,round) {
    const available=new Map([...snap.previousPublications||[],...snap.routes.filter(r=>r.published)].map(r=>[r.id,r]));
    const series=[],dispatched=new Set();
    function push(route,train,key,base,kind,cycle=0,run=null,manualDeparture=false){
      if(!route||!route.steps.some(s=>g.edges.has(s.edgeId)))return;
      series.push({route,train,key,base,kind,cycle,run,manualDeparture});
    }
    for(const r of snap.runs){
      dispatched.add(r.service+"@"+Math.floor(r.departure/daySeconds));
      const times=(r.actual||[]).filter(a=>a.cycle===round);
      // Completed records are emitted on departure. Include the current arrival during station work.
      if(r.cycle===round&&r.arrived>=0)times.push({step:r.step,arrived:r.arrived});
      const base=r.departure+(r.cycleOffset||0),step=r.route.steps.at(-1);
      const scheduled=round===r.cycle && !r.route.untimed && !r.pathOnly;
      const inDay=Math.floor(r.departure/daySeconds)===day || scheduled && base< (day+1)*daySeconds && base+(step?.departureOffsetSeconds||0)>=day*daySeconds
        || times.some(a=>(a.departed>=day*daySeconds || a.arrived>=day*daySeconds) && a.arrived<(day+1)*daySeconds);
      if(!inDay)continue;
      if(scheduled)push(r.route,r.trainNumber,r.id,base,"运行版本",round,r);
      if(times.length)push(r.route,r.trainNumber,r.id,0,"实绩",round,r);
      if(!scheduled&&!times.length&&r.cycle===round)push(r.route,r.trainNumber,r.id,base,"无时刻",round,r);
    }
    for(const s of snap.services){
      const route=available.get(s.route);
      const local=draft?.id===s.route?draft:null;
      for(const [version,kind] of [[route,"计划"],[local,"草稿"]]){
        if(!version)continue;
        const loop=version.steps.find(step=>step.action==="LOOP");
        if(round&&(!loop||s.maxCycles>0&&round>=s.maxCycles))continue;
        const period=loop?Math.max(s.minimumCycleInterval||0,loop.departureOffsetSeconds-(version.steps[loop.loopTo]?.offsetSeconds||0)):0;
        const shift=period*round;
        const last=version.steps.at(-1)?.departureOffsetSeconds||0;
        const startOffset=shift+(round&&loop?version.steps[loop.loopTo].offsetSeconds:0);
        const firstDay=version.untimed?Math.max(s.effectiveDay,day):Math.max(s.effectiveDay,Math.ceil((day*daySeconds-s.departureSecond-shift-last)/daySeconds));
        const lastDay=day-Math.floor((s.departureSecond+startOffset)/daySeconds);
        const days=new Set([day]);
        for(let d=firstDay;d<=Math.min(lastDay,s.finalDay,day);d++)days.add(d);
        for(const d of days){
          if(d<s.effectiveDay||d>s.finalDay)continue;
          if(!s.daily&&d!==s.effectiveDay || !(s.operatingDays&(1<<(d%7))) || kind==="计划"&&dispatched.has(s.id+"@"+d))continue;
          if(kind==="草稿"&&d!==day)continue;
          const base=d*daySeconds+Math.max(0,s.departureSecond)+shift;
          if(d<day&&(base>=(day+1)*daySeconds || version.untimed))continue;
          push(version,s.trainNumber,s.id+"@"+d,base,kind==="计划"&&version.untimed?"无时刻":kind,round,null,s.departureSecond<0);
        }
      }
    }
    if(draft && !series.some(r=>r.route===draft) && !round)push(draft,draft.name||"新路径","draft",day*daySeconds,"草稿相对时刻");
    return series;
  }
  function mileage(axis,step,g){
    const leg=axis.legs.get(step.edgeId);
    if(leg)return leg.at+leg.e.length*(step.fromNodeId===leg.from?step.position:1-step.position);
    const station=g.edges.has(step.edgeId)&&g.stationsByEdge.get(step.edgeId),range=station&&axis.stations.get(station.id);
    return range?(range.min+range.max)/2:null;
  }
  function chartPoints(series,axis,g){
    const {route,cycle,run}=series,points=[];
    const acts=series.kind==="实绩"?new Map((run.actual||[]).filter(a=>a.cycle===cycle).map(a=>[a.step,a])):null;
    if(acts&&run.cycle===cycle&&run.arrived>=0&&!acts.has(run.step))acts.set(run.step,{arrived:run.arrived});
    if(!acts&&(route.untimed||series.kind==="无时刻"))return points;
    const first=cycle?(route.steps.find(s=>s.action==="LOOP")?.loopTo||0):0;
    let cut=true;
    const controls=new Set(RailwayTimetable.controlPoints(route.steps));
    route.steps.forEach((step,i)=>{
      if(i<first)return;
      const meters=mileage(axis,step,g);
      if(meters===null){cut=true;return;}
      if(!controls.has(i))return;
      const a=acts?.get(i);
      if(acts&&!a){cut=true;return;}
      const arrival=a?a.arrived:series.base+step.offsetSeconds,departure=a?a.departed:series.base+(step.departureOffsetSeconds??step.offsetSeconds);
      for(const [field,t] of [["opArrival",arrival],["opLeave",departure]]){
        if(t==null||t<0)continue;
        points.push({t,meters,field,i,step,cut});cut=false;
      }
    });
    return points;
  }
  const departure = s=>s.run?s.run.departure+(s.run.cycleOffset||0):s.base;
  function tripLabel(s,day){
    if(s.kind==="草稿相对时刻")return "相对时刻";
    if(!s.run&&s.kind==="无时刻"&&s.manualDeparture)return "调度发车";
    return timeLabel(departure(s),day);
  }
  function plotAxes(axis,min,max,day,trainCount){
    const rows=[...axis.stations.values()].map(s=>({name:s.name,meters:(s.min+s.max)/2})).sort((a,b)=>b.meters-a.meters);
    if(!rows.length)for(const meters of [axis.length,axis.length/2,0])rows.push({name:"",meters});
    const scroll=document.createElement("div");
    scroll.className="line-scroll";plot.append(scroll);
    const left=Math.min(220,Math.max(110,...rows.map(row=>row.name.length*12+68)));
    const width=Math.max(440,(plot.clientWidth-left)*timeZoom);
    const h=Math.max(300,rows.length*29+90,Math.min(540,trainCount*22+195));
    const labels=svg(scroll,"svg",{width:left,height:h,class:"line-stations"});
    const chart=svg(scroll,"svg",{width,height:h,role:"img","aria-label":"列车运行图，横轴运营时间，纵轴线路里程"});
    const grid=(x1,y1,x2,y2)=>svg(chart,"line",{x1,y1,x2,y2,stroke:"#303b45"});
    const y=m=>h-52-m/(axis.length||1)*(h-84);
    chartText(labels,10,16,"线路里程 / km");
    let lastY=10;
    rows.forEach(({name,meters},i)=>{
      const py=y(meters),ly=Math.min(h-45-18*(rows.length-i-1),Math.max(py,lastY+18));
      lastY=ly;
      grid(0,py,width-58,py);
      svg(labels,"line",{x1:left-14,y1:ly,x2:left,y2:py,stroke:"#617483"});
      const text=svg(labels,"text",{x:left-18,y:ly+4,"text-anchor":"end"});
      const km=" "+(meters/1000).toFixed(2);
      text.textContent=name+km;
      let n=name.length;
      while(n>0 && text.getComputedTextLength()>left-24)text.textContent=name.slice(0,--n)+"…"+km;
      if(n<name.length)svg(text,"title",{}).textContent=name+km;
    });
    if(max===min){min=Math.max(0,min-60);max+=60;}
    const ticks=[1,5,10,30,60,120,300,600,900,1800,3600,7200,14400,21600,86400];
    const tick=ticks.find(t=>Math.ceil((max-min)/t)+1<=(width-112)/103)||Math.ceil((max-min)/2/daySeconds)*daySeconds;
    const start=Math.floor(min/tick)*tick,end=Math.ceil(max/tick)*tick;
    const x=t=>54+(t-start)/(end-start)*(width-112);
    for(let t=start;t<=end;t+=tick){
      grid(x(t),23,x(t),h-42);
      chartText(chart,x(t),h-24,timeLabel(t,day),"middle");
    }
    chartText(chart,width/2,h-6,"运营时间","middle");
    return {chart,x,y,scroll};
  }
  function renderChart(series,g,axis,day){
    const previous=plot.querySelector(".line-scroll");
    const center=previous?(previous.scrollLeft+previous.clientWidth/2)/previous.scrollWidth:.5;
    const oldLegendTop=plot.querySelector(".line-legend")?.scrollTop||0;
    plot.replaceChildren();const detail=el("lineDetail");detail.replaceChildren();
    if(!axis){plot.textContent="当前线路尚无可定位的轨道。";return;}
    const matching=series.filter(s=>s.route.steps.some(step=>mileage(axis,step,g)!==null)).sort((a,b)=>departure(a)-departure(b));
    const trains=[...new Set(matching.map(s=>s.train))];
    options(el("lineTrain"),[["","全部车次"],...[...new Set([...trains,...(selectedTrain?[selectedTrain]:[])])].map(n=>[n,n])],selectedTrain);
    const byTrain=matching.filter(s=>!selectedTrain||s.train===selectedTrain);
    const trips=new Map();
    for(const s of byTrain)if(!trips.has(s.key))trips.set(s.key,s.train+" · "+tripLabel(s,day)+" · "+s.route.name);
    if(!trips.has(selectedTrip))selectedTrip="";
    options(el("lineTrip"),[["","全部班次"],...trips],selectedTrip);
    el("lineAll").hidden=!selectedTrain&&!selectedTrip;
    el("lineTimeReset").textContent=timeZoom*100+"%";
    el("lineTimeOut").disabled=timeZoom===1;
    el("lineTimeIn").disabled=timeZoom===16;
    const show=byTrain.filter(s=>!selectedTrip||s.key===selectedTrip);
    const lines=show.map(s=>({s,pts:chartPoints(s,axis,g)}));
    const empty=show.filter(s=>s.route.untimed||s.kind==="无时刻");
    if(empty.length)detail.textContent=[...new Set(empty.map(s=>s.train))].join("、")+" · 无时刻，只显示已记录的实际到发。";
    let min=Infinity,max=-Infinity;
    for(const {pts} of lines)for(const p of pts){min=Math.min(min,p.t);max=Math.max(max,p.t);}
    if(!Number.isFinite(min)){plot.textContent="此运营日与经由暂无到发时刻。";return;}
    const {chart,x,y,scroll}=plotAxes(axis,min,max,day,lines.length);
    if(previous)scroll.scrollLeft=center*scroll.scrollWidth-scroll.clientWidth/2;
    function pick(s,p){
      selectedTrain=s.train;selectedTrip=s.key;
      selection={key:s.key,kind:s.kind,index:p?.i,field:p?.field};
      update(true);
      if(p && !state.session.readOnly && !s.run && !s.route.untimed)editPoint(s,p);
    }
    const legend=document.createElement("div");legend.className="line-legend";plot.append(legend);
    const colorByTrain=new Map(trains.map((train,i)=>[train,colors[i]||"hsl("+Math.round(i*137.508%360)+" 68% 72%)"]));
    const comparisons=new Set(lines.filter(({s})=>s.kind==="实绩"||s.kind.startsWith("草稿")).map(({s})=>s.key));
    for(const {s,pts} of lines){
      if(!pts.length)continue;
      const draft=s.kind.startsWith("草稿"),color=colorByTrain.get(s.train),actual=s.kind==="实绩";
      let d="";
      for(const p of pts)d+=(p.cut?"M":"L")+x(p.t)+","+y(p.meters)+" ";
      const label=s.train+" · "+tripLabel(s,day)+" · "+s.kind+" v"+s.route.revision;
      const path=svg(chart,"path",{d,fill:"none",stroke:color,"stroke-width":actual?3:2,"stroke-dasharray":draft?"7 4":actual?"2 3":"none",class:"interactive"},label+" · "+s.route.name);
      if(!actual&&!draft&&comparisons.has(s.key))path.setAttribute("opacity",".55");
      path.onclick=()=>pick(s,null);
      const selected=selection?.key===s.key && selection.kind===s.kind;
      const b=button(legend,label,()=>pick(s,null));
      b.style.borderLeftColor=color;b.title=s.route.name;b.setAttribute("aria-pressed",String(selected));
      for(const p of pts){
        const point=svg(chart,p.field==="opArrival"?"circle":"rect",p.field==="opArrival"?
          {cx:x(p.t),cy:y(p.meters),r:5,fill:color}:{x:x(p.t)-3,y:y(p.meters)-3,width:6,height:6,fill:color,stroke:"#0c1319"},
          label+" · "+(p.step.station||"经由点")+" · "+(p.field==="opArrival"?"到 ":"发 ")+timeLabel(p.t,day));
        point.setAttribute("class","interactive");point.onclick=()=>pick(s,p);
      }
      if(selected){
        const p=pts.find(p=>p.i===selection.index&&p.field===selection.field);
        const track=(state.live.stations||[]).find(st=>st.id===p?.step.stationId)?.tracks?.find(t=>t.id===p.step.trackId);
        detail.textContent=[label,s.route.name,p?.step.station,track?.name,p?(p.field==="opArrival"?"到 ":"发 ")+timeLabel(p.t,day):null].filter(Boolean).join(" · ");
        if(p){
          svg(chart,"circle",{cx:x(p.t),cy:y(p.meters),r:9,fill:"none",stroke:"#fff","pointer-events":"none"});
          for(const other of lines){
            if(other.s.key!==s.key||other.s===s)continue;
            const corresponding=other.pts.find(q=>q.i===p.i&&q.field===p.field&&q.step.edgeId===p.step.edgeId);
            if(corresponding)detail.textContent+=" · "+other.s.kind+" "+timeLabel(corresponding.t,day);
          }
        }
      }
    }
    legend.scrollTop=oldLegendTop;
  }
  function editPoint(s,p){
    const id=lineId,axis=axisKey,day=serviceDay,pointSelection=selection;
    const target=RailwayTimetable.locate(s.route,p.i,p.field);
    if(target){lineId=id;axisKey=axis;serviceDay=day;selectedTrain=s.train;selection=pointSelection;preview=true;panel.hidden=false;update(true);}
  }
  function update(force=false){
    if(panel.hidden||!lineId)return;
    if(force)signature="";
    if(requestFrame)return;
    requestFrame=requestAnimationFrame(()=>{requestFrame=0;if(!panel.hidden)render();});
  }
  function render(){
    const line=(state.live.lines||[]).find(l=>l.id===lineId);if(!line){close();return;}
    const g=getGeometry(line),info=RailwayTimetable.overview(),snap=info.snapshot;
    const axis=g.axes.find(a=>a.key===axisKey)||g.axes[0];
    el("lineTitle").textContent=line.name;el("lineEdit").hidden=!!state.session.readOnly;
    if(state.session.readOnly)layoutDraft=null;
    el("lineLayoutEdit").hidden=!!state.session.readOnly;
    el("lineLayoutEdit").textContent=layoutDraft?"取消编辑":"编辑布局";
    el("lineLayoutEdit").disabled=saving;
    el("lineLayoutSave").hidden=!layoutDraft;el("lineLayoutSave").disabled=saving;
    el("lineLayoutHint").hidden=!layoutDraft;viewport.classList.toggle("editing",!!layoutDraft);
    const day=serviceDay??Math.floor((snap?.seconds||0)/daySeconds);
    if(document.activeElement!==el("lineDay"))el("lineDay").value=day+1;
    const draft=preview && (info.modified || !info.draft?.published)?info.draft:null,round=Math.max(0,(Number(el("lineCycle").value)||1)-1);
    const series=snap?collectSeries(g,snap,draft,day,round):[];
    const digest=JSON.stringify([geometryKey,line.layout?.revision,!!layoutDraft,topology?.revision,axis?.key,day,round,selectedTrain,sectionId,plot.clientWidth,
      state.live.signalSections,state.live.activeStationRoutes,state.live.sections,state.live.waysideHeads,
      series.map(s=>[s.key,s.train,s.base,s.kind,s.route.revision,s.kind==="实绩"?[s.run.actual,s.run.step,s.run.arrived]:null]),draft,selection,selectedTrip,timeZoom]);
    if(digest===signature)return;signature=digest;
    options(el("lineAxis"),g.axes.map(a=>[a.key,a.label]),axis?.key);
    const highlight=new Set();
    for(const s of series)if(selectedTrip?s.key===selectedTrip:selectedTrain===s.train)for(const step of s.route.steps)highlight.add(step.edgeId);
    highlightedEdges=highlight;renderMap(g,highlight,layoutDraft||line.layout||emptyLayout());
    el("lineSelection").textContent=sectionId?describeSection(sectionId):"";
    if(!snap){plot.textContent="正在读取运行时刻表…";return;}
    renderChart(series,g,axis,day);
  }
  function open(line){
    bounds=null;zoom=1;layoutDraft=null;drag=null;timeZoom=1;selectedTrip="";plot.replaceChildren();
    lineId=line.id;axisKey=preference("axis")||"";selectedTrain="";sectionId=null;preview=false;selection=null;signature="";
    serviceDay=null;panel.hidden=false;el("lineCycle").value=1;el("lineMapViewport").scrollLeft=0;
    if(state.mode!=="operations")inspector.innerHTML='<div class="inspector-empty"><strong>线路总览</strong><span>选择车次或区间查看详情</span></div>';
    if(state.mode!=="operations")inspector.classList.remove("open");RailwayTimetable.refresh();update(true);
  }
  function close(){panel.hidden=true;lineId=null;selection=null;preview=false;layoutDraft=null;drag=null;}
  el("lineClose").onclick=()=>{close();if(state.mode!=="operations"){state.selected=null;closeInspector();}};
  el("lineEdit").onclick=()=>{
    const line=state.live.lines.find(l=>l.id===lineId);if(!line||state.session.readOnly)return;
    setMode("line");state.lineEndpoints=new Set(line.endpointIds);state.selectedLineEdges=new Set(line.edgeIds);
    state.selected={kind:"line",item:line};showLineEditor(line);draw();
  };
  el("lineIntervals").onchange=e=>{sectionId=e.target.value||null;update(true);};
  function resetTrip(){
    selection=null;selectedTrip="";timeZoom=1;update(true);
  }
  el("lineAxis").onchange=e=>{axisKey=e.target.value;preference("axis",axisKey);resetTrip();};
  el("lineTrain").onchange=e=>{selectedTrain=e.target.value;resetTrip();};
  el("lineTrip").onchange=e=>{selectedTrip=e.target.value;selection=null;timeZoom=1;update(true);};
  el("lineAll").onclick=()=>{selectedTrain="";resetTrip();};
  el("lineTimeIn").onclick=()=>{timeZoom=Math.min(16,timeZoom*2);update(true);};
  el("lineTimeOut").onclick=()=>{timeZoom=Math.max(1,timeZoom/2);update(true);};
  el("lineTimeReset").onclick=()=>{timeZoom=1;update(true);};
  el("lineDay").onchange=e=>{if(e.target.checkValidity()&&e.target.value){serviceDay=e.target.valueAsNumber-1;resetTrip();}};
  el("lineCycle").onchange=resetTrip;
  new ResizeObserver(()=>update()).observe(panel);
  return {open,close,update,active:()=>!panel.hidden,preview(line){open(line);preview=true;update(true);}};
})();
