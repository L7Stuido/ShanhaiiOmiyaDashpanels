package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.registry.ModItems;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Validates rail-occluded brake-pipe endpoint clicks before reusing the block interaction. */
public final class PneumaticEndpointInteractionEvents {
    private PneumaticEndpointInteractionEvents() { }

    public static InteractionResult use(ServerPlayer player, BlockPos requested, InteractionHand hand) {
        if (!player.isAlive() || player.isSpectator() || !player.mayBuild()
                || !ModItems.isHose(player.getItemInHand(hand))) return InteractionResult.FAIL;

        var level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
        var obstacle = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        PneumaticEndpointPicking.Hit hit = PneumaticEndpointPicking.trackOccludedPort(
                player, eye, end, obstacle, 1, endpoint -> {
                    var body = SableCompanion.INSTANCE.getContaining(endpoint);
                    return body == null ? null : body.logicalPose();
                });
        if (hit == null && level.getBlockEntity(requested) instanceof cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity endpoint) {
            var body = SableCompanion.INSTANCE.getContaining(endpoint);
            hit = PneumaticEndpointPicking.selectPort(player, endpoint, eye, end, obstacle,
                    body == null ? null : body.logicalPose());
        }
        if (hit == null || !hit.endpoint().getBlockPos().equals(requested)) return InteractionResult.FAIL;

        var endpoint = PneumaticLinkManager.authoritativeEndpoint(hit.endpoint());
        if (endpoint == null || !endpoint.getBlockPos().equals(requested)) return InteractionResult.FAIL;
        if (!level.mayInteract(player, requested)
                || !level.getWorldBorder().isWithinBounds(BlockPos.containing(hit.worldPoint()))) return InteractionResult.FAIL;
        if (!(endpoint.getBlockState().getBlock() instanceof PneumaticEndpointBlock block)) return InteractionResult.FAIL;
        InteractionResult result = block.interactWithHoseItem(endpoint, player, hand, hit.blockHit());
        if (Boolean.getBoolean("panelPickingPreview")) System.out.println("SABLE_PNEUMATIC_USE_DIAGNOSTIC pos="
                + requested + " face=" + hit.blockHit().getDirection() + " result=" + result
                + " links=" + endpoint.getLinks());
        return result;
    }
}
