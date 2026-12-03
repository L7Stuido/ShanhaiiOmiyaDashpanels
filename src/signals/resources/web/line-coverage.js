"use strict";

// Union of all simple paths between endpoints. Ignore branches and attached
// loops that can only be visited by doubling back through the same junction.
function lineCoverage(segments, endpoints) {
  const terminals = new Set(endpoints);
  const edges = new Set();
  if (terminals.size < 2) return { edges, unreachable: [] };
  const adjacent = new Map();
  const seenEdges = new Set();
  function connect(from, to, id) {
    if (!adjacent.has(from)) adjacent.set(from, []);
    adjacent.get(from).push({ to, id });
  }
  for (const { fromNodeId, toNodeId, edgeId } of segments) {
    if (seenEdges.has(edgeId) || !fromNodeId || !toNodeId) continue;
    seenEdges.add(edgeId);
    connect(fromNodeId, toNodeId, edgeId);
    connect(toNodeId, fromNodeId, edgeId);
  }

  // Iterative DFS splits the graph into biconnected blocks. A block leads
  // from the first endpoint to another iff its child subtree has a terminal.
  const order = new Map();
  const pending = [];
  const frames = [];
  function enter(node, via) {
    const index = order.size;
    order.set(node, index);
    frames.push({ node, via, low: index, next: 0, hasTerminal: terminals.has(node) });
  }
  enter(endpoints[0], null);
  while (frames.length) {
    const current = frames.at(-1);
    const neighbors = adjacent.get(current.node) || [];
    if (current.next < neighbors.length) {
      const { to, id } = neighbors[current.next++];
      if (id === current.via) continue;
      if (!order.has(to)) {
        pending.push(id);
        enter(to, id);
      } else if (order.get(to) < order.get(current.node)) {
        pending.push(id);
        current.low = Math.min(current.low, order.get(to));
      }
      continue;
    }
    frames.pop();
    const parent = frames.at(-1);
    if (!parent) break;
    if (current.low >= order.get(parent.node)) {
      let edge;
      do {
        edge = pending.pop();
        if (current.hasTerminal) edges.add(edge);
      } while (edge !== current.via);
    }
    parent.low = Math.min(parent.low, current.low);
    parent.hasTerminal ||= current.hasTerminal;
  }
  const unreachable = endpoints.filter(node => !adjacent.has(node) || !order.has(node));
  if (unreachable.length) edges.clear();
  return { edges, unreachable };
}

// IDs for interior cuts use fractions measured from the lexically smaller node.
// Keep the same precision as SignalSectionService across saves and graph rebuilds.
const signalFractionScale = 1e9;

function signalBoundaryId(segment, fraction) {
  const offset = Math.round(signalFractionScale * (segment.fromNodeId < segment.toNodeId ? fraction : 1-fraction));
  if (offset <= 0) return segment.edgeId.split("~")[0];
  if (offset >= signalFractionScale) return segment.edgeId.split("~")[1];
  return segment.edgeId + "#" + offset;
}

function signalCut(id) {
  const i = id.lastIndexOf("#");
  return i < 0 ? null : { edgeId: id.slice(0,i), fraction: Number(id.slice(i+1)) / signalFractionScale };
}

function signalSegmentPoint(segment, fraction) {
  const n = segment.points.length-1;
  const offset = Math.max(0, Math.min(1,(fraction-segment.startFraction)/(segment.endFraction-segment.startFraction)))*n;
  const index = Math.min(Math.floor(offset),n-1), t=offset-index;
  const a=segment.points[index], b=segment.points[index+1];
  return {x:a.x+(b.x-a.x)*t, y:a.y+(b.y-a.y)*t, z:a.z+(b.z-a.z)*t};
}

function signalSpanPoints(segment, span) {
  const forward=segment.fromNodeId < segment.toNodeId;
  const a=forward ? span.start : 1-span.start, b=forward ? span.end : 1-span.end;
  const lo=Math.max(segment.startFraction,Math.min(a,b)), hi=Math.min(segment.endFraction,Math.max(a,b));
  if (hi<=lo || segment.points.length<2) return [];
  const points=[signalSegmentPoint(segment,lo)];
  segment.points.forEach((p,i) => {
    const fraction=segment.startFraction+(segment.endFraction-segment.startFraction)*i/(segment.points.length-1);
    if (fraction>lo && fraction<hi) points.push(p);
  });
  points.push(signalSegmentPoint(segment,hi));
  return a<b ? points : points.reverse();
}
