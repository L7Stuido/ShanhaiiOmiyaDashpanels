package jp.omiyalab.omiyasignals.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.network.chat.Component;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import com.simibubi.create.content.trains.track.ITrackBlock;

/** Right-click a Create rail to select its custom section before placement. */
public class OmiyaSignalItem extends BlockItem {
    public OmiyaSignalItem(Block block, Properties props) { super(block, props); }
    @Override public InteractionResult useOn(UseOnContext context) {
        BlockPos clicked = context.getClickedPos();
        if (!(context.getLevel().getBlockState(clicked).getBlock() instanceof ITrackBlock)) return super.useOn(context);
        ItemStack stack = context.getItemInHand();
        // A freshly held signal uses the first rail click to bind a section.
        // Once bound, let BlockItem perform normal placement even when the
        // player clicks the rail itself (the usual way to place a wayside
        // signal). Sneaking provides an explicit re-bind gesture.
        if (OmiyaBlocks.readBinding(stack) != null
            && (context.getPlayer() == null || !context.getPlayer().isShiftKeyDown())) {
            return super.useOn(context);
        }
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        String binding = SignalRuntimeAccess.provider().bindTrack(level, clicked, context.getPlayer() == null ? net.minecraft.world.phys.Vec3.ZERO : context.getPlayer().getLookAngle());
        if (binding == null) {
            if (context.getPlayer() != null) context.getPlayer().displayClientMessage(Component.translatable("message.omiyasignals.no_section"), true);
            return InteractionResult.CONSUME;
        }
        OmiyaBlocks.writeBinding(stack, binding);
        if (context.getPlayer() != null) context.getPlayer().displayClientMessage(Component.translatable("message.omiyasignals.bound", binding), true);
        return InteractionResult.sidedSuccess(false);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (OmiyaBlocks.readBinding(context.getItemInHand()) == null) {
            if (context.getPlayer() != null) context.getPlayer().displayClientMessage(Component.translatable("message.omiyasignals.bind_first"), true);
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }
}
