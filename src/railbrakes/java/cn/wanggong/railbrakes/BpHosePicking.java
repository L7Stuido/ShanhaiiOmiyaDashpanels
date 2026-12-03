package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.item.CableCutterItem;
import com.simibubi.create.AllTags;
import com.simibubi.create.content.trains.track.FakeTrackBlock;
import com.simibubi.create.content.trains.track.ITrackBlock;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.EntityCollisionContext;

/** Uses the same head position as rendering and exhaust, not the owning block cell. */
public final class BpHosePicking {
    private static final double TRACK_OVERLAP = 2.0;
    private static final double TRACK_AIM_MARGIN = 1.5 / 16;

    /** Sable retains the collision context when projecting a ray into a car's local space. */
    public static final class TrackOverlapContext extends EntityCollisionContext {
        private TrackOverlapContext(Player player) { super(player); }
    }

    public static boolean isTrack(BlockState state) {
        return state.is(BlockTags.RAILS) || AllTags.AllBlockTags.TRACKS.matches(state)
                || state.getBlock() instanceof ITrackBlock || state.getBlock() instanceof FakeTrackBlock;
    }

    public static boolean trackOnlyOcclusion(Level level, Player player, Vec3 eye, Vec3 target, net.minecraft.core.BlockPos targetPos) {
        Vec3 direction = target.subtract(eye);
        double length = direction.length();
        if (length < 1e-7) return false;

        Vec3 advance = direction.scale(1.0 / (length * 128));
        Vec3 start = eye;
        for (int i = 0; i < 256; i++) {
            var hit = level.clip(new ClipContext(start, target, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, new TrackOverlapContext(player)));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetPos)) return true;
            if (!isTrack(level.getBlockState(hit.getBlockPos()))) return false;

            double travelled = eye.distanceTo(hit.getLocation());
            if (travelled >= length - 1.0 / 128) return true;
            start = hit.getLocation().add(advance);
        }
        return false;
    }

    public static BpConnectorPicking.Hit select(Player player, Vec3 eye, Vec3 end, HitResult obstacle, float partial) {
        Level level = player.level();
        double reach = eye.distanceToSqr(end);
        double limit = obstacle == null || obstacle.getType() == HitResult.Type.MISS ? reach
                : SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, eye, obstacle.getLocation());
        var hand = player.getMainHandItem();
        boolean track = obstacle instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                && (hand.isEmpty() || BpConnectorBlock.isWrench(hand) || hand.getItem() instanceof CableCutterItem)
                && isTrack(level.getBlockState(block.getBlockPos()));
        double search = track ? Math.min(reach, Math.pow(Math.sqrt(limit) + TRACK_OVERLAP, 2)) : limit;
        var head = nearest(level, eye, end, search, partial, player, track ? TRACK_AIM_MARGIN : 0);
        if (head == null) return null;

        if (head.distanceSquared() > limit + 1e-7) {
            // Only the rail outline yields. Check everything behind it up to the selected fitting.
            var hit = level.clip(new ClipContext(eye, head.worldPoint(), ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, new TrackOverlapContext(player)));
            if (hit.getType() != HitResult.Type.MISS
                    && SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, eye, hit.getLocation()) + 1e-7 < head.distanceSquared())
                return null;
            var mount = BpConnectorPicking.nearest(level, eye, head.worldPoint(), head.distanceSquared(), connector -> {
                if (level.isClientSide()) {
                    var body = SableCompanion.INSTANCE.getContainingClient(connector);
                    return body == null ? null : body.renderPose(partial);
                }
                var body = SableCompanion.INSTANCE.getContaining(connector);
                return body == null ? null : body.logicalPose();
            });
            if (mount != null && mount.distanceSquared() + 1e-7 < head.distanceSquared()) return null;
        }
        return head.distanceSquared() <= entityLimit(player, eye, end, head.distanceSquared()) + 1e-7 ? head : null;
    }

    static double entityLimit(Player player, Vec3 eye, Vec3 end, double limit) {
        for (var entity : player.level().getEntities(player, new AABB(eye, end).inflate(1), e -> e.isPickable() && !e.isSpectator())) {
            var box = entity.getBoundingBox().inflate(entity.getPickRadius());
            if (box.contains(eye)) return 0;
            var hit = box.clip(eye, end);
            if (hit.isPresent()) limit = Math.min(limit, eye.distanceToSqr(hit.get()));
        }
        return limit;
    }

    public static BpConnectorPicking.Hit nearest(Level level,Vec3 eye,Vec3 end,double limit,float partial) {
        return nearest(level,eye,end,limit,partial,null);
    }
    public static BpConnectorPicking.Hit nearest(Level level,Vec3 eye,Vec3 end,double limit,float partial,Player viewer) {
        return nearest(level,eye,end,limit,partial,viewer,0);
    }
    private static BpConnectorPicking.Hit nearest(Level level,Vec3 eye,Vec3 end,double limit,float partial,Player viewer,double margin) {
        BpConnectorPicking.Hit best=null;
        boolean bestExact=false;
        double anchorRangeSquared=Math.pow(eye.distanceTo(end)+7,2);
        for(var c:PneumaticLinkManager.getBpConnectors(level)) {
            if(BpHose.root(c)!=level||!BpHose.visible(c))continue;
            // The held fitting sits close to the camera; it must not intercept the other end.
            // Right-clicking empty space already releases it through the dedicated drop action.
            if(viewer!=null&&viewer.getUUID().equals(c.hoseState().holder))continue;
            if(BpHose.anchor(c,partial).distanceToSqr(eye)>anchorRangeSquared)continue;
            var box=level.isClientSide()?BpHose.headBox(c,partial).inflate(.015625):BpHose.serverPickBox(c);
            var point=box.clip(eye,end);
            boolean exact=point.isPresent();
            if(!exact) {
                if(bestExact || margin==0)continue;
                point=box.inflate(margin).clip(eye,end);
                if(point.isEmpty())continue;
            }
            double distance=eye.distanceToSqr(point.get());
            if(distance>limit+1e-7)continue;
            if(best!=null && exact==bestExact) {
                double difference=distance-best.distanceSquared();
                if(difference>1e-7 || Math.abs(difference)<=1e-7 && c.getBlockPos().compareTo(best.connector().getBlockPos())>=0)continue;
            }
            Vec3 local;
            if(level.isClientSide()){var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(c);local=body==null?point.get():body.renderPose(partial).transformPositionInverse(point.get());}
            else local=BpHose.local(c,point.get());
            best=new BpConnectorPicking.Hit(c,new BlockHitResult(local,BpHose.face(c),c.getBlockPos(),false),point.get(),distance);
            bestExact=exact;
        }
        return best;
    }
}
