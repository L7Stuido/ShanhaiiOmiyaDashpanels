package jp.omiyalab.omiyasignals.rail;

import java.util.*;

/** Pairwise shortest rail paths for new selections and directional coverage for saved intervals. */
final class IntervalCoverage {
    record Link(String track, String from, String to, double length) {
        String other(String vertex) { return from.equals(vertex) ? to : from; }
    }

    private static final class Visit {
        final String node;
        final Link parent;
        final int order;
        Visit low;
        int cursor;
        Visit(String node, Link parent, int order) {
            this.node = node;
            this.parent = parent;
            this.order = order;
            low = this;
        }
    }

    private record Distance(String node, double meters) {}

    static List<Link> shortest(List<Link> tracks, List<String> terminals) {
        return shortest(tracks, terminals, 256);
    }

    static List<Link> shortest(List<Link> tracks, List<String> terminals, int limit) {
        validateTerminals(terminals);
        Map<String, List<Link>> adjacent = new HashMap<>();
        for (Link track : tracks) connect(adjacent, track);
        for (String terminal : terminals) if (!adjacent.containsKey(terminal))
            throw new IllegalArgumentException("部分端点之间没有相连的轨道");

        // Sorting makes equal-length alternatives independent of click order and graph enumeration.
        List<String> sorted = terminals.stream().sorted().toList();
        Set<Link> used = new HashSet<>();
        Set<String> physicalTracks = new HashSet<>();
        Comparator<Distance> byDistance = Comparator.comparingDouble(Distance::meters).thenComparing(Distance::node);
        for (int i = 0; i + 1 < sorted.size(); i++) {
            String source = sorted.get(i);
            Set<String> remaining = new HashSet<>(sorted.subList(i + 1, sorted.size()));
            var queue = new PriorityQueue<>(byDistance);
            Map<String, Double> best = new HashMap<>();
            Map<String, Link> previous = new HashMap<>();
            Set<String> traced = new HashSet<>(Set.of(source));
            best.put(source, 0.0);
            queue.add(new Distance(source, 0));
            while (!remaining.isEmpty()) {
                Distance current = queue.poll();
                if (current == null) throw new IllegalArgumentException("部分端点之间没有相连的轨道");
                if (current.meters() != best.get(current.node())) continue;
                if (remaining.remove(current.node())) {
                    String vertex = current.node();
                    while (traced.add(vertex)) {
                        Link step = previous.get(vertex);
                        used.add(step);
                        physicalTracks.add(step.track());
                        if (physicalTracks.size() > limit) throw new IllegalArgumentException("各端点间最短路径合计超过 256 条轨道");
                        vertex = step.other(vertex);
                    }
                    if (remaining.isEmpty()) break;
                }
                for (Link link : adjacent.get(current.node())) {
                    String next = link.other(current.node());
                    double meters = current.meters() + link.length();
                    if (meters < best.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                        best.put(next, meters);
                        previous.put(next, link);
                        queue.add(new Distance(next, meters));
                    }
                }
            }
        }
        return orient(tracks.stream().filter(used::contains).toList(), terminals, limit);
    }

    private static void validateTerminals(List<String> terminals) {
        if (terminals.size() < 2 || new HashSet<>(terminals).size() != terminals.size())
            throw new IllegalArgumentException("请选择至少两个不同的端点");
    }

    /** Orient the union from the first boundary; also reconstructs coverage for pre-shortest-path saves. */
    static List<Link> orient(List<Link> tracks, List<String> terminals) {
        return orient(tracks, terminals, 256);
    }

    static List<Link> orient(List<Link> tracks, List<String> terminals, int limit) {
        validateTerminals(terminals);
        String source = terminals.getFirst(), sink = ""; // Never a rail vertex.
        Map<String, List<Link>> adjacent = new HashMap<>();
        Link anchor = new Link(null, source, sink, 0);
        connect(adjacent, anchor); // The st-numbering DFS must visit the sink first.
        for (String terminal : terminals.subList(1, terminals.size()))
            connect(adjacent, new Link(null, terminal, sink, 0));
        for (Link track : tracks) connect(adjacent, track);

        Map<String, Visit> visits = new LinkedHashMap<>();
        var stack = new ArrayDeque<Visit>();
        var pending = new ArrayDeque<Link>();
        var block = new ArrayList<Link>();
        Visit root = new Visit(source, null, 0);
        stack.push(root);
        visits.put(source, root);
        while (!stack.isEmpty()) {
            Visit v = stack.peek();
            var neighbors = adjacent.get(v.node);
            if (v.cursor < neighbors.size()) {
                Link edge = neighbors.get(v.cursor++);
                if (edge == v.parent) continue;
                String other = edge.other(v.node);
                Visit w = visits.get(other);
                if (w == null) {
                    w = new Visit(other, edge, visits.size());
                    visits.put(other, w);
                    pending.push(edge);
                    stack.push(w);
                } else if (w.order < v.order) {
                    pending.push(edge);
                    if (w.order < v.low.order) v.low = w;
                }
                continue;
            }
            stack.pop();
            if (v.parent == null) break;
            Visit parent = stack.peek();
            if (v.low.order < parent.low.order) parent.low = v.low;
            if (v.low.order >= parent.order) {
                Link edge;
                do {
                    edge = pending.pop();
                    if (v.parent == anchor) block.add(edge);
                } while (edge != v.parent);
            }
            if (v.parent == anchor) break;
        }

        Set<String> vertices = new HashSet<>(), ids = new HashSet<>();
        for (Link link : block) {
            if (link.track == null) continue;
            vertices.add(link.from);
            vertices.add(link.to);
            ids.add(link.track);
        }
        if (!vertices.containsAll(terminals)) throw new IllegalArgumentException("部分端点之间没有相连的轨道");
        if (ids.size() > limit) throw new IllegalArgumentException("一个信号区间最多包含 256 条轨道");

        // Bipolar orientation gives both arms of a detour a through direction,
        // even when their lengths differ. Dead ends and attached loops were popped above.
        List<String> order = new ArrayList<>(List.of(source, sink));
        Set<String> positive = new HashSet<>();
        for (Visit v : visits.values()) {
            if (v == root || !vertices.contains(v.node)) continue;
            String parent = v.parent.other(v.node);
            int index = order.indexOf(parent);
            if (positive.contains(v.low.node)) {
                order.add(index + 1, v.node);
                positive.remove(parent);
            } else {
                order.add(index, v.node);
                positive.add(parent);
            }
        }
        Map<String, Integer> ranks = new HashMap<>();
        for (int i = 0; i < order.size(); i++) ranks.put(order.get(i), i);
        return block.stream().filter(e -> e.track != null).map(e -> ranks.get(e.from) < ranks.get(e.to)
                ? e : new Link(e.track, e.to, e.from, e.length)).toList();
    }

    private static void connect(Map<String,List<Link>> adjacent, Link edge) {
        adjacent.computeIfAbsent(edge.from, ignored -> new ArrayList<>()).add(edge);
        adjacent.computeIfAbsent(edge.to, ignored -> new ArrayList<>()).add(edge);
    }
}
