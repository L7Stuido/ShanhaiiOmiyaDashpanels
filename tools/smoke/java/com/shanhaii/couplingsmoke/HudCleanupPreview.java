package com.shanhaii.couplingsmoke;

import net.minecraft.client.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Exercise actual editor buttons at two GUI scales, then screenshot and exit. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class HudCleanupPreview {
    private static int stage,ticks;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("hudCleanupPreview"))return;var mc=Minecraft.getInstance();
        if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();mc.options.guiScale().set(2);mc.resizeDisplay();mc.setScreen(CabEditorPreview.cleanup());stage=1;return;}
        if(!(mc.screen instanceof CabEditorPreview screen)||mc.getOverlay()!=null||++ticks<35)return;ticks=0;
        int width=mc.getWindow().getGuiScaledWidth();
        if(stage==1){screen.mouseClicked(12,160,0);stage++;return;}
        String name=switch(stage){case 2->"hud-orphan-selected.png";case 3->"hud-orphan-deleted.png";case 4->"hud-orphans-cleared.png";case 5->"hud-orphans-compact.png";default->"hud-orphans-compact-cleared.png";};
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->System.out.println("HUD_CLEANUP "+m.getString()));
        if(stage==2){screen.mouseClicked(width-150,95,0);check(screen.orphanCount()==7,"single orphan removed");}
        else if(stage==3){screen.mouseClicked(25,60,0);check(screen.orphanCount()==0,"bulk cleanup retains live rows");}
        else if(stage==4){mc.options.guiScale().set(4);mc.resizeDisplay();mc.setScreen(CabEditorPreview.cleanup());}
        else if(stage==5){screen.mouseClicked(25,85,0);check(screen.orphanCount()==0,"compact cleanup button works");}
        else{System.out.println("HUD_CLEANUP_ALL_PASSED");mc.stop();return;}stage++;
    }
    private static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);System.out.println("HUD_CLEANUP_CHECK "+message);}
}
