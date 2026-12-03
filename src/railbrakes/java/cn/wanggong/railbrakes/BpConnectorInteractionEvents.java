package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.BpConnectorBlock;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Validates clicks at the displaced model, then reuses the block's native interaction. */
public final class BpConnectorInteractionEvents {
    private BpConnectorInteractionEvents() { }
    public static InteractionResult use(ServerPlayer player, BlockPos requested, InteractionHand hand) {
        return use(player,requested,hand,false);
    }
    public static InteractionResult use(ServerPlayer player,BlockPos requested,InteractionHand hand,boolean hoseHead) {
        if(!player.isAlive()||player.isSpectator()||!player.mayBuild())return InteractionResult.FAIL;
        var level=player.serverLevel();
        Vec3 eye=player.getEyePosition();
        Vec3 end=eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
        var obstacle=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        BpConnectorPicking.Hit target;
        if (hoseHead) {
            target = BpHosePicking.select(player,eye,end,obstacle,1);
        } else {
            double limit=obstacle.getType()==HitResult.Type.MISS?eye.distanceToSqr(end):
                    SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level,eye,obstacle.getLocation());
            target=BpConnectorPicking.trackOccludedHosePort(player,eye,end,obstacle,1);
            if(target==null)target=BpConnectorPicking.nearest(level,eye,end,BpHosePicking.entityLimit(player,eye,end,limit),connector->{
                var body=SableCompanion.INSTANCE.getContaining(connector);
                return body==null?null:body.logicalPose();
            });
            if(target==null)target=BpConnectorPicking.trackOccludedConnector(player,eye,end,obstacle,connector->{
                var body=SableCompanion.INSTANCE.getContaining(connector);
                return body==null?null:body.logicalPose();
            });
            if(target==null&&level.getBlockEntity(requested) instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity requestedConnector
                    &&!requestedConnector.isRemoved()) {
                var body=SableCompanion.INSTANCE.getContaining(requestedConnector);
                var candidate=BpConnectorPicking.clip(requestedConnector,eye,end,body==null?null:body.logicalPose());
                if(candidate!=null) {
                    double distance=candidate.distanceSquared();
                    double reach=eye.distanceToSqr(end);
                    boolean visible=distance<=limit+1e-7;
                    if(!visible&&obstacle instanceof BlockHitResult blocked
                            &&BpHosePicking.isTrack(level.getBlockState(blocked.getBlockPos()))) {
                        double trackLimit=Math.min(reach,Math.pow(Math.sqrt(limit)+2.0,2));
                        visible=distance<=trackLimit+1e-7&&BpHosePicking.trackOnlyOcclusion(
                                level,player,eye,candidate.worldPoint(),requestedConnector.getBlockPos());
                    }
                    if(visible&&distance<=BpHosePicking.entityLimit(player,eye,end,distance)+1e-7)target=candidate;
                }
            }
        }
        if(target==null||!target.connector().getBlockPos().equals(requested))return InteractionResult.FAIL;
        var connector=target.connector();
        if(!level.mayInteract(player,requested)||!level.getWorldBorder().isWithinBounds(BlockPos.containing(target.worldPoint())))
            return InteractionResult.FAIL;
        if (!hoseHead && player.getItemInHand(hand).getItem() instanceof cn.wanggong.railbrakes.item.CouplerLinkWireItem) {
            boolean selected = SimurailCouplerLinkManager.selectConnector(player, connector);
            if (selected) player.swing(hand, true);
            return selected ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }
        if(hoseHead) {
            var stack=player.getItemInHand(hand);
            if(stack.getItem() instanceof cn.wanggong.railbrakes.item.CableCutterItem) {
                if(!PneumaticLinkManager.cutAt(connector,BpHose.face(connector)))return InteractionResult.FAIL;
                stack.hurtAndBreak(1,player,net.minecraft.world.entity.LivingEntity.getSlotForHand(hand));
            } else if(BpConnectorBlock.isWrench(stack)) {
                var result=((BpConnectorBlock)connector.getBlockState().getBlock()).interactAt(
                        connector.getLevel(),requested,player,hand,target.blockHit());
                if(!result.consumesAction())return result;
            } else if(hand!=InteractionHand.MAIN_HAND||!BpHose.takeOrJoin(player,connector))return InteractionResult.FAIL;
            player.swing(hand,true);return InteractionResult.SUCCESS;
        }
        var result=((BpConnectorBlock)connector.getBlockState().getBlock()).interactAt(
                connector.getLevel(),requested,player,hand,target.blockHit());
        if(result.consumesAction())player.swing(hand,true);
        return result;
    }
}
