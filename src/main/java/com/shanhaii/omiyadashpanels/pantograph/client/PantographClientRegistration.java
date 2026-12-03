package com.shanhaii.omiyadashpanels.pantograph.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.pantograph.PantographPositionRegistration;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT)
public final class PantographClientRegistration {
    @SubscribeEvent public static void screens(RegisterMenuScreensEvent event){event.register(PantographPositionRegistration.MENU.get(),PantographPositionScreen::new);}
}
