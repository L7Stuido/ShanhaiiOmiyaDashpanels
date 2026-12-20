package com.shanhaii.omiyadashpanels.consist;

import com.mojang.logging.LogUtils;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.*;

/** Server-thread history for a manual placement. Start before the first call to the placer. */
@EventBusSubscriber(modid = "reverser_addon")
public final class PlacementUndo {
    public interface ObservedPipeline {}
    public interface RunningGear {
        void omiya$recordGear(PlacementUndo audit);
    }
    public interface ObservedPlot {}

    private static final Logger LOG = LogUtils.getLogger();
    private static final Set<PlacementUndo> WATCHING = new HashSet<>();
    private static final int WINDOW = 20 * 60;
    private static final double MAX_DRIFT = .0625;
    private static final double STOP_LINEAR = .005;
    private static final double STOP_ANGULAR = .002;

    private record Joint(PhysicsPipelineBody a, PhysicsPipelineBody b, PhysicsConstraintHandle handle) {}
    private record Pose(Vector3d position, Quaterniond orientation, Vector3d scale) {
        Pose(ServerSubLevel body) {
            this(new Vector3d(body.logicalPose().position()), new Quaterniond(body.logicalPose().orientation()),
                    new Vector3d(body.logicalPose().scale()));
        }

        boolean unchanged(ServerSubLevel body, TenderRise rise, int age) {
            var pose = body.logicalPose();
            boolean settling = rise != null && rise.observe(age, pose.position().y() - position.y,
                    pose.position().x() - position.x, pose.position().z() - position.z);
            return !body.isRemoved() && body.getPlot() instanceof ObservedPlot
                    && (settling || pose.position().distanceSquared(position) <= MAX_DRIFT * MAX_DRIFT)
                    && Math.abs(pose.orientation().dot(orientation)) >= Math.cos(Math.toRadians(.5) / 2)
                    && scale.equals(pose.scale());
        }
    }

    // A coupled tender can rise about 0.076 blocks as its springs settle.
    // Require a smooth initial rebound. Freeze its height after two seconds.
    private static final class TenderRise {
        private double height;
        private double lastStep = .0125;
        private boolean valid = true;

        boolean observe(int age, double dy, double dx, double dz) {
            if (!valid) return false;
            if (age <= 40) {
                double step = dy - height;
                valid = step >= -.0002 && step <= lastStep + .0002;
                if (step > 0) lastStep = step;
                height = dy;
            } else {
                valid = Math.abs(dy - height) <= .001;
            }
            valid &= dy >= 0 && dy <= 5.0 / 64 && dx * dx + dz * dz <= 1.0 / (128 * 128);
            return valid;
        }
    }

    private final ServerLevel level;
    private final List<Joint> joints = new ArrayList<>();
    private final Set<PhysicsPipelineBody> auxiliaries = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<PhysicsConstraintHandle> wheelJoints = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<UUID, Pose> poses = new HashMap<>();
    private final Map<UUID, TenderRise> tenderRises = new HashMap<>();
    private RailwayOperations operations;
    private PlacementUndoSnapshot snapshot;
    private int started;
    private String rejected;
    private String temporary;

    PlacementUndo(ServerLevel level) {
        this.level = level;
        WATCHING.add(this);
    }

    public static void constraintCreated(ServerLevel level, PhysicsPipelineBody a, PhysicsPipelineBody b,
                                         PhysicsConstraintHandle handle) {
        if (WATCHING.isEmpty()) return;
        for (var audit : WATCHING) {
            if (audit.level != level) continue;
            // Creation can precede the Result that gives the coordinator its body UUIDs.
            if (audit.snapshot == null) audit.joints.add(new Joint(a, b, handle));
            else if (audit.owns(a) || audit.owns(b)) audit.invalidate("提交后新增物理约束");
        }
    }

