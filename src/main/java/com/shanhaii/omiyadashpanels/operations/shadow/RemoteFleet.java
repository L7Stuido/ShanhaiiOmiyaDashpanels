package com.shanhaii.omiyadashpanels.operations.shadow;

import com.google.gson.Gson;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;
import com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler;
import com.shanhaii.omiyadashpanels.consist.PlacementGuard;
import com.shanhaii.omiyadashpanels.consist.ConsistService;
import com.shanhaii.omiyadashpanels.consist.PlacementWorld;
import com.shanhaii.omiyadashpanels.crew.CrewService;
import com.shanhaii.omiyadashpanels.operations.RailPosition;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.compat.simurail.PlacementTrainMembership;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** A remote run owns its original body IDs until the entire consist has returned.
 * The timetable continues to own stops, doors, passenger exchange and reversals. */
public final class RemoteFleet extends SavedData {
    private static final Gson JSON = new Gson();
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(RemoteFleet.class);
    private static final TicketType<UUID> WAKE = TicketType.create("omiya_rehydrate", UUID::compareTo, 80);
    public static final boolean ENABLED = Boolean.getBoolean("omiya.remote.enabled");

    private record Plan(UUID run, UUID action, int firstStep, List<Double> waypoints, String number, String train, UUID owner, List<UUID> bodies,
                        RemoteCorridor line, double target, double limit, double acceleration,
                        double powerPerTonne, double brake, List<CrewService.Manifest> passengers) {}

    private static final class Trip {
        final Plan plan;
        final ListTag cars;
        final List<net.minecraft.world.phys.AABB> bounds;
        ShadowMotion.State state;
        boolean waking;
        boolean suspended;
        long nextAttempt;
        String hold = "";

        Trip(Plan plan, ListTag cars, ShadowMotion.State state) {
            this.plan = plan;
            this.cars = cars;
            this.bounds = RemoteBodies.boxes(cars,Vec3.ZERO);
            this.state = state;
        }

        PhysicalTrainView view(String dimension) {
            var line = plan.line;
            double x = state.position();
            var center = line.at(x);
            var head = line.at(x + line.front());
            var tail = line.at(x - line.back());
            var spans = line.occupied(x);
            var carsView = new ArrayList<PhysicalTrainView.PhysicalCarView>();
            for (var box : bounds) {
                var pos = box.getCenter().add(line.tangent().scale(x));
                carsView.add(new PhysicalTrainView.PhysicalCarView(pos.x, pos.y, pos.z));
            }
            var current = line.spans().stream().filter(s -> s.overlaps(x,x)).findFirst().orElseThrow();
            var leading = line.spans().stream().filter(s -> s.overlaps(x+line.front(),x+line.front()))
                    .findFirst().orElseThrow();
            return new PhysicalTrainView(plan.train, plan.owner, plan.number, "", plan.number, "#398bb0",
                    true, dimension, center.x, center.y, center.z, state.speed(), current.edge(),
                    current.heading(), leading.edge(),
                    head.x, head.y, head.z, tail.x, tail.y, tail.z, carsView, line.groups(x), spans.keySet(), spans);
        }
    }

    // Keep destination chunks alive for the handoff to the normal OmiyaSignals tickets.
    // Ticket timeouts do not advance once Minecraft enters stopServer().
    private record Lease(Set<ChunkPos> chunks, long until) {}
    private final Map<UUID,Lease> leases = new HashMap<>();

