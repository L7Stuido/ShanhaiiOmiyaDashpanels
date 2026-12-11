"use strict";

// Contract uninterrupted stretches once. At draw time only the station ports move.
function prepareLineRouting(segments, ports, nodeKey, basePath) {
  const nodes = new Map(), legs = [], chains = [];
  function endpoint(id, base) {
    if (!nodes.has(id)) nodes.set(id, {id, base, legs: [], neighbors: []});
    return nodes.get(id);
  }
  for (const segment of segments) {
    const base = basePath(segment);
    if (!base || base.length < 2) continue;
    const a = endpoint(nodeKey(segment, segment.startFraction ?? 0), base[0]);
    const b = endpoint(nodeKey(segment, segment.endFraction ?? 1), base.at(-1));
    const length = (segment.edgeLength || 0) * ((segment.endFraction ?? 1) - (segment.startFraction ?? 0));
    const leg = {segment, a, b, length: length || linePathLength(segment.points) || 1};
    a.legs.push(leg);
    b.legs.push(leg);
    legs.push(leg);
  }
  const isEnd = node => node.legs.length !== 2 || ports.has(node.id);
  function trace(start, leg) {
    let node = start, length = 0;
    const parts = [];
    while (!leg.used) {
      leg.used = true;
      const forward = leg.a === node;
      parts.push({leg, forward, at: length});
      length += leg.length;
      node = forward ? leg.b : leg.a;
      if (isEnd(node)) break;
      leg = node.legs.find(other => !other.used);
      if (!leg) break;
    }
    const chain = {a: start, b: node, parts, length};
    chains.push(chain);
    if (start !== node) {
      start.neighbors.push({to: node, length});
      node.neighbors.push({to: start, length});
    }
  }
  for (const node of nodes.values()) {
    if (isEnd(node)) for (const leg of node.legs) if (!leg.used) trace(node, leg);
  }
  for (const leg of legs) if (!leg.used) trace(leg.a, leg);

  // Parallel alternatives with exactly the same pair of junctions need separate lanes.
  const bundles = new Map();
  for (const chain of chains) {
    const key = JSON.stringify([chain.a.id, chain.b.id].sort());
    if (!bundles.has(key)) bundles.set(key, []);
    bundles.get(key).push(chain);
  }
  for (const bundle of bundles.values()) {
    bundle.sort((a,b) => a.parts[0].leg.segment.edgeId.localeCompare(b.parts[0].leg.segment.edgeId));
    bundle.forEach((chain,i) => { chain.lane = i - (bundle.length - 1) / 2; });
  }
  const ends = new Set(chains.flatMap(chain => [chain.a, chain.b]));
  const reached = new Set(), queue = [...ends].filter(node => ports.has(node.id));
  for (const node of queue) reached.add(node);
  for (let i = 0; i < queue.length; i++) {
    const node = queue[i];
    for (const {to} of node.neighbors) if (!reached.has(to)) {
      reached.add(to);
      queue.push(to);
    }
  }
  // A blind siding follows its turnout. Its old projected endpoint must not
  // pull a through route past the next station after the user drags a yard.
  const degree = new Map(queue.map(node => [node,node.neighbors.length]));
  const isTip = node => !ports.has(node.id) && degree.get(node) === 1;
  const tips = queue.filter(isTip), pruned = new Set(), spurs = [];
  for (let i = 0; i < tips.length; i++) {
    const node = tips[i];
    const link = node.neighbors.find(({to}) => !pruned.has(to));
    if (!link) continue;
    pruned.add(node);
    spurs.push({node, parent:link.to});
    degree.set(link.to, degree.get(link.to)-1);
    if (isTip(link.to)) tips.push(link.to);
  }
  spurs.reverse();
  const junctions = queue.filter(node => !ports.has(node.id) && !pruned.has(node));
  return function route(portPoints) {
    const choices = new Map(), paths = new Map();
    for (const node of ends) choices.set(node, portPoints.get(node.id) || [node.base]);
    // Place shared turnouts between their connected exits. Weight by inverse rail
    // length so a turnout near a station also stays near that station on screen.
    for (let pass = 0; junctions.length && pass < 80; pass++) {
      let shift = 0;
      for (const node of junctions) {
        const before = choices.get(node)[0];
        let x = 0, y = 0, weight = 0;
        for (const {to, length} of node.neighbors) {
          if (pruned.has(to)) continue;
          const p = closest(choices.get(to), [before])[0];
          x += p.x / length; y += p.y / length; weight += 1 / length;
        }
        if (!weight) continue;
        const next = {x: x / weight, y: y / weight};
        shift = Math.max(shift, Math.hypot(next.x-before.x, next.y-before.y));
        choices.set(node, [next]);
      }
      if (shift < .05) break;
    }
    for (const {node,parent} of spurs) {
      const p = closest(choices.get(parent), [node.base])[0];
      choices.set(node, [{x:p.x+node.base.x-parent.base.x, y:p.y+node.base.y-parent.base.y}]);
    }
    for (const chain of chains) {
      const [a,b] = closest(choices.get(chain.a), choices.get(chain.b));
      const path = chainPath(a, b, chain);
      for (const {leg, forward, at} of chain.parts) {
        const part = clipLinePath(path, at / chain.length, (at + leg.length) / chain.length);
        paths.set(leg.segment, forward ? part : part.reverse());
      }
    }
    return paths;
  };

  function closest(left, right) {
    let best = Infinity, pair;
    for (const a of left) for (const b of right) {
      const dx = Math.abs(b.x-a.x), dy = Math.abs(b.y-a.y);
      const distance = Math.max(dx,dy) + (Math.SQRT2-1)*Math.min(dx,dy);
      if (distance < best) { best = distance; pair = [a,b]; }
    }
    return pair;
  }
  function direct(a, b) {
    const dx = b.x-a.x, dy = b.y-a.y;
    const diagonal = Math.min(Math.abs(dx), Math.abs(dy));
    if (!diagonal || Math.abs(Math.abs(dx)-Math.abs(dy)) < 1e-8) return [a,b];
    const x = (dx-Math.sign(dx)*diagonal)/2, y = (dy-Math.sign(dy)*diagonal)/2;
    return [a, {x:a.x+x,y:a.y+y}, {x:b.x-x,y:b.y-y}, b];
  }
  function chainPath(a, b, chain) {
    const dx = b.x-a.x, dy = b.y-a.y, extent = Math.max(Math.abs(dx), Math.abs(dy));
    if (extent < 1e-7) {
      // A closed stretch has a real traversal and selectable intervals.
      const r = 18 + Math.min(54, Math.sqrt(chain.length)) + Math.abs(chain.lane)*10;
      const sign = chain.lane < 0 ? -1 : 1;
      return [a, {x:a.x+r,y:a.y}, {x:a.x+r,y:a.y+sign*r}, {x:a.x,y:a.y+sign*r}, b];
    }
    if (!chain.lane) return direct(a,b);
    const offset = Math.sign(chain.lane)*Math.min(Math.abs(chain.lane)*14, extent/4);
    const step = Math.abs(offset);
    const horizontal = Math.abs(dx) >= Math.abs(dy);
    const u = horizontal ? {x:a.x+Math.sign(dx)*step,y:a.y+offset} : {x:a.x+offset,y:a.y+Math.sign(dy)*step};
    const v = horizontal ? {x:b.x-Math.sign(dx)*step,y:b.y+offset} : {x:b.x+offset,y:b.y-Math.sign(dy)*step};
    return [a,...direct(u,v),b];
  }
}

function linePathLength(points) {
  let length = 0;
  for (let i = 1; i < points.length; i++) {
    const a = points[i-1], b = points[i];
    length += Math.hypot(b.x-a.x, (b.y??0)-(a.y??0), (b.z??0)-(a.z??0));
  }
  return length;
}

function clipLinePath(path, from, to) {
  const points = [], total = linePathLength(path);
  let walked = 0;
  for (let i = 1; i < path.length; i++) {
    const a = path[i-1], b = path[i], length = Math.hypot(b.x-a.x,b.y-a.y);
    const begin = Math.max(0, from*total-walked), end = Math.min(length,to*total-walked);
    if (end > begin) {
      const point = d => d === 0 ? a : d === length ? b : {x:a.x+(b.x-a.x)*d/length,y:a.y+(b.y-a.y)*d/length};
      if (!points.length) points.push(point(begin));
      points.push(point(end));
    }
    walked += length;
  }
  return points;
}
