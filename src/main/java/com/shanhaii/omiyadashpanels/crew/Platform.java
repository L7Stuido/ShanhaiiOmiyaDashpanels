package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.shanhaii.omiyadashpanels.crew.PlatformPlan.Kind;

/** A flat, painted platform graph. Edges are shared by all walkers, reservations last one step. */
final class Platform {
    final BlockPos origin;
    final UUID station;
    final PlatformPlan plan;
    final List<Walker> people = new ArrayList<>();
    private final Map<BlockPos,Cell> grid = new HashMap<>();
    private final EnumMap<Kind,List<Cell>> zones = new EnumMap<>(Kind.class);
    private final PriorityQueue<Candidate> frontier = new PriorityQueue<>(
            Comparator.comparingInt(Candidate::estimate).thenComparingInt(Candidate::remaining));
    private int search, budget;
    private double credit;
    private final EnumSet<Kind> full = EnumSet.noneOf(Kind.class);
    private record Opening(double time, double length) {
        boolean reachable(double distance, double speed) {
            return distance+length < time*speed;
        }
    }
    private final Map<Cell,Opening> boarding = new LinkedHashMap<>();
    private final Random random = new Random();

    private record Candidate(Cell cell, int cost, int remaining) {
        int estimate() { return cost + remaining; }
    }

    // A diagonal has to fit between both side cells, including their current reservations.
    private record Move(Cell to, Cell sideX, Cell sideZ) {
        int cost() { return sideX==null ? 1000 : 1414; }

        boolean open(ServerLevel level, Cell from) {
            return to.free(level) && Math.abs(to.feet.y-from.feet.y)<=.6 && (sideX==null ||
                    sideX.free(level) && sideZ.free(level) &&
                    Math.abs(sideX.feet.y-from.feet.y)<=.6 && Math.abs(sideZ.feet.y-from.feet.y)<=.6);
        }
    }

    static final class Cell {
        final BlockPos block;
        final double plane;
        Vec3 feet;
        final List<Move> neighbors = new ArrayList<>(8);
        Cell parent;
        Move incoming;
        int cost;
        Walker occupant, destination;
        int visited;
        long checked = -1;
        boolean clear;

        Cell(BlockPos block, double height) {
            this.block = block;
            this.plane = height;
            feet = new Vec3(block.getX()+.5,height,block.getZ()+.5);
        }

        int estimate(Cell goal) {
            int dx = Math.abs(block.getX()-goal.block.getX());
            int dz = Math.abs(block.getZ()-goal.block.getZ());
            return 1000*Math.max(dx,dz) + 414*Math.min(dx,dz);
        }

        boolean free(ServerLevel level) { return occupant==null && usable(level); }

        boolean usable(ServerLevel level) {
            long now = level.getGameTime();
            if (now >= checked) {
                checked = now+20;
                double surface = WalkingSurface.height(level,block,plane);
                clear = Double.isFinite(surface);
                if (clear && surface!=feet.y) feet = new Vec3(feet.x,surface,feet.z);
            }
            return clear;
        }
    }

    static final class Walker {
        final int id;
        final boolean leaving;
        Cell cell, next, goal;
        final Deque<Move> path = new ArrayDeque<>();
        Vec3 position;
        float yaw;
        long retry;
        boolean headingToDoor;

        Walker(int id, Cell start, boolean leaving) {
            this.id = id;
            this.leaving = leaving;
            this.cell = start;
            start.occupant = this;
            position = start.feet;
        }

        void target(Cell dest) {
            if (goal != null) goal.destination = null;
            goal = dest;
            if (goal != null) goal.destination = this;
            retry = 0;
            path.clear();
        }

        void release() {
            target(null);
            cell.occupant = null;
            if (next != null) next.occupant = null;
        }
    }

