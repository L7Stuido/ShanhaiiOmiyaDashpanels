package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import java.util.function.Function;

/** Server-revalidated selection of non-BPconnector hose ports behind rail outlines. */
public final class PneumaticEndpointPicking {
    private static final double PORT_RADIUS = .14;
    private static final double TRACK_OVERLAP = 2.0;

    private PneumaticEndpointPicking() { }

    public record Hit(PneumaticEndpointBlockEntity endpoint, BlockHitResult blockHit,
                      Vec3 worldPoint, double distanceSquared) { }

    public static Hit trackOccludedPort(Player player, Vec3 eye, Vec3 end, HitResult obstacle, float partial,
                                        Function<PneumaticEndpointBlockEntity, Pose3dc> poses) {
        Level level = player.level();
        Hit nearest = null;

        for (PneumaticEndpointBlockEntity endpoint : PneumaticLinkManager.getEndpoints(level)) {
            if (endpoint instanceof BpConnectorBlockEntity
                    || !(endpoint.getBlockState().getBlock() instanceof PneumaticEndpointBlock)) continue;
            Hit candidate = selectPort(player, endpoint, eye, end, obstacle, poses.apply(endpoint));
            if (candidate != null && (nearest == null || candidate.distanceSquared() < nearest.distanceSquared()))
                nearest = candidate;
        }
        return nearest;
    }

    /** Selects a specific requested endpoint without requiring it to be in the lazy loaded-entity index. */
    public static Hit selectPort(Player player, PneumaticEndpointBlockEntity endpoint, Vec3 eye, Vec3 end,
                                 HitResult obstacle, Pose3dc pose) {
        Level level = player.level();
        if (endpoint instanceof BpConnectorBlockEntity
                || !(endpoint.getBlockState().getBlock() instanceof PneumaticEndpointBlock)
                || root(endpoint) != level) return null;

        BlockHitResult obstacleBlock = obstacle instanceof BlockHitResult block ? block : null;
        boolean trackOcclusion = obstacleBlock != null
                && BpHosePicking.isTrack(level.getBlockState(obstacleBlock.getBlockPos()));
        double reachSquared = eye.distanceToSqr(end);
        double blockedDistance = obstacle == null || obstacle.getType() == HitResult.Type.MISS
                ? reachSquared
                : SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, eye, obstacle.getLocation());
        double limit = trackOcclusion
                ? Math.min(reachSquared, Math.pow(Math.sqrt(blockedDistance) + TRACK_OVERLAP, 2))
                : reachSquared;
        Hit nearest = null;
        for (Direction face : new Direction[]{
                PneumaticEndpointBlock.getFront(endpoint.getBlockState()),
                PneumaticEndpointBlock.getBack(endpoint.getBlockState())}) {
            Vec3 port = world(PneumaticEndpointBlock.cablePortPosition(endpoint, face), pose);
            AABB bounds = new AABB(port.x - PORT_RADIUS, port.y - PORT_RADIUS, port.z - PORT_RADIUS,
                    port.x + PORT_RADIUS, port.y + PORT_RADIUS, port.z + PORT_RADIUS);
            var point = bounds.clip(eye, end);
            if (point.isEmpty()) continue;

            double distance = eye.distanceToSqr(point.get());
            if (distance > limit + 1e-7 || nearest != null && distance >= nearest.distanceSquared()) continue;
            if (trackOcclusion) {
                if (!BpHosePicking.trackOnlyOcclusion(level, player, eye, point.get(), endpoint.getBlockPos())) continue;
            } else if (obstacleBlock != null && !isSameEndpointCell(level, obstacleBlock, endpoint)
                    && distance > blockedDistance + 1e-7) {
                continue;
            }
            if (distance > BpHosePicking.entityLimit(player, eye, end, distance) + 1e-7) continue;

            Vec3 local = pose == null ? point.get() : pose.transformPositionInverse(point.get());
            nearest = new Hit(endpoint,
                    new BlockHitResult(local, face, endpoint.getBlockPos(), false), point.get(), distance);
        }
        return nearest;
    }

    private static boolean isSameEndpointCell(Level level, BlockHitResult hit,
                                              PneumaticEndpointBlockEntity endpoint) {
        if (!hit.getBlockPos().equals(endpoint.getBlockPos())) return false;
        var hitBody = Sable.HELPER.getContaining(level, hit.getBlockPos());
        var endpointBody = Sable.HELPER.getContaining(endpoint.getLevel(), endpoint.getBlockPos());
        return hitBody == endpointBody;
    }

    private static Vec3 world(Vec3 local, Pose3dc pose) {
        return pose == null ? local : pose.transformPosition(local);
    }

    private static Level root(PneumaticEndpointBlockEntity endpoint) {
        var body = Sable.HELPER.getContaining(endpoint.getLevel(), endpoint.getBlockPos());
        return body == null ? endpoint.getLevel() : body.getLevel();
    }
}
