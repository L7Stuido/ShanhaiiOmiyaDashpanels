package cn.wanggong.railbrakes.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import cn.wanggong.railbrakes.registry.ModBlocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import java.util.List;

public final class HiddenBrakePipeItem extends BlockItem {
    public HiddenBrakePipeItem(Properties properties) { super(ModBlocks.BRAKE_PIPE.get(), properties); }
    @Override public String getDescriptionId() { return "item.railbrakes.hidden_brake_pipe"; }
    // Both hose tools place the ordinary pipe block; keep its normal drops and pick-block item.
    @Override public void registerBlocks(java.util.Map<Block, Item> blockToItemMap, Item item) { }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("tooltip.railbrakes.hidden_brake_pipe").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