    Platform(BlockPos origin, UUID station, PlatformPlan plan) {
        this.origin = origin;
        this.station = station;
        this.plan = plan;
        var painted = new EnumMap<Kind,Set<BlockPos>>(Kind.class);
        for (var k : Kind.values()) painted.put(k,new LinkedHashSet<>());
        double height = origin.getY()+1+plan.floor()/16d;
        for (var a : plan.areas()) {
            for (int x=a.x(); x<=a.endX(); x++) for (int z=a.z(); z<=a.endZ(); z++) {
                var point = new BlockPos(origin.getX()+x,(int)Math.floor(height),origin.getZ()+z);
                painted.get(a.kind()).add(point);
                grid.computeIfAbsent(point,p -> new Cell(p,height));
            }
        }
        painted.get(Kind.BLOCK).forEach(grid::remove);
        for (var c : grid.values()) {
            for (int dx=-1; dx<=1; dx++) for (int dz=-1; dz<=1; dz++) {
                var neighbor = grid.get(c.block.offset(dx,0,dz));
                if (neighbor==null || neighbor==c) continue;
                if (dx==0 || dz==0) {
                    c.neighbors.add(new Move(neighbor,null,null));
                } else {
                    var sideX = grid.get(c.block.offset(dx,0,0));
                    var sideZ = grid.get(c.block.offset(0,0,dz));
                    if (sideX!=null && sideZ!=null) c.neighbors.add(new Move(neighbor,sideX,sideZ));
                }
            }
        }
        for (var k : Kind.values()) {
            var cells = painted.get(k).stream().map(grid::get).filter(Objects::nonNull).toList();
            zones.put(k,cells);
            if ((k==Kind.SPAWN || k==Kind.WAIT || k==Kind.EXIT) && cells.isEmpty()) throw new IllegalArgumentException("缺少生成、候车或离开区");
        }
        var connected = new HashSet<Cell>();
        var pending = new ArrayDeque<Cell>();
        pending.add(zones.get(Kind.SPAWN).getFirst());
        while (!pending.isEmpty()) {
            Cell c = pending.remove();
            if (connected.add(c)) for (var edge : c.neighbors) pending.add(edge.to);
        }
        if (connected.size()!=grid.size()) throw new IllegalArgumentException("请用通行区连接各区域");
    }

    void tick(ServerLevel level, double rate) {
        long now = level.getGameTime();
        boarding.clear();
        budget = 8;
        full.clear();
        credit = rate==0 ? 0 : Math.min(1200*Crowd.STEP,credit+Crowd.STEP*rate);
        while (credit>=1200 && people.size()<plan.capacity()) {
            var cell = free(level,Kind.SPAWN);
            if (cell==null) break;
            var walker = new Walker(random.nextInt(),cell,false);
            walker.target(free(level,Kind.WAIT));
            people.add(walker);
            credit -= 1200;
        }
        credit=Math.min(credit,1200);
        int resumeAt = 0;
        for (var it=people.listIterator(); it.hasNext();) {
            var walker = it.next();
            if (walker.next==null && !walker.cell.usable(level)) {
                walker.release();
                it.remove();
                continue;
            }
            if (walker.next==null) walker.position = walker.cell.feet;
            if (walker.goal!=null && !walker.goal.usable(level)) {
                walker.headingToDoor = false;
                walker.target(null);
            }
            if (walker.leaving && walker.next==null && walker.goal==walker.cell) {
                walker.release();
                it.remove();
                continue;
            }
            if (walker.goal==null) {
                var destination = free(level,walker.leaving ? Kind.EXIT : Kind.WAIT);
                if (destination!=null) walker.target(destination);
            }
            int before = budget;
            walk(level,walker,now);
            if (before>0 && budget==0) resumeAt = it.nextIndex();
        }
        // Resume after the last search so blocked passengers cannot monopolize future updates.
        if (resumeAt>0) Collections.rotate(people,-resumeAt);
    }

    private Cell free(ServerLevel level,Kind kind) {
        if (full.contains(kind)) return null;
        var options = zones.get(kind);
        int start = random.nextInt(options.size());
        for (int i=0; i<options.size(); i++) {
            var c = options.get((start+i)%options.size());
            if (c.destination==null && c.occupant==null && c.usable(level)) return c;
        }
        full.add(kind);
        return null;
    }

    private void walk(ServerLevel level,Walker walker,long now) {
        double remaining = plan.speedFor(walker.id)*Crowd.STEP/20;
        while (remaining>1e-6) {
            if (walker.next==null && !reserveNext(level,walker,now)) return;
            Vec3 delta = walker.next.feet.subtract(walker.position);
            double length = delta.length();
            walker.yaw = (float)Math.atan2(delta.x,delta.z);
            if (length>remaining) {
                walker.position = walker.position.add(delta.scale(remaining/length));
                return;
            }
            walker.cell.occupant = null;
            walker.cell = walker.next;
            walker.next = null;
            walker.position = walker.cell.feet;
            remaining -= length;
        }
    }

    private boolean reserveNext(ServerLevel level, Walker walker, long now) {
        if (walker.goal==null || walker.goal==walker.cell || walker.retry>now) return false;
        var step = walker.path.peekFirst();
        if (step==null || !step.open(level,walker.cell)) {
            if (budget<=0) return false;
            budget--;
            if (!route(level,walker,walker.goal)) {
                if (walker.headingToDoor) {
                    walker.headingToDoor = false;
                    walker.target(free(level,Kind.WAIT));
                }
                walker.retry = now+12;
                return false;
            }
        }
        walker.next = walker.path.removeFirst().to;
        walker.next.occupant = walker;
        return true;
    }

