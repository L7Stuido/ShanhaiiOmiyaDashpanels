const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const source = fs.readFileSync(path.join(__dirname,"../src/signals/resources/web/line-routing.js"),"utf8");
const {prepareLineRouting, linePathLength} = vm.runInNewContext(source+"\n;({prepareLineRouting,linePathLength})");
const point = (x,y) => ({x,y});
const key = (s,f) => f===0 ? s.fromNodeId : f===1 ? s.toNodeId : s.edgeId+"#"+f;
const edge = (a,b,len=10) => ({fromNodeId:a,toNodeId:b,edgeId:a+"~"+b,edgeLength:len});
const same = (a,b) => assert.ok(Math.hypot(a.x-b.x,a.y-b.y)<1e-7,JSON.stringify([a,b]));
const close = (a,b) => assert.ok(Math.abs(a-b)<1e-6, a+" != "+b);
function project(edges, coords, ports) {
  const route = prepareLineRouting(edges,ports,key,s=>[coords[key(s,s.startFraction??0)],coords[key(s,s.endFraction??1)]]);
  return anchors => {
    const paths = route(anchors);
    assert.equal(paths.size,edges.length);
    for (const path of paths.values()) {
      assert.ok(path.length>=2);
      for(let i=1;i<path.length;i++) {
        const dx = Math.abs(path[i].x-path[i-1].x),dy = Math.abs(path[i].y-path[i-1].y);
        assert.ok(Math.min(dx,dy,Math.abs(dx-dy))<1e-7);
      }
    }
    return paths;
  };
}

// Adjacent stations have reversed track segments and signal cuts. The old
// projection put their intermediate nodes far outside the station pair.
const ab=edge("A","m",30), cb=edge("B","m",70), bc=edge("B2","C",60);
const cuts=[{...bc,endFraction:.25},{...bc,startFraction:.25}];
const loose=edge("U","V");
const coords={A:point(50,80),m:point(2500,700),B:point(450,20),B2:point(470,22),C:point(900,20),
  [bc.edgeId+"#0.25"]:point(-700,400),U:point(102,83),V:point(103,300)};
const ports=new Map([["A",[point(-200,80),point(100,80)]],["B",[coords.B]],["B2",[coords.B2]],["C",[coords.C]]]);
const route=project([ab,cb,...cuts,loose],coords,ports);
for(const p of [coords.B,point(1100,-300),point(-800,500)]) {
  ports.set("B",[p]);
  const paths=route(ports), first=paths.get(ab), back=paths.get(cb);
  const a=p.x<0?point(-200,80):point(100,80);
  same(first[0],a);same(back[0],p);same(first.at(-1),back.at(-1));
  const dx=Math.abs(p.x-a.x),dy=Math.abs(p.y-a.y),short=Math.max(dx,dy)+(Math.SQRT2-1)*Math.min(dx,dy);
  close(linePathLength(first),short*.3);close(linePathLength(back),short*.7);
  same(paths.get(cuts[0]).at(-1),paths.get(cuts[1])[0]);
  close(linePathLength(paths.get(cuts[1])),3*linePathLength(paths.get(cuts[0])));
  same(paths.get(loose)[0],coords.U);
}

// A dead-end spur must not pull the turnout away from the two connected
// stations. Both alternatives between the same turnouts must remain visible.
const main=[edge("A","J"),edge("J","B",30)], spur=edge("J","T");
const parallels=[edge("J","X"),edge("X","K"),edge("J","Y"),edge("Y","K"),edge("K","Z")];
const branchCoords={A:point(100,0),J:point(1800,500),B:point(500,0),T:point(1920,540)};
const anchors=new Map([["A",[branchCoords.A]],["B",[branchCoords.B]]]);
const fork=project([...main,spur],branchCoords,anchors)(anchors);
same(fork.get(main[0]).at(-1),point(200,0));
same(fork.get(spur)[0],fork.get(main[1])[0]);
const splitCoords={...branchCoords,X:point(100,30),Y:point(90,70),K:point(400,50),Z:point(600,50)};
const split=project([main[0],...parallels],splitCoords,anchors)(anchors);
const x=split.get(parallels[0]).at(-1), y=split.get(parallels[2]).at(-1);
assert.ok(Math.hypot(x.x-y.x,x.y-y.y)>8);
same(split.get(parallels[0])[0],split.get(parallels[2])[0]);
same(split.get(parallels[1]).at(-1),split.get(parallels[3]).at(-1));
const ring=[edge("L","M"),edge("M","N"),edge("N","L")];
const loop=project(ring,{L:point(0,0),M:point(50,0),N:point(50,50)},new Map())(new Map());
same(loop.get(ring[0])[0],loop.get(ring[2]).at(-1));
assert.ok(ring.every(s=>linePathLength(loop.get(s))>0));
console.log("Three stations, nearest valid ports, split and reversed rails, turnout, dead end, parallel tracks, disconnected rail and closed loop passed.");