    private void release(ServerLevel level, boolean all) {
        var iterator = leases.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!all && level.getGameTime() < entry.getValue().until) continue;
            for (var chunk : entry.getValue().chunks)
                level.getChunkSource().removeRegionTicket(WAKE,chunk,2,entry.getKey(),true);
            iterator.remove();
        }
    }

    public static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) get(level).release(level,true);
    }

    private final Map<UUID,Trip> trips = new LinkedHashMap<>();
    private final Map<UUID,Long> cooldown = new HashMap<>();
    private final Map<UUID,Runnable> pending = new LinkedHashMap<>();

    private static RemoteFleet get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(RemoteFleet::new, RemoteFleet::load),
                "omiya_remote_fleet");
    }

    private static RemoteFleet load(CompoundTag root, HolderLookup.Provider registries) {
        var fleet = new RemoteFleet();
        for (Tag value : root.getList("trips", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            var plan = JSON.fromJson(new String(tag.getByteArray("plan"), StandardCharsets.UTF_8), Plan.class);
            var trip = new Trip(plan, tag.getList("cars", Tag.TAG_COMPOUND),
                    new ShadowMotion.State(tag.getDouble("metres"), tag.getDouble("speed")));
            // Reacquire authority from physical ATS after any restart, even if the option was disabled.
            trip.waking = true;
            trip.suspended = true;
            fleet.trips.put(plan.run, trip);
        }
        return fleet;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Trip trip : trips.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putByteArray("plan", JSON.toJson(trip.plan).getBytes(StandardCharsets.UTF_8));
            entry.putDouble("metres", trip.state.position());
            entry.putDouble("speed", trip.state.speed());
            entry.put("cars", trip.cars.copy());
            list.add(entry);
        }
        tag.put("trips", list);
        return tag;
    }

    public static boolean owns(ServerLevel level, UUID run) { return get(level).trips.containsKey(run); }

    public static boolean virtualTicket(ServerLevel level, UUID owner) {
        for (Trip trip : get(level).trips.values()) if (trip.plan.owner.equals(owner)) return true;
        return false;
    }

    public static boolean reserved(ServerLevel level, Collection<String> edges) {
        for (var trip : get(level).trips.values())
            if (!Collections.disjoint(edges, trip.plan.line.reservation(trip.state.position()))) return true;
        return false;
    }

    public static List<PhysicalTrainView> withRemote(MinecraftServer server, List<PhysicalTrainView> live) {
        var result = new ArrayList<>(live);
        for (var level : server.getAllLevels()) {
            for (Trip trip : get(level).trips.values()) {
                if (live.stream().noneMatch(v -> v.ticketOwner().equals(trip.plan.owner)))
                    result.add(trip.view(level.dimension().location().toString()));
            }
        }
        return List.copyOf(result);
    }

    static boolean approaching(RemoteCorridor line, double x, double speed, Vec3 player, Vec3 velocity, int distance) {
        // Closest approach over the next six seconds, in the moving train's reference frame.
        Vec3 relative = player.subtract(line.at(x));
        Vec3 rate = velocity.subtract(line.tangent().scale(speed));
        double t = Math.clamp(-relative.dot(rate) / Math.max(1e-9, rate.lengthSqr()), 0, 6);
        Vec3 projected = relative.add(rate.scale(t));
        double along = Math.clamp(projected.dot(line.tangent()), -line.back(), line.front());
        return projected.subtract(line.tangent().scale(along)).lengthSqr() < (double) distance * distance;
    }

    private static boolean nearby(ServerLevel level, RemoteCorridor line, double x, double speed, int margin) {
        int radius = Math.max(192, level.getServer().getPlayerList().getViewDistance() * 16) + margin;
        for (var player : level.players()) {
            var pos = PlacementWorld.projectEntity(level, player).getCenter();
            if (approaching(line,x,speed,pos,player.getDeltaMovement().scale(20),radius)
                    || approaching(line,x,0,pos,Vec3.ZERO,radius)) return true;
        }
        return false;
    }

    /** Called only after the real timetable has checked ATS, braking, doors and authority.
     * Mutating sublevels in a panel iteration would invalidate the controller and the bogey lists. */
    public static void offer(ServerLevel level, Run run, RailPosition position, String train,
                             List<Double> waypoints, double limit, TrainControlModule desk, double brake) {
        double distance = waypoints.getLast();
        if (!ENABLED || train == null || train.isBlank() || run.paused || run.controller == null
                || run.step >= run.route.steps().size() || run.departureAirPending || distance < 48
                || !(limit > 0 && brake > 0) || position.speed() < -.01) return;
        var fleet = get(level);
        if (fleet.trips.containsKey(run.id) || fleet.cooldown.getOrDefault(run.id,0L) > level.getGameTime()) return;
        fleet.cooldown.put(run.id,level.getGameTime()+20);
        UUID action = run.actionId();
        fleet.pending.put(run.id, () -> {
            if (run.paused || !action.equals(run.actionId()) || run.doorsOpenedAt != null
                    || !Set.of("RUNNING","APPROACH_ORIGIN").contains(run.state)) return;
            try {
                var container = SubLevelContainer.getContainer(level);
                if (!(container.getSubLevel(position.vehicle()) instanceof ServerSubLevel lead)
                        || !desk.automatic() || desk.emergency() || run.placement != null && !run.placement.unattended()
                        || !ConsistService.permitsDesk(level,run,position.vehicle(),desk)) return;
                var power = SimurailTractionBackend.remotePower(level, desk, lead);
                if (power == null) return;
                fleet.enter(level, run, position, train, waypoints, limit, power.start(), power.powerPerTonne(), brake);
            } catch (RuntimeException error) {
                LOG.debug("Remote admission deferred for {}", run.trainNumber, error);
                fleet.cooldown.put(run.id, level.getGameTime() + 60);
            }
        });
    }

    private void enter(ServerLevel level, Run run, RailPosition position, String train, List<Double> waypoints,
                       double limit, double acceleration, double powerPerTonne, double brake) {
        double distance = waypoints.getLast();
        var container = SubLevelContainer.getContainer(level);
        if (!(container.getSubLevel(position.vehicle()) instanceof ServerSubLevel seed)) return;
        var bodies = TrainDynamicsSampler.connectedBodies(level, seed);
        var ids = bodies.stream().map(ServerSubLevel::getUniqueId).toList();
        var set = Set.copyOf(ids);
        if (ids.isEmpty() || !ids.contains(position.vehicle()) || run.placementBodies != null
                && !set.equals(Set.copyOf(run.placementBodies))) return;
        if (trips.values().stream().anyMatch(t -> !Collections.disjoint(t.plan.bodies, ids))) return;
        double back = 0, front = 0;
        var edge = position.edge();
        var origin = edge.getPosition(position.graph(), position.position() / edge.getLength());
        var axis = edge.getPosition(position.graph(), 1).subtract(edge.getPosition(position.graph(), 0)).normalize();
        for (var body : bodies) {
            var box = PlacementWorld.box(body.boundingBox());
            double centre = box.getCenter().subtract(origin).dot(axis);
            double radius = (box.getXsize()*Math.abs(axis.x) + box.getYsize()*Math.abs(axis.y)
                    + box.getZsize()*Math.abs(axis.z)) * .5;
            back = Math.max(back, radius - centre);
            front = Math.max(front, radius + centre);
        }
        double speed = Math.max(0,position.speed());
        var line = RemoteCorridor.scan(position, back + .25, front + .25, Math.min(4096,distance));
        if (brake + 9.81*line.tangent().y <= 0) return;
        double target = Math.min(distance, line.clearance());
        if (target < 48 || target - approach(speed, brake) < Math.max(8,speed*4) || nearby(level,line,0,speed,128) || PlacementGuard.blocksEdges(level,line.reservation(0))) {
            cooldown.put(run.id,level.getGameTime()+60);
            return;
        }
        var owners = PlacementTrainMembership.ownedTickets(level,set);
        if (owners.size() != 1) throw new IllegalStateException("缺少唯一的列车标识");
        var plan = new Plan(run.id, run.actionId(), run.step, List.copyOf(waypoints), run.trainNumber, train, owners.iterator().next(), ids, line,
                target, limit, acceleration, powerPerTonne, brake, CrewService.manifests(level,set));
        var motion = new ShadowMotion.State(0,speed);
        var first = advance(plan,motion);
        if (target - first.position() <= approach(first.speed(),brake) + Math.max(8, speed*4)) {
            cooldown.put(run.id,level.getGameTime()+100);
            return;
        }
        if (blocked(level, plan, 0)) {
            cooldown.put(run.id, level.getGameTime()+20);
            return;
        }
        var cars = RemoteBodies.capture(level, ids, line);
        var trip = new Trip(plan, cars, motion);
        trips.put(run.id,trip);
        setDirty();
        try {
            RemoteBodies.detach(level,ids);
            TrainDynamicsSampler.forget(level);
            LOG.info("Remote detached {} run={} cars={} speed={} target={}",run.trainNumber,run.id,ids.size(),speed,target);
        } catch (RuntimeException failure) {
            trip.waking = true;
            trip.suspended = true;
            LOG.error("Remote detach incomplete {}", run.id, failure);
        }
    }

    static double approach(double speed, double brake) {
        double brakingDistance = speed*speed / (2 * brake);
        return Math.max(12, brakingDistance * 1.55 + speed*1.5 + 2);
    }

    private static ShadowMotion.State advance(Plan plan, ShadowMotion.State state) {
        double traction = Math.min(plan.acceleration, plan.powerPerTonne / Math.max(1, state.speed()));
        return ShadowMotion.advance(state, plan.target, plan.limit, traction, plan.brake, plan.line.tangent().y, 1);
    }

    private static boolean blocked(ServerLevel level, Plan plan, double x) {
        var data = DispatchSavedData.get(level.getServer());
        var edges = plan.line.reservation(x);
        for (var span : plan.line.spans()) {
            if (span.group()!=null && edges.contains(span.edge())
                    && (data.isSectionClosed(span.group()) || data.isEmergencyGroup(span.group()))) return true;
        }
        for (var stop : data.emergencyStops()) {
            if (!stop.active() || !level.dimension().location().toString().equals(stop.dimension())) continue;
            var offset = new Vec3(stop.x(),stop.y(),stop.z()).subtract(plan.line.origin());
            double at = Math.clamp(offset.dot(plan.line.tangent()), x-plan.line.back(), plan.target+plan.line.front());
            if (offset.distanceTo(plan.line.tangent().scale(at)) <= stop.radius()+3) return true;
        }
        for (var section : data.signalSections()) if (!Collections.disjoint(section.edgeIds(),edges)
                && (section.closed() || data.isSectionClosed(section.id()))) return true;
        var snapshots = OmiyaEvents.snapshotsFor(level.getServer());
        if (snapshots == null) return true;
        for (var route : data.activeStationRoutes().values()) {
            if (!Collections.disjoint(route.crossingEdges(),edges)) return true;
            if (!Collections.disjoint(route.pathEdgeIds(),edges) && !route.occupyingTrainId().isEmpty()
                    && !route.occupyingTrainId().equals(plan.train)) return true;
        }
        for (var other : snapshots.physicalTrains()) if (!plan.owner.equals(other.ticketOwner())
                && !Collections.disjoint(edges,other.occupiedEdges())) return true;
        return false;
    }

    private static boolean authority(ServerLevel level, Trip trip) {
        var snapshots = OmiyaEvents.snapshotsFor(level.getServer());
        if (snapshots == null) return false;
        var plan = trip.plan;
        double x = trip.state.position();
        for (var span : plan.line.spans()) {
            if (!span.overlaps(x,x) || x == span.end()) continue;
            var sample = new PhysicalSignalSample(plan.train, level.dimension().location().toString(),
                    span.edge(), span.heading(), trip.state.speed(), span.extent(x,x).low());
            var aspect = snapshots.signalSections().signalForTrain(sample);
            return aspect != null && aspect.permitsMovement() && !aspect.coupling()
                    && (aspect.power() != 3 || plan.limit <= 45/3.6);
        }
        return false;
    }

    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var ops = RailwayOperations.get(server);
        for (var level : server.getAllLevels()) {
            var fleet = get(level);
            fleet.release(level,false);
            fleet.cooldown.values().removeIf(until -> until <= level.getGameTime());
            if (fleet.trips.isEmpty() && fleet.pending.isEmpty()) continue;
            var runs = new HashMap<UUID,Run>();
            for (var run : ops.runs()) runs.put(run.id, run);
            var iterator = fleet.trips.values().iterator();
            while (iterator.hasNext()) {
                Trip trip = iterator.next();
                Run run = runs.get(trip.plan.run);
                try {
                    if (fleet.update(level,run,trip)) {
                        iterator.remove();
                        fleet.cooldown.put(trip.plan.run,level.getGameTime()+400);
                    }
                } catch (RuntimeException failure) {
                    trip.waking = true;
                    trip.suspended = true;
                    String reason = String.valueOf(failure.getMessage());
                    if (!reason.equals(trip.hold)) LOG.warn("Remote protection {}: {}",trip.plan.run,reason,failure);
                    trip.hold = reason;
                    trip.nextAttempt = level.getGameTime()+40;
                    if (run != null) run.reason = "恢复保护 · " + reason;
                }
                fleet.setDirty();
                ops.setDirty();
            }
            fleet.pending.values().forEach(Runnable::run);
            fleet.pending.clear();
        }
    }

    private boolean update(ServerLevel level, Run run, Trip trip) {
        var p = trip.plan;
        var motion = trip.state;
        if (trip.nextAttempt > level.getGameTime()) return false;
        if (run == null || run.paused || !p.action.equals(run.actionId(p.firstStep)) || !ENABLED
                || run.step < p.firstStep || run.step >= p.firstStep + p.waypoints.size()
                || !authority(level, trip)
                || !Set.of("RUNNING","APPROACH_ORIGIN","REMOTE").contains(run.state)
                || blocked(level,p,motion.position())) {
            trip.waking = true;
            trip.suspended = true;
        }
        if (!trip.waking) {
            var next = advance(p,motion);
            trip.state = next;
            var ops = RailwayOperations.get(level.getServer());
            while (run.step - p.firstStep < p.waypoints.size()-1
                    && p.waypoints.get(run.step - p.firstStep) <= next.position()) {
                if (run.route.steps().get(run.step).action() != RailwayOperations.Action.PASS
                        || !ops.completeAction(run.id,run.actionId(),run.step))
                    throw new IllegalStateException("时刻表已变化，恢复实体");
            }
            run.distanceStep = run.step;
            run.distanceKnown = true;
            run.remaining = p.waypoints.get(run.step - p.firstStep) - next.position();
            run.lastSpeed = next.speed();
            run.state = "REMOTE";
            run.reason = "远端自动运行";
            // Return control before the physical braking curve. Allow the cab and air
            // network time to settle before door operation, reversals or termination.
            trip.waking = p.target-next.position() <= approach(next.speed(), p.brake + Math.min(0,9.81*p.line.tangent().y))
                    || nearby(level,p.line,next.position(),next.speed(),48);
        }
        if (!trip.waking) return false;
        var wake = trip.suspended ? new ShadowMotion.State(trip.state.position(),0) : trip.state;
        var boxes = trip.bounds.stream().map(box -> box.move(p.line.tangent().scale(wake.position()))).toList();
        boolean loaded = true;
        Set<ChunkPos> chunks = new HashSet<>();
        for (var box : boxes) {
            int padding = 2;
            for (int cx = ((int)Math.floor(box.minX)-padding)>>4; cx <= ((int)Math.floor(box.maxX)+padding)>>4; cx++)
                for (int cz = ((int)Math.floor(box.minZ)-padding)>>4; cz <= ((int)Math.floor(box.maxZ)+padding)>>4; cz++)
                    chunks.add(new ChunkPos(cx,cz));
        }
        leases.put(p.run,new Lease(chunks, level.getGameTime()+40));
        for (var chunk : chunks) {
            level.getChunkSource().addRegionTicket(WAKE,chunk,2,p.run,true);
            loaded &= level.getChunkSource().hasChunk(chunk.x,chunk.z);
        }
        if (!loaded) return false;
        PlacementWorld.check(level,boxes,Set.of(),null);
        RemoteBodies.restore(level,trip.cars,p.line,wake);
        TrainDynamicsSampler.forget(level);
        CrewService.resume(level,p.passengers);
        if (run != null && run.state.equals("REMOTE")) {
            run.lastSpeed = wake.speed();
            run.state = "RUNNING";
            run.reason = "已恢复实体，等待本务反馈";
        }
        LOG.info("Remote restored {} run={} cars={} distance={} speed={}",
                p.number,p.run,p.bodies.size(),wake.position(),wake.speed());
        return true;
    }
}
