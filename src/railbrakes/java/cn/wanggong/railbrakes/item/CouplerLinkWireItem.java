package cn.wanggong.railbrakes.item;

import cn.wanggong.railbrakes.SimurailCouplerLinkManager;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/** Two-click tool that associates a BPconnector with a SimuRail automatic coupler. */
public final class CouplerLinkWireItem extends Item {
    public CouplerLinkWireItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var blockEntity = level.getBlockEntity(context.getClickedPos());
        boolean connector = blockEntity instanceof BpConnectorBlockEntity;
        boolean coupler = SimurailCouplerLinkManager.isSimurailCoupler(blockEntity);
        if (!connector && !coupler) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.FAIL;

        boolean accepted = connector
                ? SimurailCouplerLinkManager.selectConnector(player, (BpConnectorBlockEntity) blockEntity)
                : SimurailCouplerLinkManager.pairWithCoupler(player, blockEntity);
        return accepted ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }
}
