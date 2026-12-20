"use strict";

// Distances are measured along the directed rail, relative to the selected stop.
window.StopPreview = (() => {
  const epsilon = 1e-6;
  let indexed, connections;
  function neighbours(edges) {
    if (indexed === edges) return connections;
    indexed = edges;
    connections = new Map();
    for (const [id, parts] of edges) {
      const edge = parts[0];
      if (edge.material === "railxomiyaplus:platform") continue;
      for (const node of [edge.fromNodeId, edge.toNodeId]) {
        if (!connections.has(node)) connections.set(node, []);
        connections.get(node).push(id);
      }
    }
    return connections;
  }

  function projection(steps, index, edges, position, action) {
    const step = steps[index];
    const origin = edges.get(step.edgeId)?.[0];
    if (!origin || !(origin.edgeLength > 0) || ![origin.fromNodeId, origin.toNodeId].includes(step.fromNodeId))
      throw new Error("当前节点的轨道尚未加载");
    if (!Number.isFinite(position) || position < 0 || position > 1)
      throw new Error("轨道内位置须在 0 到 1 之间");
    const adjacent = neighbours(edges);
    const warnings = new Set();
    function trace(sign) {
      const start = sign > 0 ? position : 1 - position;
      const forward = (step.fromNodeId === origin.fromNodeId) === (sign > 0);
      const legs = [{edge:origin, forward, start:-start * origin.edgeLength}];
      let cursor = index;
      // The reversal point itself is reached with the incoming cab.
      let useRoute = !(sign > 0 && action === "REVERSE");
      function advance(last, end) {
        const node = last.forward ? last.edge.toNodeId : last.edge.fromNodeId;
        if (!node || legs.length > 4096) return null;
        const exits = (adjacent.get(node) || []).filter(id => {
          const edge = edges.get(id)[0];
          return id !== last.edge.edgeId && edge.graphId === origin.graphId &&
            edge.dimension === origin.dimension && edge.edgeLength > 0;
        });
        let next;
        while (useRoute && steps[cursor + sign]) {
          cursor += sign;
          const candidate = steps[cursor];
          if (candidate.action === "REVERSE") useRoute = false;
          if (candidate.edgeId === last.edge.edgeId) continue;
          if (!exits.includes(candidate.edgeId)) return null;
          next = candidate.edgeId;
          break;
        }
        if (!next && exits.length === 1) next = exits[0];
        if (!next) return null;
        const edge = edges.get(next)[0];
        return {edge, forward:edge.fromNodeId === node, start:end};
      }
      return distance => {
        let leg = legs.at(-1);
        while (distance > leg.start + leg.edge.edgeLength + epsilon) {
          leg = advance(leg, leg.start + leg.edge.edgeLength);
          if (!leg) {
            warnings.add(sign < 0 ? "车尾方向轨长不足或道岔未确定" : "车头方向轨长不足或道岔未确定");
            return null;
          }
          legs.push(leg);
        }
        for (let i = legs.length-1; i > 0 && legs[i].start > distance; i--) leg = legs[i-1];
        const t = (distance - leg.start) / leg.edge.edgeLength;
        const from = leg.forward ? leg.edge.fromNodeId : leg.edge.toNodeId;
        const point = coordinatesOnEdge(edges.get(leg.edge.edgeId), from, t);
        if (!point) warnings.add("轨道采样不完整");
        return point;
      };
    }
    const ahead = trace(1), behind = trace(-1);
    return {at: distance => distance >= 0 ? ahead(distance) : behind(-distance), warnings};
  }

  function coordinatesOnEdge(parts, from, fraction, withDirection=false) {
    for (const part of parts) {
      const f = from === part.fromNodeId ? fraction : 1 - fraction;
      const a = part.startFraction ?? 0, b = part.endFraction ?? 1;
      if (b <= a || f < a-epsilon || f > b+epsilon || !part.points.length) continue;
      if (part.points.length === 1) {
        if (withDirection) continue;
        return part.points[0];
      }
      const n = part.points.length - 1;
      const t = Math.max(0, Math.min(1, (f-a)/(b-a))) * n;
      const i = Math.min(n-1, Math.floor(t));
      const p = part.points[i], q = part.points[i+1];
      const point = {x:p.x+(q.x-p.x)*(t-i), z:p.z+(q.z-p.z)*(t-i)};
      if (!withDirection) return point;
      const length = Math.hypot(q.x-p.x,q.z-p.z);
      if (!(length > epsilon) || !Number.isFinite(p.y) || !Number.isFinite(q.y) ||
          ![part.fromNodeId,part.toNodeId].includes(from)) continue;
      const sign = from === part.fromNodeId ? 1 : -1;
      return {...point, y:p.y+(q.y-p.y)*(t-i), dimension:part.dimension,
        dx:sign*(q.x-p.x)/length, dz:sign*(q.z-p.z)/length};
    }
    return null;
  }

  function layout(stock, steps, index, edges, position, action = steps[index].action) {
    const {at, warnings} = projection(steps, index, edges, position, action);
    const cars = stock.cars.map((car, i) => ({...car, number:i+1}));
    if (!cars.length || cars.some(c => !Number.isFinite(c.length) || c.length <= 0))
      throw new Error("缺少单节车长，请重新登记编组");
    let lead = stock.cab?.lead ?? 0;
    const original = cars[lead];
    let reversed = cars.length > 1 && lead === cars.length-1;
    for (const step of steps.slice(0,index)) {
      if (step.action === "ATTACH" || step.action === "DETACH") warnings.add("连解挂后按所选编组预览");
      if (step.action !== "REVERSE") continue;
      reversed = !reversed;
      const other = cars.length-1-lead;
      if ((lead === 0 || other === 0) && cars[other].desks?.length && !cars[lead].desks?.some(d => d.steam))
        lead = other;
    }
    const master = cars[lead];
    if (reversed) cars.reverse();
    const flip = Boolean(master.reverse) !== reversed;
    const fromNose = desk => flip ? master.length - desk.fromFront : desk.fromFront;
    const desks = master.desks || [];
    const requested = master === original && stock.cab?.controller;
    const desk = desks.find(d => d.name === requested) || desks.slice().sort((a,b) => fromNose(a)-fromNose(b))[0];
    let head = 0;
    if (desk) {
      const offset = flip ? desk.rearOffset ?? desk.offset : desk.offset;
      head = cars.slice(0,cars.indexOf(master)).reduce((sum,c) => sum+c.length,0) + fromNose(desk) - offset;
      if (desks.length > 1 && !requested) warnings.add("按前端驾驶台估算");
    } else warnings.add("本务无总控，按车头对标估算");
    return projectCars(cars, master.number, head, reversed, at, warnings);
  }

  // RailX anchors the first bogie of car 1. Changing the active cab or an earlier
  // reversal in the timetable must not move the initial placement.
  function placement(stock, steps, index, edges, reverse, lead) {
    const step = steps[index];
    const {at,warnings} = projection(steps,index,edges,step.position??.5,step.action);
    const cars = stock.cars.map((car,i)=>({...car,number:i+1}));
    const first = cars[0];
    const head = first?.reverse ? first.rearOverhang : first?.frontOverhang;
    if (!Number.isFinite(head) || cars.some(c=>!Number.isFinite(c.length) || c.length<=0))
      throw new Error("缺少车长或首车前架尺寸，请核对车辆库版本");
    return projectCars(cars,lead+1,head,false,reverse ? distance=>at(-distance) : at,warnings);
  }

  function projectCars(cars, lead, head, reversed, at, warnings) {
    const bodies = [];
    let cursor = head;
    for (const car of cars) {
      const front = at(cursor), back = at(cursor - car.length);
      const flipped = Boolean(car.reverse) !== reversed;
      const frontOverhang = flipped ? car.rearOverhang : car.frontOverhang;
      const rearOverhang = flipped ? car.frontOverhang : car.rearOverhang;
      if (Number.isFinite(frontOverhang) && Number.isFinite(rearOverhang) && car.bogeySpan > 0) {
        // On curves a rigid coach spans the chord between the two bogies.
        const a = at(cursor-frontOverhang), b = at(cursor-car.length+rearOverhang);
        if (a && b) {
          const extend = (p,q,n) => ({x:p.x+(p.x-q.x)*n/car.bogeySpan,z:p.z+(p.z-q.z)*n/car.bogeySpan});
          bodies.push({number:car.number, front:extend(a,b,frontOverhang), back:extend(b,a,rearOverhang)});
        }
      } else if (front && back) bodies.push({number:car.number,front,back});
      cursor -= car.length;
    }
    return {bodies, head, tail:cursor, first:cars[0].number, last:cars.at(-1).number, lead, warnings:[...warnings]};
  }

  function paint(preview) {
    ctx.save();
    const width = Math.max(5, state.view.scale * 2.8);
    for (const car of preview.bodies) {
      const a = worldToScreen(car.front.x,car.front.z), b = worldToScreen(car.back.x,car.back.z);
      const len = Math.hypot(a.x-b.x,a.y-b.y);
      ctx.save();
      ctx.translate((a.x+b.x)/2,(a.y+b.y)/2);
      ctx.rotate(Math.atan2(a.y-b.y,a.x-b.x));
      ctx.fillStyle = car.number === preview.lead ? "#ffd375df" : "#72dce7d9";
      ctx.strokeStyle = "#0a3444";
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.roundRect(-len/2,-width/2,len,width,Math.min(3,len/4));
      ctx.fill();
      ctx.stroke();
      if (len >= 32 && width >= 12) {
        ctx.rotate(-Math.atan2(a.y-b.y,a.x-b.x));
        ctx.font = "bold 12px sans-serif";
        ctx.textAlign = "center";
        ctx.textBaseline = "middle";
        ctx.fillStyle = "#071e2c";
        ctx.fillText(car.number,0,0);
      }
      ctx.restore();
    }
    const first = preview.bodies[0], last = preview.bodies.at(-1);
    ctx.font = "bold 12px sans-serif";
    ctx.fillStyle = "#f3f7fa";
    if (first && first.number === preview.first)
      queueMapLabel("车头 · "+first.number+" 车",worldToScreen(first.front.x,first.front.z),22,6,{background:"#13202a",border:"#ffd375"});
    if (last && last.number === preview.last)
      queueMapLabel("车尾 · "+last.number+" 车",worldToScreen(last.back.x,last.back.z),22,6,{background:"#13202a",border:"#72dce7"});
    ctx.restore();
  }

  return {layout,placement,paint,coordinatesOnEdge};
})();
