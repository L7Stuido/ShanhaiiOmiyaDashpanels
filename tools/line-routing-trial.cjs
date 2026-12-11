const assert = require("node:assert/strict");

// Use the straight, 10 m track pieces of YardBrowserTrial to compare the real
// SVG hit areas with the endpoints drawn on three independent station canvases.
module.exports = async function verifyLineRouting({evaluate, until}) {
  const fixture = await evaluate(`(async()=>{
    const post=(path,data)=>api("/api/v1/"+path,{method:"POST",body:JSON.stringify(data)});
    const centers=[530,770,1010], stations=[], sections=[], stamp=Date.now().toString().slice(-6);
    for(const x of centers)stations.push((await post("stations",{name:"八向"+x+stamp,color:"#778899",
      minX:x-2,maxX:x+2,minZ:98,maxZ:102,tracks:[],approaches:[]})).station.id);
    const rail=state.topology.segments.filter(s=>s.points.every(p=>p.x>=520&&p.x<=1020&&p.z===100));
    const nodes=new Map(rail.flatMap(s=>[[s.points[0].x,s.fromNodeId],[s.points.at(-1).x,s.toNodeId]]));
    for(let i=1;i<centers.length;i++){
      const start=nodes.get(centers[i-1]+10),end=nodes.get(centers[i]-10),name="站间"+i+stamp;
      await post("signal-intervals",{name,direction:"both",endpointIds:[start,end],color:"#ddaa55",closed:false});
      sections.push({start,end,name});
    }
    const line=(await post("lines",{name:"三站八向"+stamp,color:"#60bbff",edgeIds:rail.map(s=>s.edgeId),endpointIds:[]})).line;
    await loadState();select("line",state.live.lines.find(l=>l.id===line.id));
    for(const s of sections)s.id=state.live.signalSections.find(item=>item.name===s.name).id;
    return {stations,sections,line:line.id};
  })()`);
  await until(()=>evaluate('document.querySelectorAll(".line-yard").length===3'),"three station canvases");
  async function verify() {
    const result=await evaluate(`(()=>{
      const {stations,sections,line}=${JSON.stringify(fixture)};
      const box=document.querySelector("#lineDiagram svg").viewBox.baseVal;
      function port(stationId,node) {
        const st=state.live.stations.find(s=>s.id===stationId),parts=stationSegments(st);
        const layout=stationLayout(parts,248,136,state.live.layouts?.[stationId]||emptyYard());
        const yard=document.querySelector('.line-yard[data-station-id="'+stationId+'"]');
        const flip=localStorage.getItem("omiyasignals.line."+location.host+"."+line+".rotate."+stationId)==="1";
        for(const s of parts) {
          const p=node===s.fromNodeId?layout.get(s)[0]:node===s.toNodeId?layout.get(s).at(-1):null;
          if(p)return {x:box.x+parseFloat(yard.style.left)+(flip?248-p.x:p.x),y:box.y+parseFloat(yard.style.top)+(flip?136-p.y:p.y)};
        }
        throw Error("Missing station port "+node);
      }
      return sections.map((s,i)=>{
        const a=port(stations[i],s.start),b=port(stations[i+1],s.end);
        const hits=Array.from(document.querySelectorAll('#lineDiagram [data-section-id="'+s.id+'"]'));
        const pts=hits.flatMap(h=>Array.from(h.points));
        const gap=q=>Math.min(...pts.map(p=>Math.hypot(q.x-p.x,q.y-p.y)));
        const dx=Math.abs(a.x-b.x),dy=Math.abs(a.y-b.y);
        hits[0].dispatchEvent(new MouseEvent("click"));
        return {count:hits.length,nearest:Math.max(gap(a),gap(b)),total:hits.reduce((n,h)=>n+h.getTotalLength(),0),
          shortest:Math.max(dx,dy)+(Math.SQRT2-1)*Math.min(dx,dy),
          angles:hits.every(h=>Array.from(h.points).slice(1).every((p,j)=>{const q=h.points[j],x=Math.abs(q.x-p.x),y=Math.abs(q.y-p.y);return Math.min(x,y,Math.abs(x-y))<.001})),
          picked:document.querySelector("#lineSelection").textContent.includes(s.name)};
      });
    })()`);
    for(const r of result) {
      assert.equal(r.count,22);
      assert.ok(r.nearest<.01 && r.angles && r.picked,JSON.stringify(r));
      assert.ok(Math.abs(r.total-r.shortest)<.03,JSON.stringify(r));
    }
    return result;
  }
  const before=await verify();
  await evaluate(`(async()=>{
    const {line,stations}=${JSON.stringify(fixture)};
    await api("/api/v1/line-layout",{method:"POST",body:JSON.stringify({lineId:line,revision:0,stations:{[stations[1]]:{x:900,y:-150}},sections:{}})});
    await loadState();LineOverview.update(true);
  })()`);
  await evaluate('new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done)))');
  assert.ok((await verify())[0].total>before[0].total+500);
  await evaluate(`document.querySelector('.line-yard[data-station-id="${fixture.stations[1]}"] button+button').click()`);
  await evaluate('new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done)))');
  await verify();
  await evaluate(`(async()=>{
    const {line,sections,stations}=${JSON.stringify(fixture)};
    document.querySelector("#lineClose").click();
    const del=path=>api("/api/v1/"+path,{method:"DELETE"});
    await del("lines/"+line);
    for(const s of sections)await del("signal-intervals/"+s.id);
    for(const id of stations)await del("stations/"+id);
    await loadState();
  })()`);
  console.log("THREE_STATIONS_44_SVG_RAILS_SHORTEST_EIGHT_DIRECTIONS_MOVED_ROTATED_CLICKED_OK");
};
