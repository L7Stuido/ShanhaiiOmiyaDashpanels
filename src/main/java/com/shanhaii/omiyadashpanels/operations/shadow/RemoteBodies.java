package com.shanhaii.omiyadashpanels.operations.shadow;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.shanhaii.omiyadashpanels.consist.PlacementWorld;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableNBTUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.*;

/** Native sublevel snapshots preserve plot coordinates, inter-car links, brake equipment,
 * traction modules, steam plant, tender inventory and user modifications. */
final class RemoteBodies {
    private RemoteBodies() {}

    static ListTag capture(ServerLevel level, List<UUID> ids, RemoteCorridor line) {
        var container = SubLevelContainer.getContainer(level);
        var result = new ListTag();
        int pairs = 0;
        if (ids.isEmpty() || new HashSet<>(ids).size() != ids.size()) throw new IllegalStateException("车体清单重复或缺失");
        for (UUID id : ids) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()
                    || PlacementWorld.occupied(level, body)) throw new IllegalStateException("车体未就绪或有人");
            for (var related : SubLevelHelper.getLoadingDependencyChain(body))
                if (!ids.contains(related.getUniqueId())) throw new IllegalStateException("车辆仍有外部连接");
            var offsets = new CompoundTag();
            for (var chunk : body.getPlot().getLoadedChunks()) {
                for (var be : chunk.getChunk().getBlockEntities().values()) {
                    if (be instanceof AirBrakeBlockEntity air && air.isEmergency())
                        throw new IllegalStateException("紧急制动中");
                    if (be instanceof AutomaticCouplerBlockEntity hook && hook.hasCouplerJoint()) pairs++;
                    if (!(be instanceof PhysicsBogeyBlockEntity bogey)) continue;
                    for (boolean front : new boolean[]{true, false}) {
                        var axle = bogey.getAxle(front);
                        var point = axle.getTrackPoint();
                        if (!axle.hasTrack() || point == null || point.edge == null || axle.getTrackGraph() == null
                                || !line.graphId().equals(axle.getTrackGraph().id) || point.edge.isTurn())
                            throw new IllegalStateException("轮轴未稳定上轨");
                        var pos = point.edge.getPosition(axle.getTrackGraph(), point.position / point.edge.getLength());
                        double metres = pos.subtract(line.origin()).dot(line.tangent());
                        if (line.at(metres).distanceTo(pos) > .02 || metres < -line.back() || metres > line.front())
                            throw new IllegalStateException("轮轴超出直线走廊");
                        offsets.putDouble(be.getBlockPos().asLong() + (front ? "F" : "B"), metres);
                    }
                }
            }
            if (offsets.isEmpty()) throw new IllegalStateException("缺少转向架");
            var tag = SubLevelSerializer.toData(body, ids).fullTag().copy();
            tag.put("omiya_axles", offsets);
            result.add(tag);
        }
        if (pairs != ids.size() - 1) throw new IllegalStateException("车钩关节未贯通");
        return result;
    }

    /** UNLOADED keeps the original plot reserved. Retire its old disk pointer separately,
     * or loading the departure chunk would also load a second copy of the train. */
    static void detach(ServerLevel level, List<UUID> ids) {
        var container = SubLevelContainer.getContainer(level);
        for (var id : ids) {
            var body = (ServerSubLevel) container.getSubLevel(id);
            if (body == null) continue;
            container.getHoldingChunkMap().queueDeletion(body);
            container.removeSubLevel(body, SubLevelRemovalReason.UNLOADED);
        }
    }

    static List<AABB> boxes(ListTag cars, Vec3 delta) {
        List<AABB> boxes = new ArrayList<>();
        for (int i = 0; i < cars.size(); i++) {
            var data = Objects.requireNonNull(SubLevelSerializer.fromData(cars.getCompound(i)));
            boxes.add(PlacementWorld.box(data.bounds()).move(delta));
        }
        return boxes;
    }

    static void restore(ServerLevel level, ListTag cars, RemoteCorridor line, ShadowMotion.State motion) {
        var container = SubLevelContainer.getContainer(level);
        var delta = line.tangent().scale(motion.position());
        var edges = line.resolve();
        var prepared = new LinkedHashMap<UUID,CompoundTag>();
        for (int i = 0; i < cars.size(); i++) {
            var t = cars.getCompound(i).copy();
            UUID id = t.getUUID("uuid");
            var plot = t.getCompound("plot");
            if (container.getSubLevel(id) != null || container.getHoldingChunkMap().getHoldingSubLevel(id) != null
                    || container.getSubLevel(plot.getInt("plot_x"), plot.getInt("plot_z")) != null
                    || prepared.put(id, t) != null) throw new IllegalStateException("原车体或存储区仍被占用");
            var pose = SableNBTUtils.readPose3d(t.getCompound("pose"));
            pose.position().add(delta.x, delta.y, delta.z);
            t.put("pose", SableNBTUtils.writePose3d(pose));
            t.remove("linear_velocity");
            t.remove("angular_velocity");
            var offsets = t.getCompound("omiya_axles");
            var chunks = plot.getCompound("chunks");
            for (String key : chunks.getAllKeys()) {
                var entities = chunks.getCompound(key).getList("block_entities", Tag.TAG_COMPOUND);
                for (var element : entities) {
                    var be = (CompoundTag) element;
                    var pos = BlockPos.asLong(be.getInt("x"), be.getInt("y"), be.getInt("z"));
                    for (boolean front : new boolean[]{true, false}) {
                        String axle = pos + (front ? "F" : "B");
                        if (!offsets.contains(axle)) continue;
                        line.relocateAxle(be.getCompound(front ? "axle_front" : "axle_back"),
                                offsets.getDouble(axle) + motion.position(), edges);
                        offsets.remove(axle);
                    }
                }
            }
            if (!offsets.isEmpty()) throw new IllegalStateException("存档轮轴数量不符");
            t.remove("omiya_axles");
        }

        var added = new ArrayList<UUID>();
        try {
            for (var entry : prepared.entrySet()) {
                added.add(entry.getKey());
                var body = SubLevelSerializer.fullyLoad(level, SubLevelSerializer.fromData(entry.getValue()));
                if (body == null) throw new IllegalStateException("Sable 车体恢复失败");
                var velocity = line.tangent().scale(motion.speed());
                var impulse = new Vector3d(velocity.x, velocity.y, velocity.z)
                        .sub(RigidBodyHandle.of(body).getLinearVelocity(new Vector3d()));
                container.physicsSystem().getPipeline().addLinearAndAngularVelocity(body, impulse, new Vector3d());
            }
        } catch (RuntimeException failure) {
            detach(level, added);
            throw failure;
        }
    }
}
