package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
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
    private int search, budget, credit;
    private final EnumSet<Kind> full = EnumSet.noneOf(Kind.class);
    private long update;
    private UUID service;
    private final Random random = new Random();

    private record Candidate(Cell cell, int cost, int remaining) {
        int estimate() { return cost + remaining; }
    }

    // A diagonal has to fit between both side cells, including their current reservations.
    private record Move(Cell to, Cell sideX, Cell sideZ) {
        int cost() { return sideX==null ? 1000 : 1414; }

        boolean open(ServerLevel level) {
            return to.free(level) && (sideX==null || sideX.free(level) && sideZ.free(level));
        }
    }

    static final class Cell {
        final BlockPos block;
        final Vec3 feet;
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
                clear = level.isLoaded(block) && !level.getBlockState(block.below()).getCollisionShape(level,block.below()).isEmpty()
                        && level.getBlockState(block).getCollisionShape(level,block).isEmpty()
                        && level.getBlockState(block.above()).getCollisionShape(level,block.above()).isEmpty();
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
        boolean queued;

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
            if (k!=Kind.BLOCK && k!=Kind.WALK && cells.isEmpty()) throw new IllegalArgumentException("缺少生成、候车、排队或离开区");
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

    // Only route to a passenger stop on an active train. A through train never takes a queue.
    private UUID nextService(Collection<RailwayOperations.Run> runs) {
        long best = Long.MAX_VALUE;
        UUID selected = null;
        for (var run : runs) {
            if (run.vehicle==null || run.step<0 || run.paused && run.doorsOpenedAt==null) continue;
            for (int i=run.step; i<run.route.steps().size(); i++) {
                var stop = run.route.steps().get(i);
                if (!station.equals(stop.stationId()) || stop.doorSide()==RailwayOperations.DoorSide.NONE) continue;
                long arrival = run.departure+run.cycleOffset+stop.offsetSeconds();
                if (arrival<best) {
                    best = arrival;
                    selected = run.id;
                }
                break;
            }
        }
        return selected;
    }

    boolean serves(RailwayOperations.Run run) { return run.id.equals(service); }

    void tick(ServerLevel level, RailwayOperations ops, Collection<RailwayOperations.Run> runs) {
        long now = level.getGameTime();
        if (now>=update) {
            service = nextService(runs);
            update = now+20;
        }
        budget = 8;
        full.clear();
        credit = Math.min(1200,credit + Crowd.STEP*plan.rateAt(ops.seconds()));
        if (credit>=1200 && people.size()<plan.capacity()) {
            var cell = free(level,Kind.SPAWN);
            if (cell!=null) {
                var walker = new Walker(random.nextInt(),cell,false);
                walker.target(free(level,Kind.WAIT));
                people.add(walker);
                credit = 0;
            }
        }
        int resumeAt = 0;
        for (var it=people.listIterator(); it.hasNext();) {
            var walker = it.next();
            if (walker.next==null && walker.goal==walker.cell) {
                if (walker.leaving) {
                    walker.release();
                    it.remove();
                    continue;
                }
                if (walker.queued && service==null) {
                    walker.target(free(level,Kind.WAIT));
                    walker.queued = false;
                } else if (!walker.queued && service!=null) {
                    var queue = free(level,Kind.QUEUE);
                    if (queue!=null) {
                        walker.target(queue);
                        walker.queued = true;
                    }
                }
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
        if (step==null || !step.open(level)) {
            if (budget<=0) return false;
            budget--;
            if (!route(level,walker,walker.goal)) {
                if (walker.queued && !zones.get(Kind.QUEUE).contains(walker.goal)) {
                    walker.queued = false;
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
                if (next.visited==search && next.cost<=cost || !move.open(level)) continue;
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
            if (c==null || Math.abs(c.feet.y-door.y)>.75) continue;
            double distance = c.feet.distanceToSqr(door);
            if (distance<nearest && c.usable(level)) {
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
                blocker.queued = false;
                blocker.target(wait);
            }
        }
        return false;
    }

    Walker invite(ServerLevel level, Cell landing) {
        if (landing.occupant!=null) {
            var at = landing.occupant;
            if (at.queued && at.goal==landing && at.cell==landing && at.next==null) return at;
            return null;
        }
        if (landing.destination!=null || budget==0) return null;
        Walker choice = null;
        double nearest = Double.MAX_VALUE;
        for (var w : people) {
            if (!w.queued || w.next!=null || w.cell!=w.goal) continue;
            double d = w.position.distanceToSqr(landing.feet);
            if (d<nearest) { nearest = d; choice = w; }
        }
        if (choice!=null) {
            budget--;
            if (route(level,choice,landing)) {
                if (choice.goal!=null) choice.goal.destination = null;
                choice.goal = landing;
                landing.destination = choice;
                choice.retry = 0;
            }
        }
        return null;
    }

    void exit(int id, Cell cell) {
        people.add(new Walker(id,cell,true));
    }
}
