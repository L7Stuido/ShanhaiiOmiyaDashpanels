package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.shanhaii.omiyadashpanels.crew.PlatformPlan.Kind;

/** A flat, painted platform graph. Walkers share paths and exits. Only final waiting and boarding targets are reserved. */
final class Platform {
    private static final int IDLE_WALKERS = 32;
    private long busyUntil = Long.MIN_VALUE;
    final BlockPos origin;
    final UUID station;
    final PlatformPlan plan;
    final List<Walker> people = new ArrayList<>();
    private final List<Attendant> staff = new ArrayList<>(2);
    private final List<Cell> viewpoints = new ArrayList<>();
    private final Set<BlockPos> excluded;
    private final Map<BlockPos,Cell> grid = new HashMap<>();
    private final EnumMap<Kind,List<Cell>> zones = new EnumMap<>(Kind.class);
    private final PriorityQueue<Candidate> frontier = new PriorityQueue<>(
            Comparator.comparingInt(Candidate::estimate).thenComparingInt(Candidate::remaining));
    private int search, budget;
    private boolean serving;
    private long clock;
    private final ArrayDeque<Integer> waitingIds=new ArrayDeque<>();
    private boolean dormant;
    private long lastDemand=Long.MIN_VALUE;

    // Keep a single queue across simulation modes. Only IDs and fractional demand are
    // needed without observers. Already alighted walkers leave the scene when unloaded.
    void background(long now,double rate) {
        if (!dormant) {
            for (var w:people) {
                if (!w.leaving) waitingIds.addLast(w.id);
                w.release();
            }
            people.clear();
            staff.clear();
            boarding.clear();
            staging.clear();
            departures.clear();
            approaching.clear();
            atPlatform.clear();
            dormant=true;
        }
        if (lastDemand==now) return;
        lastDemand=now;
        credit=rate==0 ? 0 : credit+Crowd.STEP*rate;
        while (credit>=1200 && waitingIds.size()<plan.capacity()) {
            waitingIds.addLast(random.nextInt());
            credit-=1200;
        }
        credit=Math.min(credit,1200);
    }

    void returnWalker(int id,Cell cell) {
        if (dormant) waitingIds.addLast(id);
        else people.add(new Walker(id,cell,false));
    }

    int waitingCount() {
        int count=waitingIds.size();
        for (var w:people) if (!w.leaving) count++;
        return count;
    }

    Integer takeWaiting(UUID action,Set<Integer> occupied) {
        var call=split(action);
        if (call.board()==0) return null;
        for (var it=waitingIds.iterator();it.hasNext();) {
            int id=it.next();
            if (!occupied.contains(id) && call.wantsBoard(id,!PlatformPhotography.enthusiast(id,plan.photographers()))) {
                it.remove();
                return id;
            }
        }
        return null;
    }