    private boolean route(ServerLevel level,Walker walker,Cell dest) {
        walker.path.clear();
        frontier.clear();
        walker.cell.visited = ++search;
        walker.cell.cost = 0;
        var closest = new Candidate(walker.cell,0,walker.cell.estimate(dest));
        frontier.add(closest);
        while (!frontier.isEmpty()) {
            var current = frontier.remove();
            var cell = current.cell;
            if (current.cost!=cell.cost) continue;
            if (current.remaining<closest.remaining) closest = current;
            if (cell==dest) break;
            for (var move : cell.neighbors) {
                var next = move.to;
                int cost = cell.cost+move.cost();
                if (next.visited==search && next.cost<=cost || !move.open(level,cell)) continue;
                next.visited = search;
                next.cost = cost;
                next.parent = cell;
                next.incoming = move;
                frontier.add(new Candidate(next,cost,next.estimate(dest)));
            }
        }
        // Advance toward an assigned goal while waiting for a gap in a crowd.
        // A new door invitation still requires a complete route to the landing.
        if (closest.cell==walker.cell || closest.cell!=dest && walker.goal!=dest) return false;
        for (Cell p=closest.cell; p!=walker.cell; p=p.parent) walker.path.addFirst(p.incoming);
        return true;
    }

    Cell landing(ServerLevel level, Vec3 door) {
        Cell best = null;
        double nearest = 2.25;
        var block = BlockPos.containing(door);
        int y = (int)Math.floor(origin.getY()+1+plan.floor()/16d);
        for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) {
            var c = grid.get(new BlockPos(block.getX()+x,y,block.getZ()+z));
            if (c==null || !c.usable(level) || Math.abs(c.feet.y-door.y)>.75) continue;
            double distance = c.feet.distanceToSqr(door);
            if (distance<nearest) {
                nearest = distance;
                best = c;
            }
        }
        return best;
    }

    boolean makeRoom(ServerLevel level, Cell landing) {
        var blocker = landing.occupant;
        if (blocker==null) return true;
        if (!blocker.leaving && blocker.next==null && blocker.goal==landing) {
            var wait = free(level,Kind.WAIT);
            if (wait!=null) {
                blocker.headingToDoor = false;
                blocker.target(wait);
            }
        }
        return false;
    }

    Walker invite(Cell landing, double time, double length) {
        var opening = new Opening(time,length);
        Walker at = landing.occupant;
        if (at!=null && !at.leaving && at.next==null && at.cell==landing && at.goal==landing) {
            if (opening.reachable(0,plan.speedFor(at.id))) return at;
            return null;
        }
        boarding.put(landing,opening);
        return null;
    }

    // All cars report their actual openings first. Assign the nearest reachable pair, then
    // remove both from this round. A door holds at most one incoming passenger.
    void assignDoors(ServerLevel level) {
        for (var w : people) {
            if (!w.headingToDoor) continue;
            var opening = boarding.get(w.goal);
            if (opening==null || !opening.reachable(w.position.distanceTo(w.goal.feet),plan.speedFor(w.id))) {
                w.headingToDoor = false;
                w.target(free(level,Kind.WAIT));
            }
        }
        if (boarding.isEmpty() || budget<=0) return;
        boarding.keySet().removeIf(cell -> cell.occupant!=null || cell.destination!=null);
        while (budget>0 && !boarding.isEmpty()) {
            Cell landing = null;
            Walker choice = null;
            double nearest = Double.MAX_VALUE;
            for (var entry : boarding.entrySet()) {
                Cell cell = entry.getKey();
                for (var w : people) {
                    if (w.leaving || w.headingToDoor || w.next!=null || w.cell!=w.goal || w.retry>level.getGameTime()) continue;
                    double distance = w.position.distanceTo(cell.feet);
                    if (distance>=nearest || !entry.getValue().reachable(distance,plan.speedFor(w.id))) continue;
                    choice = w;
                    landing = cell;
                    nearest = distance;
                }
            }
            if (choice==null) return;
            budget--;
            if (!route(level,choice,landing)) {
                choice.retry = level.getGameTime()+12;
                continue;
            }
            choice.goal.destination = null;
            choice.goal = landing;
            choice.headingToDoor = true;
            landing.destination = choice;
            boarding.remove(landing);
        }
    }

    void exit(int id, Cell cell) {
        people.add(new Walker(id,cell,true));
    }
}
