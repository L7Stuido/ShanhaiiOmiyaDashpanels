package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.cab.DeskDisplay;
import com.shanhaii.omiyadashpanels.cab.client.DeskDisplayRenderer;
import moth.boxxed.panels.api.panel.*;
import moth.boxxed.panels.index.PanelBlocks;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="coupling_smoke", value=Dist.CLIENT)
public final class DeskDisplayTrial {
    private static final BlockPos POS = new BlockPos(0,80,0);
    private static int stage, ticks;
    private static final long started = System.nanoTime();
    private static final DeskDisplay DEMO = new DeskDisplay("本务 手动","18:32:45","横滨中央停车场东海道本线上行站台","上行第二旅客到发线","128 m",
            "黄灯 · 接近停车站 横滨中央 · 请点按 ATS 确认",true,0,0,0);
    @SubscribeEvent public static void overlay(RenderGuiEvent.Post e) {
        if (!Boolean.getBoolean("deskDisplayTrial") || stage < 2) return;
        var g=e.getGuiGraphics(); g.pose().pushPose(); g.pose().translate(12,12,0);
        DeskDisplayRenderer.hud(g,DEMO,stage == 2 ? 0 : 69);
        g.pose().popPose();
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if (!Boolean.getBoolean("deskDisplayTrial")) return;
        var mc=Minecraft.getInstance();
        if (System.nanoTime()-started>240_000_000_000L) {System.out.println("DESK_TRIAL_TIMEOUT "+stage);mc.stop();return;}
        if (stage==0 && mc.screen!=null && mc.getOverlay()==null) {
            stage++;mc.options.pauseOnLostFocus=false;mc.options.fov().set(34);mc.options.guiScale().set(2);mc.resizeDisplay();
            mc.createWorldOpenFlows().createFreshLevel("desk-"+System.currentTimeMillis(),new LevelSettings("Desk",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(22,false,false),
                    r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
        } else if (stage==1 && mc.player!=null && mc.getSingleplayerServer()!=null) {
            var server=mc.getSingleplayerServer();var player=mc.player.getUUID();stage++;
            server.execute(()->{
                var level=server.overworld();level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);level.setDayTime(18000);
                level.setBlockAndUpdate(POS.south(),Blocks.STONE.defaultBlockState());
                for(int x=-2;x<=2;x++)for(int z=-4;z<=1;z++)level.setBlockAndUpdate(new BlockPos(x,78,z),Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(POS,PanelBlocks.WALL_CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,Direction.NORTH));
                var panel=(AbstractPanelBlockEntity)level.getBlockEntity(POS);panel.init();
                var desk=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"LCD",5);desk.setPos(5,6);CouplingPanels.sync(desk);
                server.getPlayerList().getPlayer(player).connection.teleport(.81,79,-.95,0,3);
            });
        } else if ((stage==2 || stage==3) && mc.level!=null && mc.screen==null && mc.getOverlay()==null && ++ticks>=65) {
            Screenshot.grab(mc.gameDirectory,"desk-"+stage+".png",mc.getMainRenderTarget(),m->System.out.println("DESK_TRIAL "+m.getString()));
            ticks=0;stage++;
        } else if (stage==4 && ++ticks>12) { System.out.println("DESK_TRIAL_PASS");mc.stop();stage++; }
    }
}