    public void runningGear(PhysicsPipelineBody auxiliary, PhysicsConstraintHandle... handles) {
        if (auxiliary != null) auxiliaries.add(auxiliary);
        for (var handle : handles) if (handle != null && handle.isValid()) wheelJoints.add(handle);
    }

    private boolean owns(PhysicsPipelineBody body) {
        return auxiliaries.contains(body) || body instanceof ServerSubLevel sub && poses.containsKey(sub.getUniqueId());
    }

    public static void blockChanged(ServerLevelPlot plot, BlockPos pos, BlockState state) {
        if (WATCHING.isEmpty()) return;
        var body = plot.getSubLevel();
        for (var audit : WATCHING) {
            // Sable also dispatches onBlockChange for unchanged ticking bogeys.
            if (audit.snapshot != null && audit.level == body.getLevel()
                    && audit.snapshot.changed(body.getUniqueId(), pos, state)) {
                audit.invalidate("方块结构已经变化");
            }
        }
    }

    public static void operationsChanged(RailwayOperations operations) {
        for (var audit : WATCHING) {
            if (audit.operations == operations && audit.rejected == null) audit.checkRuns();
        }
    }

    private void checkRuns() {
        for (var run : operations.runs()) {
            if (poses.containsKey(run.vehicle) || poses.containsKey(run.requiredVehicle)
                    || poses.containsKey(run.numberVehicle) || poses.containsKey(run.releasedVehicle)) {
                invalidate("已绑定运营任务");
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void mount(EntityMountEvent event) {
        if (!event.isMounting() || WATCHING.isEmpty()) return;
        Entity seat = event.getEntityBeingMounted();
        if (seat == null || !(seat.level() instanceof ServerLevel world)) return;
        var containing = Sable.HELPER.getContaining(world, seat.position());
        for (var audit : WATCHING) {
            if (audit.level != world || audit.snapshot == null) continue;
            if (containing != null && audit.poses.containsKey(containing.getUniqueId())) {
                audit.invalidate("本次车辆已经登座");
                continue;
            }
            // Some seat entities are stored in world coordinates.
            var box = PlacementWorld.projectEntity(world, seat);
            for (var id : audit.poses.keySet()) {
                var body = SubLevelContainer.getContainer(world).getSubLevel(id);
                if (body != null && PlacementWorld.box(body.boundingBox()).intersects(box)) {
                    audit.invalidate("本次车辆已经登座");
                    break;
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (WATCHING.isEmpty() || !(event.getLevel() instanceof ServerLevel world)) return;
        var body = Sable.HELPER.getContaining(world, event.getPos());
        if (body == null) return;
        for (var audit : WATCHING) {
            if (audit.level == world && audit.poses.containsKey(body.getUniqueId())) {
                audit.invalidate("玩家已操作车内设备");
            }
        }
    }

    boolean capture(Map<UUID, ServerSubLevel> bodies) {
        try {
            if (!(SubLevelPhysicsSystem.require(level).getPipeline() instanceof ObservedPipeline)) {
                invalidate("当前物理管线未启用约束跟踪");
                return false;
            }
            started = level.getServer().getTickCount();
            bodies.forEach((id, body) -> poses.put(id, new Pose(body)));
            for (var body : bodies.values()) {
                for (var actor : body.getPlot().getBlockEntityActors()) {
                    if (actor instanceof RunningGear gear) gear.omiya$recordGear(this);
                }
            }
            joints.removeIf(joint -> (!owns(joint.a) && !owns(joint.b)) || !joint.handle.isValid());
            for (var joint : joints) {
                if ((!owns(joint.a) || !owns(joint.b)) && !wheelJoints.contains(joint.handle)) {
                    invalidate("存在连接到车外的物理约束");
                    return false;
                }
            }
            operations = RailwayOperations.get(level.getServer());
            checkRuns();
            if (rejected != null) return false;
            snapshot = PlacementUndoSnapshot.read(level, bodies);
            if (bodies.size() == 2) {
                for (UUID id : bodies.keySet()) {
                    UUID tender = snapshot.uniqueTender(id);
                    if (tender != null) tenderRises.put(tender, new TenderRise());
                }
            }
            return true;
        } catch (RuntimeException | LinkageError error) {
            LOG.warn("Cannot record placement undo for {}", bodies.keySet(), error);
            invalidate(snapshotError(error, "未能记录初始车辆状态"));
            return false;
        }
    }

    boolean active(Map<UUID, ServerSubLevel> current) {
        if (rejected != null) return false;
        if (snapshot == null) return invalidate("本次放车没有完整的初始记录");
        if (level.getServer().getTickCount() - started >= WINDOW) return invalidate("已超过 60 秒撤销时限");
        try {
            var container = SubLevelContainer.getContainer(level);
            if (container == null) return invalidate("Sable 刚体容器不可用");
            if (!poses.keySet().equals(current.keySet())) return invalidate("本次刚体清单不完整");
            for (var entry : current.entrySet()) {
                var body = entry.getValue();
                if (body.isRemoved() || container.getSubLevel(entry.getKey()) != body)
                    return invalidate("原车体已移除、卸载或被替换");
                if (!(body.getPlot() instanceof ObservedPlot)) return invalidate("车体结构跟踪不可用");
                if (!poses.get(entry.getKey()).unchanged(body, tenderRises.get(entry.getKey()),
                        level.getServer().getTickCount() - started)) {
                    var original = poses.get(entry.getKey());
                    LOG.debug("Undo history changed: id={}, drift={}, rotation={}, scale={}",
                            entry.getKey(),
                            body.logicalPose().position().distance(original.position),
                            body.logicalPose().orientation().dot(original.orientation), body.logicalPose().scale());
                    return invalidate("车体已移动、旋转或缩放");
                }
            }
            checkRuns();
            return rejected == null;
        } catch (RuntimeException | LinkageError error) {
            LOG.warn("Placement history unavailable", error);
            return invalidate("无法核对车体历史记录");
        }
    }

    boolean matches(Map<UUID, ServerSubLevel> current) {
        temporary = null;
        if (!active(current)) return false;
        try {
            for (var body : current.values()) {
                if (!body.latestLinearVelocity.isFinite() || !body.latestAngularVelocity.isFinite()) {
                    temporary = "暂时无法读取车体速度，请稍后重试";
                    return false;
                }
                if (body.latestLinearVelocity.lengthSquared() > STOP_LINEAR * STOP_LINEAR
                        || body.latestAngularVelocity.lengthSquared() > STOP_ANGULAR * STOP_ANGULAR) {
                    temporary = "列车尚未停稳，请稍后重试";
                    return false;
                }
            }
            for (var joint : joints) {
                if (!joint.handle.isValid()) {
                    invalidate("原有物理约束已失效");
                    return false;
                }
            }
            String change = snapshot.difference(PlacementUndoSnapshot.read(level, current));
            return change == null || invalidate(change);
        } catch (RuntimeException | LinkageError error) {
            LOG.warn("Cannot verify placement undo for {}", current.keySet(), error);
            temporary = snapshotError(error, "无法核对车辆状态，请稍后重试");
            return false;
        }
    }

    private static String snapshotError(Throwable error, String fallback) {
        return error instanceof IllegalStateException && error.getMessage() != null ? error.getMessage() : fallback;
    }

    String reason() {
        return rejected != null ? rejected : temporary;
    }

    private boolean invalidate(String reason) {
        if (rejected == null) {
            LOG.debug("Placement undo rejected for {}: {}", poses.keySet(), reason);
            rejected = reason;
        }
        return false;
    }

    void close() {
        WATCHING.remove(this);
        joints.clear();
        wheelJoints.clear();
        auxiliaries.clear();
        poses.clear();
        tenderRises.clear();
        snapshot = null;
    }
}