    // Only consult painted cells, including the same height and reach limits as landing().
    double distanceToLanding(Vec3 point) {
        int y=(int)Math.floor(origin.getY()+1+plan.floor()/16d);
        var pos=BlockPos.containing(point);
        double best=2.25;
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            var cell=grid.get(new BlockPos(pos.getX()+x,y,pos.getZ()+z));
            if (cell!=null && Math.abs(cell.feet.y-point.y)<=.75)
                best=Math.min(best,cell.feet.distanceToSqr(point));
        }
        return best;
    }
    private double credit;
    private final EnumSet<Kind> full = EnumSet.noneOf(Kind.class);
    private static final class Attendant {
        final int id;
        Cell post;
        Vec3 position;
        Cell excursion;
        long nextWalk;
        boolean returning;
        float yaw;
        long gestureUntil;
        Attendant(int id,Cell post,float yaw) {
            this.id=id;
            this.post=post;
            this.position=post.feet;
            this.yaw=yaw;
        }
    }

    private TrafficSchedule schedule;
    private int hour;
    private final Map<UUID,TrafficSchedule.Split> calls=new LinkedHashMap<>();
    private final Map<UUID,Double> departures=new HashMap<>();
    private final Set<UUID> approaching=new HashSet<>();

    void timetable(TrafficSchedule schedule,int hour) {
        this.schedule=schedule;
        this.hour=hour;
    }

    TrafficSchedule.Split split(UUID action) {
        var found=calls.get(action);
        if (found!=null) return found;
        var initial=schedule==null ? new TrafficSchedule.Split(action,-1,-1) : schedule.split(origin,action,hour);
        if (calls.size()>=64) calls.remove(calls.keySet().iterator().next());
        calls.put(action,initial);
        return initial;
    }

    static double pace(double speed,double distance,double seconds) {
        if (seconds<=0) return 2*speed;
        return Math.clamp(1.25*distance/seconds,speed,2*speed);
    }

    private record Opening(TrafficSchedule.Split split,double time, double length, double endLength) {
        double distance(double approach,boolean film) {
            return approach+(film ? endLength : length);
        }

        boolean reachable(double approach, double speed,boolean film) {
            double distance=distance(approach,film);
            return distance<time*pace(speed,distance,time);
        }
    }
    private final Map<Cell,Opening> boarding = new LinkedHashMap<>();
    private final Map<Cell,UUID> staging = new LinkedHashMap<>();
    private final Set<UUID> atPlatform = new HashSet<>();
    private final Random random = new Random();

    private record Candidate(Cell cell, int cost, int remaining) {
        int estimate() { return cost + remaining; }
    }

    // A diagonal has to fit between both side cells, even when several walkers share the same step.
    private record Move(Cell to, Cell sideX, Cell sideZ) {
        int cost() { return sideX==null ? 1000 : 1414; }

        boolean open(ServerLevel level, Cell from) {
            return to.usable(level) && Math.abs(to.feet.y-from.feet.y)<=.6 && (sideX==null ||
                    sideX.usable(level) && sideZ.usable(level) &&
                    Math.abs(sideX.feet.y-from.feet.y)<=.6 && Math.abs(sideZ.feet.y-from.feet.y)<=.6);
        }
    }

    static final class Cell {
        final Platform platform;
        final BlockPos block;
        final double plane;
        Vec3 feet;
        final List<Move> neighbors;
        final Cell square;
        private Cell[] slots;
        Cell parent;
        Move incoming;
        int cost;
        Walker destination;
        int exitCost;
        Move towardExit;
        int visited;
        long checked = -1;
        boolean clear, waiting, patrol, walkZone, exit;
        Cell(Platform platform, BlockPos block, double height) {
            this.platform = platform;
            this.block = block;
            this.plane = height;
            square=this;
            neighbors=new ArrayList<>(8);
            feet = new Vec3(block.getX()+.5,height,block.getZ()+.5);
        }

        // Distinct door lanes share the painted square and its checked edges.
        private Cell(Cell base,double dx,double dz) {
            platform = base.platform;
            square=base;
            block=base.block;
            plane=base.plane;
            neighbors=base.neighbors;
            feet=base.feet.add(dx,0,dz);
        }

        private Cell[] landings() {
            if (slots==null) slots=new Cell[]{
                    new Cell(this,-.25,-.25),new Cell(this,-.25,.25),
                    new Cell(this,.25,-.25),new Cell(this,.25,.25)};
            return slots;
        }

        int estimate(Cell goal) {
            int dx = Math.abs(block.getX()-goal.block.getX());
            int dz = Math.abs(block.getZ()-goal.block.getZ());
            return 1000*Math.max(dx,dz) + 414*Math.min(dx,dz);
        }

        boolean usable(ServerLevel level) {
            if (square!=this) {
                if (!square.usable(level)) return false;
                if (feet.y!=square.feet.y) feet=new Vec3(feet.x,square.feet.y,feet.z);
                return true;
            }
            long now = level.getGameTime();
            if (now >= checked) {
                checked = now+20;
                double surface = WalkingSurface.height(level,block,plane);
                clear = Double.isFinite(surface);
                if (clear && surface!=feet.y) {
                    feet = new Vec3(feet.x,surface,feet.z);
                    platform.visualSlots = null;
                }
            }
            return clear;
        }
    }

    static final class Walker {
        final int id;
        boolean leaving;
        long started = -1, returnAt, lastTarget;
        boolean boardForPhoto, shooting, warned;
        Cell viewpoint;

        boolean waiting() {
            return !leaving && !headingToDoor && next==null && goal==cell && cell.waiting;
        }

        void leave() {
            shooting = boardForPhoto = headingToDoor = false;
            leaving = true;
            target(null);
        }
        Cell cell, next, goal;
        final Deque<Move> path = new ArrayDeque<>();
        Vec3 position;
        float yaw;
        long retry, nextWalk;
        boolean headingToDoor;
        UUID stagingFor,doorFor;
        double rush=1, detourPace=1;

        double remaining() {
            Vec3 from=position;
            double distance=0;
            if (next!=null) {
                distance=from.distanceTo(next.feet);
                from=next.feet;
            }
            for (var move:path) {
                distance+=from.distanceTo(move.to.feet);
                from=move.to.feet;
            }
            return distance+(goal==null ? 0 : from.distanceTo(goal.feet));
        }

        Walker(int id, Cell start, boolean leaving) {
            this.id = id;
            this.leaving = leaving;
            this.cell = start;
            position = start.feet;
        }

        void target(Cell dest) {
            stagingFor=doorFor=null;
            rush=detourPace=1;
            if (goal != null && goal.destination==this) goal.destination = null;
            goal = dest;
            if (!leaving && goal != null) goal.destination = this;
            retry = 0;
            path.clear();
        }

        void release() {
            target(null);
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
            grid.computeIfAbsent(point,p -> new Cell(this,p,height));
            }
        }
        excluded=painted.get(Kind.BLOCK);
        excluded.forEach(grid::remove);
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
        // Only reserve painted waiting places. Keep spawn, exit and through-only tiles available.
        var waiting = new HashSet<>(zones.get(Kind.WAIT));
        for (var cell : zones.get(Kind.WALK)) {
            cell.patrol=true;
            cell.walkZone=true;
        }
        for (var cell : zones.get(Kind.SPAWN)) cell.patrol=false;
        for (var cell : zones.get(Kind.EXIT)) {
            cell.patrol=false;
            cell.exit=true;
        }
        waiting.removeAll(zones.get(Kind.SPAWN));
        waiting.removeAll(zones.get(Kind.EXIT));
        for (var cell : waiting) cell.patrol=true;
        for (var cell : zones.get(Kind.WAIT)) {
            cell.waiting=true;
            if (!waiting.contains(cell)) continue;
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (!waiting.contains(grid.get(cell.block.relative(side)))) {
                    viewpoints.add(cell);
                    break;
                }
            }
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
        clock=now;
        dormant=false;
        // Door and approach reports arrive after tick(). Keep the queue warm between reports.
        if (serving) busyUntil = now + 40;
        boolean busy = now <= busyUntil;
        boarding.clear();
        staging.clear();
        atPlatform.clear();
        departures.clear();
        approaching.clear();
        serving=false;
        posts(level);
        budget = 8;
        full.clear();
        if (lastDemand!=now) {
            credit = rate==0 ? 0 : Math.min(1200*Crowd.STEP,credit+Crowd.STEP*rate);
            lastDemand=now;
        }
        // Spread restoration over several ticks. Unplaced passengers stay in the queue.
        if (!busy && people.size() > IDLE_WALKERS) {
            int keep = IDLE_WALKERS;
            for (var it = people.iterator(); it.hasNext();) {
                Walker walker = it.next();
                if (walker.leaving || fan(walker)) continue;
                if (keep > 0) {
                    keep--;
                    continue;
                }
                waitingIds.addLast(walker.id);
                walker.release();
                it.remove();
            }
        }
        int materialize = busy ? 32 : Math.max(0, IDLE_WALKERS - activeOrdinary());
        for (int i=0;i<materialize && !waitingIds.isEmpty();i++) {
            var cell=free(level,Kind.WAIT);
            if (cell==null) cell=free(level,Kind.SPAWN);
            if (cell==null) break;
            var walker=new Walker(waitingIds.removeFirst(),cell,false);
            walker.target(cell.waiting ? cell : waitingPlace(level,walker));
            people.add(walker);
        }
        while (credit>=1200 && waitingCount()<plan.capacity()) {
            int id=random.nextInt();
            if (!busy && activeOrdinary() >= IDLE_WALKERS) {
                waitingIds.addLast(id);
                credit-=1200;
                continue;
            }
            var cell = free(level,Kind.SPAWN);
            if (cell==null) {
                waitingIds.addLast(id);
                credit-=1200;
                continue;
            }
            var walker = new Walker(id,cell,false);
            walker.target(waitingPlace(level,walker));
            people.add(walker);
            credit -= 1200;
        }
        credit=Math.min(credit,1200);
        int resumeAt = 0;
        for (var it=people.listIterator(); it.hasNext();) {
            var walker = it.next();
            if (walker.next==null && !walker.cell.usable(level)) {
                if (!walker.leaving) waitingIds.addLast(walker.id);
                walker.release();
                it.remove();
                continue;
            }
            if (walker.next==null) walker.position = walker.cell.feet;
            if (walker.goal!=null && !walker.goal.usable(level)) {
                walker.headingToDoor = false;
                walker.target(null);
            }
            if (walker.leaving && walker.next==null && walker.cell.square.exit) {
                walker.release();
                it.remove();
                continue;
            }
            if (!walker.leaving && walker.goal==null) walker.target(waitingPlace(level,walker));
            int before = budget;
            walk(level,walker,now);
            if (before>0 && budget==0) resumeAt = it.nextIndex();
        }
        // Resume after the last search so blocked passengers cannot monopolize future updates.
        if (resumeAt>0) Collections.rotate(people,-resumeAt);
    }

    private int activeOrdinary() {
        int count=0;
        for (var walker:people) if (!walker.leaving && !fan(walker)) count++;
        return count;
    }

    private Cell waitingPlace(ServerLevel level,Walker walker) {
        if (fan(walker) && !viewpoints.isEmpty() && walker.returnAt==0) {
            Cell shared=null;
            int start = random.nextInt(viewpoints.size());
            for (int i=0;i<viewpoints.size();i++) {
                Cell point = viewpoints.get((start+i)%viewpoints.size());
                if (point.destination!=null || !point.usable(level)) continue;
                if (!staffed(point)) return point;
                shared=point;
            }
            if (shared!=null) return shared;
        }
        return free(level,Kind.WAIT);
    }

    boolean hasPhotographers() {
        for (var w : people) if (w.boardForPhoto && !w.leaving) return true;
        return false;
    }

    private boolean fan(Walker w) {
        return PlatformPhotography.enthusiast(w.id,plan.photographers());
    }

    private void posts(ServerLevel level) {
        // The two staff are independent of ticketed passenger capacity and never reserve a door.
        staff.removeIf(a -> !a.post.usable(level));
        if (staff.size()==2) return;
        var candidates = zones.get(Kind.WAIT);
        if (candidates.size()<=2) {
            candidates = new ArrayList<>(zones.get(Kind.WALK));
            candidates.addAll(zones.get(Kind.WAIT));
        }
        for (int i=0;i<candidates.size() && staff.size()<2;i++) {
            int index = i%2==0 ? i/2 : candidates.size()-1-i/2;
            var cell = candidates.get(index);
            if (!cell.usable(level) || cell.destination!=null || staffed(cell)) continue;
            int first = origin.hashCode() ^ station.hashCode();
            int id = staff.isEmpty() || staff.getFirst().id!=first ? first : ~first;
            staff.add(new Attendant(id,cell,staff.isEmpty() ? 0 : (float)Math.PI));
        }
    }

    private boolean staffed(Cell cell) {
        for (var a : staff) if (a.post==cell || a.excursion==cell) return true;
        return false;
    }

    // Idle moves use a single checked edge, never a long detour through a platform exit.
    private Cell nearby(ServerLevel level,Cell from,boolean attendant) {
        int count = from.neighbors.size();
        if (count==0) return null;
        int start=random.nextInt(count);
        for (int i=0;i<count;i++) {
            var edge = from.neighbors.get((start+i)%count);
            Cell to=edge.to;
            if (!to.patrol || !attendant && !to.waiting || to.destination!=null || staffed(to)) continue;
            if (edge.sideX!=null && (!edge.sideX.patrol || !edge.sideZ.patrol
                    || !attendant && (!edge.sideX.waiting || !edge.sideZ.waiting))) continue;
            if (edge.open(level,from)) return to;
        }
        return null;
    }

    private void patrol(ServerLevel level,Attendant a,long now,boolean duty) {
        if (a.post.destination!=null) {
            // Passengers always own the tile. Yield locally, including when a camera claims the post.
            Cell alternate = a.excursion;
            if (alternate==null) alternate=nearby(level,a.post,true);
            else if (!alternate.usable(level) || alternate.destination!=null) alternate=null;
            if (alternate!=null) {
                a.post=alternate;
                a.excursion=alternate;
                a.returning=true;
            }
        }
        if (now<a.gestureUntil) return;
        if (a.excursion==null) {
            a.position=a.post.feet;
            if (duty) return;
            if (a.nextWalk==0) a.nextWalk=now+40+random.nextInt(160);
            if (now<a.nextWalk) return;
            a.excursion=nearby(level,a.post,true);
            a.nextWalk=now+60+random.nextInt(80);
            if (a.excursion==null) return;
        }
        if (duty || now>=a.nextWalk || !a.excursion.usable(level) || a.excursion.destination!=null)
            a.returning=true;
        Vec3 target=a.returning ? a.post.feet : a.excursion.feet;
        Vec3 delta=target.subtract(a.position);
        double distance=delta.length();
        if (distance>1e-5) a.yaw=(float)Math.atan2(delta.x,delta.z);
        double stride=Crowd.STEP*.06*PlatformPlan.pace(a.id);
        if (distance>stride) a.position=a.position.add(delta.scale(stride/distance));
        else {
            a.position=target;
            if (a.returning) {
                a.excursion=null;
                a.returning=false;
                a.nextWalk=now+100+random.nextInt(200);
            }
        }
    }

    private void stroll(ServerLevel level,long now) {
        for (var w : people) {
            if (!w.waiting() || w.stagingFor!=null || fan(w) || now<w.nextWalk) continue;
            if (w.nextWalk!=0) {
                var to=nearby(level,w.cell,false);
                if (to!=null) {
                    w.target(to);
                    w.next=to;
                }
            }
            w.nextWalk=now+100+random.nextInt(240);
        }
    }

    private void dismiss(ServerLevel level,Walker w,long now) {
        w.warned=true;
        var agent = Collections.min(staff,Comparator.comparingDouble(a -> a.position.distanceToSqr(w.position)));
        var direction = w.position.subtract(agent.position);
        agent.yaw = (float)Math.atan2(direction.x,direction.z);
        agent.gestureUntil = now+44;
        w.returnAt = now+1200;
        w.viewpoint = w.cell;
        w.shooting = false;
        var wait = free(level,Kind.WAIT);
        if (wait!=null) w.target(wait);
    }

    void photography(ServerLevel level,List<PlatformPhotography> cars) {
        long now = level.getGameTime();
        boolean duty = serving;
        for (var a : staff) {
            float aim=PlatformPhotography.aim(a.post.feet,cars);
            boolean near=Float.isFinite(aim);
            duty |= near;
            patrol(level,a,now,serving || near);
            if (near && a.excursion==null && now>=a.gestureUntil) a.yaw=aim;
        }
        if (!duty) stroll(level,now);
        for (var w : people) {
            w.shooting = false;
            if (w.leaving || !fan(w)) continue;
            if (catchingTrain(w,approaching) || catchingTrain(w,atPlatform)) {
                w.started=-1;
                w.boardForPhoto=false;
                continue;
            }
            if (w.returnAt!=0) {
                if (now<w.returnAt) continue;
                w.returnAt=0;
                if (w.viewpoint.usable(level) && w.viewpoint.destination==null) w.target(w.viewpoint);
                w.viewpoint=null;
                w.started=-1;
            }
            float desired = PlatformPhotography.aim(w.position,cars);
            if (!Float.isFinite(desired)) {
                if (w.started>=0 && now-w.lastTarget>=24) w.leave();
                continue;
            }
            w.lastTarget=now;
            if (w.boardForPhoto || w.headingToDoor || w.next!=null || w.goal!=w.cell) continue;
            double turn = Math.IEEEremainder(desired-w.yaw,2*Math.PI);
            w.yaw += (float)Math.clamp(turn,-.75,.75);
            if (Math.abs(turn)>=1) continue;
            if (w.started<0) {
                w.started=now;
                if (!w.warned && !staff.isEmpty() && random.nextInt(10)==0) {
                    dismiss(level,w,now);
                    continue;
                }
            }
            w.shooting=true;
            if (now-w.started>=80 && !boarding.isEmpty()) {
                if (random.nextInt(5)==0) {
                    w.boardForPhoto=true;
                    w.shooting=false;
                } else w.leave();
            }
        }
    }

    void snapshot(long now,List<CrowdFrame.Person> output) {
        var base = Vec3.atLowerCornerOf(origin);
        for (var w : people) {
            if (!fan(w) && !w.headingToDoor && w.stagingFor==null) continue;
            boolean idle = w.shooting || !fan(w) && (w.waiting() || w.stagingFor!=null && w.cell==w.goal && w.next==null);
            output.add(new CrowdFrame.Person(w.id,origin,w.position.subtract(base),w.yaw,0,false,idle,
                    w.shooting ? CrowdFrame.Person.FILM : CrowdFrame.Person.NORMAL));
        }
        for (var a : staff) {
            int action = now<a.gestureUntil ? CrowdFrame.Person.WARN : CrowdFrame.Person.STAFF;
            output.add(new CrowdFrame.Person(a.id,origin,a.position.subtract(base),a.yaw,0,false,false,action));
        }
    }

    private List<CrowdFrame.Slot> visualSlots;
    private long layoutSeed;

    CrowdFrame.Visual visual(int id,long now) {
        int count = waitingIds.size();
        for (var walker : people) {
            if (!walker.leaving && !fan(walker) && !walker.headingToDoor && walker.stagingFor == null) count++;
        }
        if (count == 0) return null;
        // Repainting creates a new platform. Ground sampling invalidates changed heights.
        if (visualSlots == null) {
            var base = Vec3.atLowerCornerOf(origin);
            var slots = new ArrayList<CrowdFrame.Slot>();
            layoutSeed = origin.asLong() * 0x9E3779B97F4A7C15L;
            for (var cell : grid.values()) {
                if (!cell.walkZone && !cell.waiting) continue;
                var point = cell.feet.subtract(base);
                slots.add(new CrowdFrame.Slot(point, 0, false));
                layoutSeed = layoutSeed * 31 + point.hashCode();
            }
            visualSlots = List.copyOf(slots);
        }
        return new CrowdFrame.Visual(id, origin, Vec3.ZERO, Vec3.ZERO, count, 0, false,
                layoutSeed, visualSlots, 0);
    }

    private Cell free(ServerLevel level,Kind kind) {
        if (full.contains(kind)) return null;
        var options = zones.get(kind);
        int start = random.nextInt(options.size());
        Cell shared = null;
        for (int i=0; i<options.size(); i++) {
            var c = options.get((start+i)%options.size());
            if (c.destination!=null || !c.usable(level)) continue;
            if (!staffed(c)) return c;
            shared=c;
        }
        if (shared!=null) return shared;
        full.add(kind);
        return null;
    }

    private void walk(ServerLevel level,Walker walker,long now) {
        double remaining = plan.speedFor(walker.id)*Math.max(walker.rush,walker.detourPace)*Crowd.STEP/20;
        while (remaining>1e-6) {
            if (walker.next==null && !reserveNext(level,walker,now)) return;
            Vec3 delta = walker.next.feet.subtract(walker.position);
            double length = delta.length();
            walker.yaw = (float)Math.atan2(delta.x,delta.z);
            if (length>remaining) {
                walker.position = walker.position.add(delta.scale(remaining/length));
                return;
            }
            walker.cell = walker.next;
            walker.next = null;
            walker.position = walker.cell.feet;
            remaining -= length;
        }
    }

    // A single multi-source shortest-path field for every alighting passenger.
    // Recheck a step before using it, so a new obstruction stops movement immediately.
    private long exitsExpire=Long.MIN_VALUE;

    private Move exitStep(ServerLevel level,Cell cell,long now) {
        if (now>=exitsExpire) {
            exitsExpire=now+40;
            frontier.clear();
            for (var point:grid.values()) {
                point.towardExit=null;
                point.exitCost=Integer.MAX_VALUE;
            }
            for (var exit:zones.get(Kind.EXIT)) {
                if (!exit.usable(level)) continue;
                exit.exitCost=0;
                frontier.add(new Candidate(exit,0,0));
            }
            while (!frontier.isEmpty()) {
                var current=frontier.remove();
                if (current.cost!=current.cell.exitCost) continue;
                for (var edge:current.cell.neighbors) {
                    var source=edge.to;
                    int cost=current.cost+edge.cost();
                    if (cost>=source.exitCost || !source.usable(level)) continue;
                    var toward=new Move(current.cell,edge.sideX,edge.sideZ);
                    if (!toward.open(level,source)) continue;
                    source.towardExit=toward;
                    source.exitCost=cost;
                    frontier.add(new Candidate(source,cost,0));
                }
            }
        }
        var step=cell.square.towardExit;
        if (step!=null && !step.open(level,cell)) {
            exitsExpire=Math.min(exitsExpire,now+Crowd.STEP);
            return null;
        }
        return step;
    }

    // Stable per-passenger variation. Keep the verified route unless both legs
    // of a small lateral offset fit on the painted floor and meet the deadline.
    private void spread(ServerLevel level, Walker walker, Opening opening) {
        walker.detourPace=1;
        if (walker.path.size()<4) return;
        Cell start=walker.next==null ? walker.cell : walker.next;
        Cell end=walker.path.getLast().to;
        int dx=end.block.getX()-start.block.getX();
        int dz=end.block.getZ()-start.block.getZ();
        int span=Math.max(Math.abs(dx),Math.abs(dz));
        if (span<4) return;
        int seed=walker.id*0x9e3779b9;
        int width=Math.min(3,span/4);
        int offset=Math.floorMod(seed^(seed>>>16),2*width+1)-width;
        if (offset==0) return;
        double original=length(start,walker.path);
        double limit=original+Math.min(2.6,original*.20);
        if (opening!=null) {
            double approach=walker.next==null ? 0 : walker.position.distanceTo(start.feet);
            double spare=opening.time*plan.speedFor(walker.id)
                    -opening.distance(approach,walker.boardForPhoto);
            if (spare<=original) return;
            limit=Math.min(limit,spare);
        }
        double mid=.35+((seed>>>8)&255)*(.30/255);
        boolean alongZ=Math.abs(dz)>=Math.abs(dx);
        var alternate=new ArrayDeque<Move>(span+4);
        // Try the preferred side, then mirror it, then narrow the offset.
        int side=offset;
        while (side!=0) {
            int lateral=side;
            if (Integer.signum(side)==Integer.signum(offset)) side=-side;
            else side=-side-Integer.signum(offset);
            var halfway=start.block.offset((int)Math.round(dx*mid)+(alongZ ? lateral : 0),0,
                    (int)Math.round(dz*mid)+(alongZ ? 0 : lateral));
            var via=grid.get(halfway);
            if (via==null || via==start.square || via==end.square) continue;
            alternate.clear();
            if (!line(level,start,via,alternate) || !line(level,via,end,alternate)) continue;
            double distance=length(start,alternate);
            if (distance>limit) continue;
            if (!walker.leaving && distance>original) walker.detourPace=distance/original;
            walker.path.clear();
            walker.path.addAll(alternate);
            return;
        }
    }

    private static double length(Cell from,Deque<Move> path) {
        double length=0;
        for (var step:path) {
            length+=from.feet.distanceTo(step.to.feet);
            from=step.to;
        }
        return length;
    }

    // Rasterize through the existing graph. Diagonal edges require both
    // adjacent squares, and the final step preserves the assigned door slot.
    private static boolean line(ServerLevel level,Cell from,Cell end,Deque<Move> path) {
        int x=from.block.getX(), z=from.block.getZ();
        int dx=end.block.getX()-x, dz=end.block.getZ()-z;
        int steps=Math.max(Math.abs(dx),Math.abs(dz));
        for (int i=1;i<=steps;i++) {
            int tx=x+(int)Math.round((double)dx*i/steps);
            int tz=z+(int)Math.round((double)dz*i/steps);
            Move edge=null;
            for (var candidate:from.neighbors) {
                if (candidate.to.block.getX()==tx && candidate.to.block.getZ()==tz) {
                    edge=candidate;
                    break;
                }
            }
            if (edge==null) return false;
            if (i==steps && end!=end.square) edge=new Move(end,edge.sideX,edge.sideZ);
            if (!edge.open(level,from)) return false;
            path.addLast(edge);
            from=edge.to;
        }
        return true;
    }

    private boolean reserveNext(ServerLevel level, Walker walker, long now) {
        if (walker.leaving) {
            if (walker.cell.square.exit) return false;
            if (!walker.path.isEmpty() && !walker.path.getFirst().open(level,walker.cell)) walker.path.clear();
            if (walker.path.isEmpty()) {
                // Reuse a bounded stretch of the shared exit field, with no per-person A*.
                Cell cell=walker.cell;
                for (int i=0;i<64 && !cell.square.exit;i++) {
                    var move=exitStep(level,cell,now);
                    if (move==null) break;
                    walker.path.addLast(move);
                    cell=move.to;
                }
                if (walker.path.isEmpty()) return false;
                spread(level,walker,null);
            }
            walker.next=walker.path.removeFirst().to;
            return true;
        }
        if (walker.goal==null || walker.goal==walker.cell || walker.retry>now) return false;
        var step = walker.path.peekFirst();
        if (step==null || !step.open(level,walker.cell)) {
            if (budget<=0) return false;
            budget--;
            if (!route(level,walker,walker.goal)) {
                walker.headingToDoor=false;
                walker.target(null);
                walker.retry = now+12;
                return false;
            }
        }
        walker.next = walker.path.removeFirst().to;
        return true;
    }

    private boolean route(ServerLevel level,Walker walker,Cell dest) {
        walker.path.clear();
        walker.detourPace=1;
        frontier.clear();
        // A walking passenger can accept a door and finish the current step.
        Cell start = walker.next==null ? walker.cell : walker.next;
        if (start.square==dest.square && start!=dest) {
            walker.path.add(new Move(dest,null,null));
            return true;
        }
        if (start==dest) return true;
        start.visited = ++search;
        start.cost = 0;
        frontier.add(new Candidate(start,0,start.estimate(dest)));
        while (!frontier.isEmpty()) {
            var current = frontier.remove();
            var cell = current.cell;
            if (current.cost!=cell.cost) continue;
            if (cell==dest) {
                for (Cell p=dest;p!=start;p=p.parent) walker.path.addFirst(p.incoming);
                return true;
            }
            for (var move : cell.neighbors) {
                // Enter the assigned sub-position directly from the last adjacent square.
                if (move.to==dest.square && dest!=dest.square)
                    move=new Move(dest,move.sideX,move.sideZ);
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
        return false;
    }

    // Only explicit WALK cells (including legacy QUEUE) behind the boarding edge qualify.
    void stage(ServerLevel level,UUID action,Vec3 edge,Vec3 outward) {
        var initial=landing(level,edge);
        if (initial==null) return;
        serving=true;
        approaching.add(action);
        int depthLimit=split(action).board()>0 ? 5 : 2;
        for (int depth=1;depth<=depthLimit;depth++) {
            Vec3 target=edge.add(outward.scale(depth+.45));
            var cell=grid.get(new BlockPos((int)Math.floor(target.x),
                    (int)Math.floor(origin.getY()+1+plan.floor()/16d),(int)Math.floor(target.z)));
            if (Math.abs(outward.x*outward.z)>.01) {
                Cell best=null;
                double nearest=2.25;
                var at=BlockPos.containing(target.x,initial.block.getY(),target.z);
                for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                    var option=grid.get(at.offset(dx,0,dz));
                    if (option==null || !option.walkZone || !option.patrol || staging.containsKey(option)
                            || option.feet.subtract(edge).dot(outward)<=.65 || !option.usable(level)) continue;
                    double d=option.feet.distanceToSqr(target);
                    if (d<nearest) { best=option; nearest=d; }
                }
                cell=best;
            }
            if (cell!=null && cell.walkZone && cell.patrol && cell.usable(level)
                    && Math.abs(cell.feet.y-target.y)<=.75 && cell.feet.subtract(edge).dot(outward)>.65)
                staging.putIfAbsent(cell,action);
        }
    }

    void berthed(UUID action) {
        serving=true;
        atPlatform.add(action);
    }

    void boardingAt(UUID action,double time,Cell landing) {
        berthed(action);
        if (split(action).board()<=0) return;
        departures.put(action,time);
        // Retain a queue even while every individual threshold is occupied.
        var square=landing.square;
        for (var edge:square.neighbors) {
            var target=edge.to;
            if (target.walkZone && target.patrol && target.slots==null)
                staging.putIfAbsent(target,action);
        }
    }

    private boolean willing(Walker w,TrafficSchedule.Split split) {
        return !w.leaving && split.wantsBoard(w.id,!fan(w) || w.boardForPhoto);
    }

    private boolean catchingTrain(Walker w,Set<UUID> actions) {
        for (var action:actions) {
            var current=split(action);
            if (current.board()>0 && willing(w,current)) return true;
        }
        return false;
    }

    private void stagePassengers(ServerLevel level) {
        if (staging.isEmpty() || budget<=0) return;
        for (var entry:staging.entrySet()) {
            if (budget<=0) return;
            var cell=entry.getKey();
            var call=split(entry.getValue());
            if (call.board()==0) continue;
            if (cell.destination!=null || !cell.usable(level) || staffed(cell) || boarding.containsKey(cell)) continue;
            Walker best=null;
            double distance=Double.POSITIVE_INFINITY;
            for (var w:people) {
                if (w.headingToDoor || w.stagingFor!=null || !willing(w,call) || w.retry>level.getGameTime()) continue;
                if (call.board()<0 && (!w.waiting() || fan(w))) continue;
                double d=w.position.distanceToSqr(cell.feet);
                if (d<distance) { best=w; distance=d; }
            }
            if (best==null) {
                if (approaching.size()+departures.size()<=1) break;
                continue;
            }
            budget--;
            if (!route(level,best,cell)) {
                best.retry=level.getGameTime()+12;
                continue;
            }
            var departure=departures.get(entry.getValue());
            spread(level,best,departure==null ? null : new Opening(call,departure,2,2));
            if (best.goal!=null) best.goal.destination=null;
            best.goal=cell;
            cell.destination=best;
            best.stagingFor=entry.getValue();
        }
    }

    Cell landing(ServerLevel level, Vec3 door) {
        return landing(level,door,null,null,null,null);
    }

    Cell landing(ServerLevel level, Vec3 door,Set<Cell> used) {
        return landing(level,door,used,null,null,null);
    }

    private boolean clearApproach(ServerLevel level,Cell slot, Vec3 sill) {
        // A missing cell between train and edge can be the platform gap. Once on
        // the painted platform never jump a blocked tile or leave the platform.
        boolean reached=false;
        for (int i=1;i<6;i++) {
            var pos=BlockPos.containing(sill.lerp(slot.feet,i/6d)).atY(slot.block.getY());
            if (excluded.contains(pos)) return false;
            var tile=grid.get(pos);
            if (tile==null) {
                if (reached) return false;
            } else {
                reached=true;
                if (!tile.usable(level)) return false;
            }
        }

        for (var move:slot.neighbors) {
            // A diagonal move still needs both side squares. An axial approach
            // gives a valid final step even along a staircase-shaped platform.
            if (move.sideX==null && Math.abs(move.to.feet.y-slot.feet.y)<=.6 && move.to.usable(level)) return true;
        }
        return false;
    }

    Cell landing(ServerLevel level,Vec3 door,Set<Cell> used,Vec3 threshold,Vec3 outward,Cell previous) {
        Cell best = null;
        double nearest = 2.25;
        var block = BlockPos.containing(door);
        int y = (int)Math.floor(origin.getY()+1+plan.floor()/16d);
        for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) {
            var c = grid.get(new BlockPos(block.getX()+x,y,block.getZ()+z));
            if (c==null || !c.usable(level) || Math.abs(c.feet.y-door.y)>.75) continue;
            if (used==null) {
                double distance=c.feet.distanceToSqr(door);
                if (distance<nearest) { nearest=distance; best=c; }
                continue;
            }
            for (var slot:c.landings()) {
                if (used.contains(slot) || !slot.usable(level)) continue;
                double distance=slot.feet.distanceToSqr(door);
                if (outward!=null) {
                    var delta=slot.feet.subtract(threshold);
                    double depth=delta.dot(outward);
                    double lateral=Math.abs(delta.x*outward.z-delta.z*outward.x);
                    if (depth<.50 || depth>1.95 || lateral>.83) continue;
                    if (slot!=previous && distance+lateral*lateral-.45>=nearest) continue;
                    if (!clearApproach(level,slot,threshold)) continue;
                    if (slot==previous) return slot;
                    distance+=lateral*lateral;
                    if (slot.destination!=null) distance+=slot.destination.headingToDoor ? -.45 : .28;
                }
                if (distance<nearest) { nearest=distance; best=slot; }
            }
        }
        return best;
    }

    boolean hasCandidate(UUID action) {
        var call=split(action);
        if (call.board()==0) return false;
        for (var w:people) if (willing(w,call)) return true;
        return false;
    }

    boolean makeRoom(Cell landing) {
        serving=true;
        return landing.destination==null;
    }

    Walker invite(UUID action,Cell landing, double time, double length, double endLength) {
        serving=true;
        var call=split(action);
        if (call.board()==0) return null;
        var opening = new Opening(call,time,length,endLength);
        Walker at = landing.destination;
        if (at!=null && !at.leaving && at.next==null && at.cell==landing && at.goal==landing) {
            if (!willing(at,call) || call.board()<0 && at.boardForPhoto && !Double.isFinite(endLength)) {
                boarding.put(landing,opening);
                return null;
            }
            if (opening.reachable(0,plan.speedFor(at.id),call.board()<0 && at.boardForPhoto)) {
                if (call.board()>=0) at.boardForPhoto=false;
                return at;
            }
            return null;
        }
        boarding.put(landing,opening);
        return null;
    }

    // All cars report their actual openings first. Assign the nearest reachable pair, then
    // remove both from this round. Each landing slot has one reservation.
    void assignDoors(ServerLevel level) {
        for (var w : people) {
            w.rush=1;
            if (w.stagingFor!=null && !atPlatform.contains(w.stagingFor)
                    && !w.stagingFor.equals(staging.get(w.goal))
                    && !(staging.size()<people.size() && approaching.contains(w.stagingFor)
                    && split(w.stagingFor).board()>0)) w.target(free(level,Kind.WAIT));
            if (!w.headingToDoor) continue;
            var opening = boarding.get(w.goal);
            if (opening==null || !opening.split.action().equals(w.doorFor) || !willing(w,opening.split)
                    || !opening.reachable(w.remaining(),plan.speedFor(w.id),w.boardForPhoto)) {
                w.headingToDoor = false;
                w.target(free(level,Kind.WAIT));
            }
        }
        if (boarding.isEmpty() && staging.isEmpty() && departures.isEmpty()) return;
        var targets=new LinkedHashMap<>(boarding);
        assignOpenings(level);
        stagePassengers(level);
        extendQueue(level);
        for (var w:people) {
            if (w.leaving || !w.headingToDoor && w.stagingFor==null) continue;
            var opening=targets.get(w.goal);
            double speed=plan.speedFor(w.id);
            if (w.headingToDoor && opening!=null) {
                w.rush=pace(speed,opening.distance(w.remaining(),w.boardForPhoto),opening.time)/speed;
            } else if (w.stagingFor!=null && departures.containsKey(w.stagingFor)) {
                w.rush=pace(speed,w.remaining()+2,departures.get(w.stagingFor))/speed;
            }
        }
    }

    // A single short door apron can fill long before the waiting area empties.
    // Extend the line over the painted walk zone, leaving the landing itself clear.
    private void extendQueue(ServerLevel level) {
        if (budget<=0 || staging.isEmpty() || staging.size()>=people.size()) return;
        int waiting=0;
        for (var w:people) {
            if (!w.headingToDoor && w.stagingFor==null && w.retry<=clock
                    && (catchingTrain(w,approaching) || catchingTrain(w,atPlatform))) waiting++;
        }
        if (waiting==0) return;
        var seeds=new ArrayDeque<Cell>();
        for (var entry:staging.entrySet()) {
            if (split(entry.getValue()).board()>0) seeds.add(entry.getKey());
        }
        int limit=staging.size()+Math.min(500,waiting*3);
        int first=staging.size();
        while (!seeds.isEmpty() && staging.size()<limit) {
            var cell=seeds.removeFirst();
            for (var edge:cell.neighbors) {
                var next=edge.to;
                if (edge.sideX!=null || !next.walkZone || !next.patrol || next.slots!=null
                        || staging.containsKey(next) || !next.usable(level)) continue;
                staging.put(next,staging.get(cell));
                seeds.addLast(next);
            }
        }
        if (staging.size()>first) stagePassengers(level);
    }

    private record Invitation(Walker walker,double distance) {}

    private Invitation nearest(Cell cell,Opening opening) {
        var call=opening.split;
        Walker choice=null;
        double nearest=Double.POSITIVE_INFINITY;
        for (var w:people) {
            if (w.headingToDoor || w.retry>clock || !willing(w,call)) continue;
            if (call.board()<0 && w.stagingFor==null && (w.next==null ? w.cell!=w.goal
                    : w.next!=w.goal || !w.cell.waiting || !w.next.waiting)) continue;
            if (w.stagingFor!=null && !call.action().equals(w.stagingFor)) continue;
            double distance=w.next==null ? w.position.distanceTo(cell.feet)
                    : w.position.distanceTo(w.next.feet)+w.next.feet.distanceTo(cell.feet);
            if (distance>=nearest || !opening.reachable(distance,plan.speedFor(w.id),w.boardForPhoto)) continue;
            choice=w;
            nearest=distance;
        }
        return new Invitation(choice,nearest);
    }

    private void assignOpenings(ServerLevel level) {
        if (boarding.isEmpty()) return;
        boarding.keySet().removeIf(cell -> cell.destination!=null);
        // Positions are fixed during this round. Only a winner or a failed route
        // invalidates another lane's nearest passenger.
        var cache=new HashMap<Cell,Invitation>();
        budget=Math.max(budget,Math.min(20,boarding.size()));
        while (budget>0 && !boarding.isEmpty()) {
            Cell landing=null;
            Walker choice=null;
            double nearest=Double.POSITIVE_INFINITY;
            for (var entry:boarding.entrySet()) {
                var cell=entry.getKey();
                var offer=cache.get(cell);
                if (offer==null || offer.walker!=null && (offer.walker.headingToDoor || offer.walker.retry>clock)) {
                    offer=nearest(cell,entry.getValue());
                    cache.put(cell,offer);
                }
                if (offer.distance>=nearest) continue;
                nearest=offer.distance;
                choice=offer.walker;
                landing=cell;
            }
            if (choice==null) return;
            budget--;
            if (!route(level,choice,landing)) {
                choice.retry = level.getGameTime()+12;
                continue;
            }
            var opening=boarding.get(landing);
            spread(level,choice,opening);
            if (choice.goal!=null) choice.goal.destination=null;
            choice.goal = landing;
            if (!opening.reachable(choice.remaining(),plan.speedFor(choice.id),choice.boardForPhoto)) {
                choice.target(waitingPlace(level,choice));
                choice.retry=clock+12;
                continue;
            }
            choice.doorFor=opening.split.action();
            choice.stagingFor=null;
            choice.headingToDoor = true;
            landing.destination = choice;
            boarding.remove(landing);
        }
    }

    void exit(int id, Cell cell) {
        people.add(new Walker(id,cell,true));
    }
}
