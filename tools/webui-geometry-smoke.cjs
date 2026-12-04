const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const appPath = path.resolve(__dirname, "../src/signals/resources/web/app.js");
const app = fs.readFileSync(appPath, "utf8");
const start = app.indexOf("function stationLayout(");
assert.notEqual(start, -1, "Station layout function must exist");
let depth = 0;
let end = -1;
for (let index = app.indexOf("{", start); index < app.length; index++) {
  if (app[index] === "{") depth++;
  if (app[index] === "}" && --depth === 0) {
    end = index + 1;
    break;
  }
}
assert.notEqual(end, -1, "Station layout function must be complete");
const stationLayout = new Function(app.slice(start,end)+';return stationLayout;')();

function orientation(a, b, c) {
  const ay = a.y ?? a.z;
  const by = b.y ?? b.z;
  const cy = c.y ?? c.z;
  return (b.x - a.x) * (cy - ay) - (by - ay) * (c.x - a.x);
}

function pathsCross(first, second) {
  for (let i = 1; i < first.length; i++) {
    for (let j = 1; j < second.length; j++) {
      const a = orientation(first[i - 1], first[i], second[j - 1]);
      const b = orientation(first[i - 1], first[i], second[j]);
      const c = orientation(second[j - 1], second[j], first[i - 1]);
      const d = orientation(second[j - 1], second[j], first[i]);
      if (a * b < 0 && c * d < 0) return true;
    }
  }
  return false;
}

const segments = [
  { fromNodeId: "a", toNodeId: "b", points: [{ x: 0, z: 7 }, { x: 3, z: 4 }] },
  { fromNodeId: "c", toNodeId: "d", points: [{ x: 2, z: 0 }, { x: 6, z: 8 }] },
];
assert.equal(pathsCross(segments[0].points, segments[1].points), false,
  "Regression rails must not cross in the world geometry");

const layout = stationLayout(segments, 320, 180);
const first = layout.get(segments[0]);
const second = layout.get(segments[1]);
assert(first.length >= segments[0].points.length, "Eight-direction layout must retain each segment");
assert(second.length >= segments[1].points.length, "Eight-direction layout must retain each segment");
assert.equal(pathsCross(first, second), false,
  "Eight-direction projection must not create a crossing absent from world geometry");
const chain=[["a","b",0,0,5,7],["b","c",5,7,15,-3],["c","a",15,-3,0,0]].map(([fromNodeId,toNodeId,x,z,u,v])=>({edgeId:fromNodeId+toNodeId,fromNodeId,toNodeId,points:[{x,z},{x:u,z:v}]}));
const loop=stationLayout(chain,640,300);
assert.equal(loop.continuations.length,1);
for(const edge of chain){const line=loop.get(edge);assert.equal(line.length,2);assert.equal(line[0].y,line[1].y);}


function isEightDirection(first, second) {
  const dx = Math.abs(second.x - first.x);
  const dz = Math.abs(second.y - first.y);
  return dx < 1e-6 || dz < 1e-6 || Math.abs(dx - dz) < 1e-6;
}
for (const path of [first, second]) {
  for (let index = 1; index < path.length; index++) {
    assert(isEightDirection(path[index - 1], path[index]),
      "Schematic edges must be horizontal, vertical, or diagonal");
  }
}

console.log("Eight-direction station paths preserve edge mapping without false crossings");

const labelSource=app.slice(app.indexOf("function paintMapLabels("),app.indexOf("function queueMapLabel("));
const paintLabels=new Function(labelSource+";return paintMapLabels;")();
const noop=()=>{};
const context=new Proxy({measureText:text=>({width:[...text].length*11})},{
  get:(ctx,key)=>ctx[key]??noop,
});
for(const width of [328,640]){
  const labels=Array.from({length:12},(_,i)=>({
    anchor:{x:width/2+(i%3)*2,y:90+(i%4)*2},text:"日见上行"+(i+1)+"道",
    font:"11px sans-serif",color:"#bfeff8",hit:{kind:"track",id:i}
  }));
  const boxes=paintLabels(context,labels,width,210);
  assert.equal(boxes.length,labels.length);
  assert.equal(new Set(boxes.map(b=>b.label.hit.id)).size,labels.length);
  for(const b of boxes){
    assert.ok(b.crowded && b.x>=0 && b.y>=0 && b.x+b.w<=width && b.y+b.h<=210);
    for(const other of boxes)if(b!==other)assert.ok(
      b.x+b.w<=other.x || other.x+other.w<=b.x || b.y+b.h<=other.y || other.y+other.h<=b.y);
  }
}
console.log("Dense schematic labels keep independent targets and disjoint rectangles at both widths");
