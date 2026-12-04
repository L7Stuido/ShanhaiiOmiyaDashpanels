package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Vector3d;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/** Samples the loaded SimuRail consist without forcing chunks or sublevels to load. */
public final class TrainDynamicsSampler {
    private static final String COUPLER_CLASS = "com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity";
    private static final String BOGEY_CLASS = "com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity";
    private static final int MAX_DISCOVERED_CARS = 128;
    private static final long TOPOLOGY_REFRESH_TICKS = 20;
    private static final Map<ServerLevel, Map<UUID, Topology>> TOPOLOGY = new WeakHashMap<>();

    private record Topology(long tick, List<UUID> bodies, boolean truncated) { }
    private record OrderedBody(ServerSubLevel body, BlockPos point, double projection) { }
    private record Forces(double traction, double resistance, double brake, boolean available,
                         boolean resistanceAvailable, boolean resistanceEstimated) {
        static Forces unavailable() { return new Forces(Double.NaN, Double.NaN, Double.NaN, false, false, true); }
    }

    private TrainDynamicsSampler() { }

    private record Gauges(long tick, double bp, double bc) {}
    private static final Map<ServerSubLevel, Gauges> GAUGES = new WeakHashMap<>();
    private static Gauges gauges(ServerSubLevel body, long tick) {
        var old = GAUGES.get(body);
        if (old != null && tick >= old.tick && tick - old.tick < 5) return old;
        double bp = Double.POSITIVE_INFINITY, bc = Double.NEGATIVE_INFINITY;
        for (var holder : body.getPlot().getLoadedChunks()) for (var be : holder.getChunk().getBlockEntities().values()) {
            if (!(be instanceof cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity air) || be.isRemoved()) continue;
            var sample = cn.wanggong.railbrakes.api.BrakePressureSnapshot.read(air);
            if (sample.channels().containsKey("BP")) bp = Math.min(bp, sample.value("BP"));
            if (sample.channels().containsKey("BC")) bc = Math.max(bc, sample.value("BC"));
        }
        var result = new Gauges(tick, Double.isFinite(bp) ? bp : Double.NaN, Double.isFinite(bc) ? bc : Double.NaN);
        GAUGES.put(body,result);
        return result;
    }

    public static void clear() { TOPOLOGY.clear(); GAUGES.clear(); }

    public static void forget(ServerLevel level) { TOPOLOGY.remove(level); }

    public static TrainDynamicsPackets.Frame sample(UUID stream, ServerLevel level, UUID seedId,
                                                     BlockPos anchor, Direction forward, long tick) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        ServerSubLevel seed = container == null || seedId == null ? null
                : container.getSubLevel(seedId) instanceof ServerSubLevel body ? body : null;
        if (seed == null || seed.isRemoved() || seed.getPlot() == null) {
            return new TrainDynamicsPackets.Frame(stream, seedId == null ? new UUID(0, 0) : seedId,
                    tick, 0, false, "物理车体不可用", List.of());
        }

        Topology topology = topology(level, container, seed, tick);
        List<OrderedBody> bodies = resolveBodies(container, topology, seed, anchor, forward);
        bodies.sort(Comparator.comparingDouble(OrderedBody::projection).reversed()
                .thenComparing(body -> body.body().getUniqueId()));
        int included = Math.min(TrainDynamicsPackets.MAX_CARS, bodies.size());
        List<TrainDynamicsPackets.Car> cars = new ArrayList<>(included);
        for (int i = 0; i < included; i++) {
            OrderedBody ordered = bodies.get(i);
            ServerSubLevel body = ordered.body();
            Vec3 localPoint = Vec3.atCenterOf(ordered.point());
            double speed = speedKmh(level, body, localPoint);
            Forces forces = forces(body);
            var pressure = gauges(body,tick);
            cars.add(new TrainDynamicsPackets.Car(body.getUniqueId(), i,
                    forces.available() ? forces.traction() / 1000 : Double.NaN,
                    forces.resistanceAvailable() ? forces.resistance() / 1000 : Double.NaN,
                    forces.available() ? forces.brake() / 1000 : Double.NaN,
                    speed, forces.available(), forces.resistanceAvailable(), forces.resistanceEstimated(), pressure.bp, pressure.bc));
        }

