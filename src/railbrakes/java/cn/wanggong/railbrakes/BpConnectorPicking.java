package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.registry.ModItems;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import java.util.function.Function;
import java.util.List;

/** Shared finite-segment picking in displayed space; no anchor proxies or client classes. */
public final class BpConnectorPicking {
    private static final double HOSE_PORT_RADIUS = .12;
    private static final double TRACK_PORT_OVERLAP = 2.0;
    private BpConnectorPicking() { }
    public record Hit(BpConnectorBlockEntity connector, BlockHitResult blockHit, Vec3 worldPoint, double distanceSquared) { }
    public static Hit clip(BpConnectorBlockEntity connector, Vec3 eye, Vec3 end, Pose3dc pose) {
        Vec3 start=pose==null?eye:pose.transformPositionInverse(eye);
        Vec3 finish=pose==null?end:pose.transformPositionInverse(end);
        var pos=connector.getBlockPos();
        if(start.distanceToSqr(pos.getCenter())>Math.pow(start.distanceTo(finish)+7,2))return null;
        var shape=connector.getBlockState().getShape(connector.getLevel(),pos);
        var hit=shape.clip(start,finish,pos);
        if(hit==null)return null;
        Vec3 world=pose==null?hit.getLocation():pose.transformPosition(hit.getLocation());
        return new Hit(connector,hit,world,eye.distanceToSqr(world));
    }
    public static Hit nearest(Level level, Vec3 eye, Vec3 end, double limitSquared,
                              Function<BpConnectorBlockEntity,Pose3dc> poses) {
        Hit nearest=null;
        for(var connector:PneumaticLinkManager.getBpConnectors(level)) {
            var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(connector);
            if((body==null?connector.getLevel():body.getLevel())!=level)continue;
            var hit=clip(connector,eye,end,poses.apply(connector));
            if(hit!=null&&hit.distanceSquared()<=limitSquared+1e-7) {
                if(nearest!=null&&Math.abs(hit.distanceSquared()-limitSquared)<=1e-7
                        &&connector.getBlockPos().compareTo(nearest.connector().getBlockPos())>=0)continue;
                nearest=hit;limitSquared=hit.distanceSquared();
            }
        }
        return nearest;
    }

    /** Select a BPconnector's actual pneumatic port when the rail outline covers the port ray. */
    public static Hit trackOccludedHosePort(Player player, Vec3 eye, Vec3 end, HitResult obstacle, float partial) {
        var stack = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
        if (!ModItems.isHose(stack) || !(obstacle instanceof BlockHitResult block)
                || !BpHosePicking.isTrack(player.level().getBlockState(block.getBlockPos()))) return null;
        Level level = player.level();
        double reachSquared = eye.distanceToSqr(end);
        double limit = Math.min(reachSquared, Math.pow(
                Math.sqrt(SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, eye, obstacle.getLocation()))
                        + TRACK_PORT_OVERLAP, 2));
        Hit best = null;
        for (var connector : PneumaticLinkManager.getBpConnectors(level)) {
            if (BpHose.root(connector) != level) continue;
            for (Direction face : List.of(PneumaticEndpointBlock.getFront(connector.getBlockState()),
                    PneumaticEndpointBlock.getBack(connector.getBlockState()))) {
                Vec3 port = BpHose.world(connector,PneumaticEndpointBlock.cablePortPosition(connector,face),partial);
                var box = new AABB(port.x-HOSE_PORT_RADIUS,port.y-HOSE_PORT_RADIUS,port.z-HOSE_PORT_RADIUS,
                        port.x+HOSE_PORT_RADIUS,port.y+HOSE_PORT_RADIUS,port.z+HOSE_PORT_RADIUS);
                var point = box.clip(eye,end);
                if (point.isEmpty()) continue;
                double distance = eye.distanceToSqr(point.get());
                if (distance > limit + 1e-7 || best != null && distance >= best.distanceSquared()) continue;
                if (!BpHosePicking.trackOnlyOcclusion(level,player,eye,point.get(),connector.getBlockPos())) continue;
                double clear = BpHosePicking.entityLimit(player,eye,end,distance);
                if (distance > clear + 1e-7) continue;
                best = new Hit(connector,new BlockHitResult(BpHose.local(connector,point.get()),face,
                        connector.getBlockPos(),false),point.get(),distance);
            }
        }
        return best;
    }

    /**
     * Extends a BPconnector body click through a rail outline only. Other blocks
     * and entities still occlude the target, and the server uses this same test.
     */
    public static Hit trackOccludedConnector(Player player, Vec3 eye, Vec3 end, HitResult obstacle,
                                             Function<BpConnectorBlockEntity, Pose3dc> poses) {
        if (!(obstacle instanceof BlockHitResult block)
                || !BpHosePicking.isTrack(player.level().getBlockState(block.getBlockPos()))) return null;
        Level level = player.level();
        double reachSquared = eye.distanceToSqr(end);
        double blockedDistance = SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, eye, obstacle.getLocation());
        double limit = Math.min(reachSquared, Math.pow(Math.sqrt(blockedDistance) + TRACK_PORT_OVERLAP, 2));
        Hit target = nearest(level, eye, end, limit, poses);
        if (target == null || !BpHosePicking.trackOnlyOcclusion(level, player, eye,
                target.worldPoint(), target.connector().getBlockPos())) return null;
        return target.distanceSquared() <= BpHosePicking.entityLimit(player, eye, end, target.distanceSquared()) + 1e-7
                ? target : null;
    }
}
