package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.Locale;

/** Opt-in presentation in its own new save, using the same railway as the server trial. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class ThreeStationClient {
    static int stage,buildTick;
    static volatile boolean stationPhoto,turnbackPhoto,terminalPhoto;
    static boolean firstShot,secondShot,lastShot,follow=true;
    static volatile boolean consistPhoto;
    static boolean capturedConsist;
    static ThreeStationTrial trial;
    static MinecraftServer owner;
    static String saveName;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("threeStationTrial"))return;
        var mc=Minecraft.getInstance();
        if(stage==0 && mc.screen!=null && mc.getOverlay()==null){
            stage=1;mc.options.pauseOnLostFocus=false;mc.options.languageCode="zh_cn";
            mc.getLanguageManager().setSelected("zh_cn");mc.options.guiScale().set(2);
            mc.options.renderDistance().set(7);mc.options.simulationDistance().set(5);
            mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.reloadResourcePacks();mc.resizeDisplay();
        }else if(stage==1 && mc.getOverlay()==null){
            stage=2;saveName="T03-"+System.currentTimeMillis();
            mc.createWorldOpenFlows().createFreshLevel(saveName,new LevelSettings("T03 三站双折返试验线",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(104,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
        }
        if(mc.level==null || mc.player==null || mc.screen!=null || mc.getOverlay()!=null)return;
        if(consistPhoto&&!capturedConsist){capturedConsist=true;photo(mc,"Y04-consist.png");}
        if(stationPhoto&&!firstShot){firstShot=true;photo(mc,"T03-running.png");}
        if(turnbackPhoto&&!secondShot){secondShot=true;photo(mc,"T03-reversal.png");}
        if(terminalPhoto&&!lastShot){lastShot=true;photo(mc,"T03-arrival.png");}
    }
    static void photo(Minecraft mc,String name){
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->System.out.println("T03_SCREEN "+m.getString()));
    }
    @SubscribeEvent public static void running(ServerTickEvent.Post e){
        if(!Boolean.getBoolean("threeStationTrial")||stage!=2)return;
        var server=e.getServer();
        if(server.getPlayerList().getPlayers().isEmpty())return;
        var player=server.getPlayerList().getPlayers().getFirst();
        if(trial==null){
            trial=Boolean.getBoolean("yardTrial")?new YardTrial():new ThreeStationTrial();owner=server;trial.level=server.overworld();
            trial.level.setDayTime(1000);
            trial.build();buildTick=server.getTickCount();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(ThreeStationTrial.X+12,ThreeStationTrial.Y+8,5);
            System.out.println("T03_WORLD "+saveName);
            return;
        }
        if(owner!=server || server.getTickCount()-buildTick<40)return;
        var yard=trial instanceof YardTrial y?y:null;
        if(trial.train==null){if(yard!=null)yard.startServices();else{trial.publish();trial.assemble();}return;}
        if(server.getTickCount()-buildTick==85){
            trial.enableAutomatic();if(yard!=null)yard.shunter.enableAutomatic();
        }
        if(trial.run==null){
            trial.run=RailwayOperations.get(server).runs().stream().filter(r->r.trainNumber.equals("T03")).findFirst().orElse(null);
            if(trial.run==null)return;
        }
        var run=trial.run;
        if(yard!=null&&yard.shunter.run==null)yard.shunter.run=RailwayOperations.get(server).runs().stream().filter(r->r.trainNumber.equals("Y04")).findFirst().orElse(null);
        var other=yard==null?null:yard.shunter.run;
        boolean watchShunt=other!=null && !other.state.equals("COMPLETE") && other.step>=1;
        if(watchShunt)run=other;
        var point=(watchShunt?yard.shunter.train:trial.train).logicalPose().position();
        if(player.isShiftKeyDown())follow=false;
        if(follow && server.getTickCount()%2==0){
            player.teleportTo(point.x()-(watchShunt?15:10),point.y()+4.2,point.z()-(watchShunt?16:8));
            player.setYRot(-51);player.setXRot(20);
            player.connection.teleport(player.getX(),player.getY(),player.getZ(),-51,20);
        }
        if(server.getTickCount()%8==0){
            var step=run.route.steps().get(run.step);
            String target=step.station().isBlank()?"线路通过点":step.station();
            String status=switch(run.state){
                case "APPROACH_ORIGIN"->"驶向始发站";case "RUNNING"->"运行";case "DWELL"->"停站";
                case "BRAKING"->"制动";case "CHARGING"->"充风";case "COMPLETE"->"全程完成";
                case "WAITING_TIME"->"等待发车";default->run.state;
            };
            player.displayClientMessage(Component.literal(String.format(Locale.ROOT,"%s   %s   ·   %s   ·   %.1f km/h   ·   第 %d 轮 · 第 %d/%d 项",run.trainNumber,target,status,run.lastSpeed*3.6,run.cycle+1,run.step+1,run.route.steps().size())),true);
            if(server.getTickCount()%100==0)System.out.printf(Locale.ROOT,"T03_LIVE %s step=%d actual=%d z=%.2f %s %s%n",run.trainNumber,run.step,run.actual.size(),point.z(),run.state,run.reason);
            if(watchShunt && other.step==2 && run.lastSpeed>.2 && point.z()>24)consistPhoto=true;
            if(run.state.equals("COMPLETE"))terminalPhoto=true;
            else if(point.z()>112)turnbackPhoto=true;
            else if(!watchShunt && point.x()>12 && point.x()<19 && run.lastSpeed>.1)stationPhoto=true;
        }
    }
}