        boolean truncated = topology.truncated() || bodies.size() > included;
        int consistSize = topology.truncated() ? MAX_DISCOVERED_CARS + 1 : bodies.size();
        String status = !ModList.get().isLoaded("simurail") ? "未安装 SimuRail · 仅速度可用"
                : topology.truncated() ? "编组超过 128 节 · 当前显示前 64 节"
                : bodies.size() > included ? "编组较长 · 当前显示前 64 节"
                : "每 2 tick 采样 · 阻力为模型估算";
        return new TrainDynamicsPackets.Frame(stream, seedId, tick, consistSize, truncated, status, cars);
    }

    private static double speedKmh(ServerLevel level, ServerSubLevel body, Vec3 point) {
        try {
            double speed = dev.ryanhcode.sable.Sable.HELPER.getVelocity(level, body, point).length() * 3.6;
            return Double.isFinite(speed) ? speed : Double.NaN;
        } catch (RuntimeException | LinkageError unavailable) {
            return Double.NaN;
        }
    }

    private static Forces forces(ServerSubLevel body) {
        if (!ModList.get().isLoaded("simurail")) return Forces.unavailable();
        try {
            var reading = SimurailTractionBackend.dynamics(body);
            return new Forces(reading.traction(), reading.resistance(), reading.brake(), reading.available(),
                    reading.resistanceAvailable(), reading.resistanceEstimated());
        } catch (RuntimeException | LinkageError unavailable) {
            return Forces.unavailable();
        }
    }

    private static Topology topology(ServerLevel level, ServerSubLevelContainer container,
                                     ServerSubLevel seed, long tick) {
        Map<UUID, Topology> perLevel = TOPOLOGY.computeIfAbsent(level, ignored -> new HashMap<>());
        UUID seedId = seed.getUniqueId();
        Topology cached = perLevel.get(seedId);
        if (cached != null && tick >= cached.tick() && tick - cached.tick() < TOPOLOGY_REFRESH_TICKS
                && cached.bodies().stream().allMatch(id -> container.getSubLevel(id) instanceof ServerSubLevel)) {
            return cached;
        }

        LinkedHashMap<UUID, ServerSubLevel> seen = new LinkedHashMap<>();
        ArrayDeque<ServerSubLevel> pending = new ArrayDeque<>();
        seen.put(seedId, seed);
        pending.add(seed);
        boolean truncated = false;
        while (!pending.isEmpty()) {
            ServerSubLevel body = pending.removeFirst();
            for (ServerSubLevel neighbor : neighbors(container, body)) {
                if (seen.containsKey(neighbor.getUniqueId())) continue;
                if (seen.size() >= MAX_DISCOVERED_CARS) {
                    truncated = true;
                    pending.clear();
                    break;
                }
                seen.put(neighbor.getUniqueId(), neighbor);
                pending.addLast(neighbor);
            }
        }
        Topology result = new Topology(tick, List.copyOf(seen.keySet()), truncated);
        perLevel.put(seedId, result);
        return result;
    }

    private static List<ServerSubLevel> neighbors(ServerSubLevelContainer container, ServerSubLevel body) {
        if (body.getPlot() == null) return List.of();
        List<ServerSubLevel> result = new ArrayList<>();
        for (Object actor : body.getPlot().getBlockEntityActors()) {
            if (isBogey(actor)) {
                addBogeyNeighbor(container, body, actor, "connectionFront", "connectionFrontSubLevelID", result);
                addBogeyNeighbor(container, body, actor, "connectionBack", "connectionBackSubLevelID", result);
            }
            if (!isCoupler(actor)) continue;
            BlockPos partnerPos = invoke(actor, "getPartner", BlockPos.class);
            UUID partnerId = field(actor, "partnerSubLevelID", UUID.class);
            if (partnerPos == null || partnerId == null) continue;
            if (!(container.getSubLevel(partnerId) instanceof ServerSubLevel partner)
                    || partner.isRemoved() || partner.getPlot() == null) continue;
            if (!reciprocal(actor, body, partner, partnerPos)) continue;
            if (result.stream().noneMatch(found -> found.getUniqueId().equals(partnerId))) result.add(partner);
        }
        return result;
    }

    private static void addBogeyNeighbor(ServerSubLevelContainer container, ServerSubLevel source,
                                         Object bogey, String positionField, String bodyField,
                                         List<ServerSubLevel> neighbors) {
        BlockPos position = field(bogey, positionField, BlockPos.class);
        UUID bodyId = field(bogey, bodyField, UUID.class);
        if (position == null || bodyId == null || bodyId.equals(source.getUniqueId())
                || !(container.getSubLevel(bodyId) instanceof ServerSubLevel target)
                || target.isRemoved() || target.getPlot() == null) return;
        boolean connected = false;
        for (Object actor : target.getPlot().getBlockEntityActors()) {
            if (isBogey(actor) && actor instanceof BlockEntity entity && entity.getBlockPos().equals(position)) {
                connected = true;
                break;
            }
        }
        if (connected && neighbors.stream().noneMatch(found -> found.getUniqueId().equals(bodyId)))
            neighbors.add(target);
    }

    private static boolean reciprocal(Object source, ServerSubLevel sourceBody,
                                      ServerSubLevel targetBody, BlockPos targetPos) {
        BlockEntity sourceEntity = source instanceof BlockEntity entity ? entity : null;
        if (sourceEntity == null || targetBody.getPlot() == null) return false;
        boolean paired = false;
        boolean sourceJoint = Boolean.TRUE.equals(invoke(source, "hasCouplerJoint", Boolean.class));
        for (Object actor : targetBody.getPlot().getBlockEntityActors()) {
            if (!isCoupler(actor) || !(actor instanceof BlockEntity targetEntity)
                    || !targetEntity.getBlockPos().equals(targetPos)) continue;
            BlockPos back = invoke(actor, "getPartner", BlockPos.class);
            UUID backId = field(actor, "partnerSubLevelID", UUID.class);
            if (sourceEntity.getBlockPos().equals(back) && sourceBody.getUniqueId().equals(backId)) {
                boolean targetJoint = Boolean.TRUE.equals(invoke(actor, "hasCouplerJoint", Boolean.class));
                paired = sourceJoint || targetJoint || !hasJointMethod(source);
                break;
            }
        }
        return paired;
    }

    private static boolean hasJointMethod(Object owner) {
        try {
            owner.getClass().getMethod("hasCouplerJoint");
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    private static boolean isCoupler(Object value) {
        return value != null && value.getClass().getName().startsWith(COUPLER_CLASS);
    }

    private static boolean isBogey(Object value) {
        return value != null && value.getClass().getName().startsWith(BOGEY_CLASS);
    }

    private static <T> T invoke(Object owner, String name, Class<T> type) {
        if (owner == null) return null;
        try {
            Method method = owner.getClass().getMethod(name);
            Object value = method.invoke(owner);
            return type.isInstance(value) ? type.cast(value) : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static <T> T field(Object owner, String name, Class<T> type) {
        Class<?> current = owner == null ? null : owner.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(owner);
                return type.isInstance(value) ? type.cast(value) : null;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
        return null;
    }

    private static List<OrderedBody> resolveBodies(ServerSubLevelContainer container, Topology topology,
                                                   ServerSubLevel seed, BlockPos anchor, Direction forward) {
        Vector3d worldForward = null;
        Vector3d origin = null;
        if (forward != null) {
            worldForward = new Vector3d(forward.getStepX(), forward.getStepY(), forward.getStepZ());
            seed.logicalPose().transformNormal(worldForward);
            if (worldForward.lengthSquared() > 1e-8) worldForward.normalize();
            else worldForward = null;
        }
        if (worldForward != null && anchor != null) {
            origin = new Vector3d(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
            seed.logicalPose().transformPosition(origin);
        }

        List<OrderedBody> result = new ArrayList<>();
        for (UUID id : topology.bodies()) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved() || body.getPlot() == null) continue;
            BlockPos point = representativePoint(body);
            Vector3d position = new Vector3d(point.getX() + .5, point.getY() + .5, point.getZ() + .5);
            body.logicalPose().transformPosition(position);
            double projection = worldForward == null || origin == null ? 0 : position.sub(origin).dot(worldForward);
            result.add(new OrderedBody(body, point, projection));
        }
        return result;
    }

    private static BlockPos representativePoint(ServerSubLevel body) {
        BlockPos best = null;
        if (body.getPlot() != null) for (Object actor : body.getPlot().getBlockEntityActors()) {
            if (!(actor instanceof BlockEntity entity)) continue;
            BlockPos point = entity.getBlockPos();
            if (best == null || point.asLong() < best.asLong()) best = point;
        }
        return best == null ? BlockPos.ZERO : best.immutable();
    }
}
