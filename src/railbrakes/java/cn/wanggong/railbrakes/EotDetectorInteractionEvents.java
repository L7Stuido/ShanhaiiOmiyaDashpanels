package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.EndOfTrainDetectorBlock;
import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Same neighbour-cell fallback as BPconnector when the translated plate is clicked. */
@EventBusSubscriber(modid = RailBrakes.MOD_ID)
public final class EotDetectorInteractionEvents {
    private EotDetectorInteractionEvents() { }

    @SubscribeEvent
    public static void onRightClickBlock(final PlayerInteractEvent.RightClickBlock event) {
        final Level level = event.getLevel();
        if (level.isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        final BlockPos clickedPos = event.getPos();
        if (level.getBlockState(clickedPos).getBlock() instanceof EndOfTrainDetectorBlock) return;

        final Player player = event.getEntity();
        final ItemStack stack = event.getItemStack();
        if (!BpConnectorBlock.isWrench(stack)) return;

        final Vec3 eye = player.getEyePosition(1.0F);
        final double vanillaDistance = event.getHitVec().getLocation().distanceTo(eye);
        BlockPos bestPos = null;
        EndOfTrainDetectorBlock bestBlock = null;
        double bestDistance = Double.POSITIVE_INFINITY;

        for (final BlockPos candidate : BlockPos.betweenClosed(
                clickedPos.offset(-2, -2, -2), clickedPos.offset(2, 2, 2))) {
            final BlockState state = level.getBlockState(candidate);
            if (!(state.getBlock() instanceof EndOfTrainDetectorBlock block)) continue;
            if (!(level.getBlockEntity(candidate) instanceof EndOfTrainDetectorBlockEntity)) continue;
            final BlockHitResult hit = block.clipTranslatedShape(level, candidate, state, player);
            if (hit == null) continue;
            final double distance = hit.getLocation().distanceTo(eye);
            if (distance > vanillaDistance + 1.0e-4 || distance >= bestDistance) continue;
            bestDistance = distance;
            bestPos = candidate.immutable();
            bestBlock = block;
        }

        if (bestPos == null || bestBlock == null) return;
        bestBlock.openPositionMenu(level, bestPos, player);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
