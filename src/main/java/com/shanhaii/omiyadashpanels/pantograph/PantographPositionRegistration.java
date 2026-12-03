package com.shanhaii.omiyadashpanels.pantograph;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.*;

public final class PantographPositionRegistration {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,ReverserAddon.MOD_ID);
    public static final DeferredHolder<MenuType<?>,MenuType<PantographPositionMenu>> MENU=MENUS.register("pantograph_position",()->IMenuTypeExtension.create(PantographPositionMenu::new));
    public static void register(IEventBus bus){MENUS.register(bus);bus.addListener(PantographPositionPacket::register);}
    public static void interact(PlayerInteractEvent.RightClickBlock event){
        var player=event.getEntity();
        if(!player.isShiftKeyDown()||!(event.getItemStack().getItem() instanceof com.simibubi.create.content.equipment.wrench.WrenchItem||event.getItemStack().is(moth.boxxed.panels.index.PanelTags.Items.WRENCH)))return;
        var be=SableDashpanelsAccess.findBlockEntity(event.getLevel(),event.getPos());
        if(!(be instanceof PantographOffsetAccess))return;
        event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);
        if(player instanceof ServerPlayer server&&player.mayBuild()&&!player.isSpectator()&&player.isAlive()&&PantographOffsets.withinReach(player,be,1)){
            server.openMenu(new SimpleMenuProvider((id,inventory,p)->new PantographPositionMenu(id,inventory,be),Component.literal("受电弓位移")),buf->buf.writeBlockPos(be.getBlockPos()));
        }
    }
}
