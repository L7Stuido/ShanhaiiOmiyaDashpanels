package cn.wanggong.railbrakes.item;

import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/** Shears a pneumatic cable at the clicked endpoint face. */
public final class CableCutterItem extends Item {
    public CableCutterItem(final Properties properties) { super(properties); }
    @Override public InteractionResult useOn(final UseOnContext context) {
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getLevel().getBlockState(context.getClickedPos()).getBlock() instanceof PneumaticEndpointBlock block)
                || !PneumaticEndpointBlock.isPneumaticPort(context.getLevel().getBlockState(context.getClickedPos()), context.getClickedFace())) {
            return InteractionResult.PASS;
        }
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof PneumaticEndpointBlockEntity endpoint)) return InteractionResult.PASS;
        if (!PneumaticLinkManager.cutAt(endpoint, context.getClickedFace())) return InteractionResult.PASS;
        if (context.getPlayer() != null) {
            context.getItemInHand().hurtAndBreak(1, context.getPlayer(), net.minecraft.world.entity.LivingEntity.getSlotForHand(context.getHand()));
        }
        return InteractionResult.SUCCESS;
    }
}
