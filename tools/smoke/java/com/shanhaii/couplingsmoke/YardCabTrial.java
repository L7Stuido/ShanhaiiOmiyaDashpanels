package com.shanhaii.couplingsmoke;

import java.util.*;
import com.google.gson.JsonArray;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import net.minecraft.client.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Two published timetables and the normal server seat -> client HUD packet path. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class YardCabTrial {
    static final ThreeStationTrial[] trains={new ThreeStationTrial(),new ThreeStationTrial()};
    static volatile boolean complete;
    static int ticks;static boolean begun,captured,shot;
    static long started=System.nanoTime();

    @SubscribeEvent public static void client(ClientTickEvent.Post event) throws Exception {
        if(!Boolean.getBoolean("yardCabTrial"))return;
        var mc=Minecraft.getInstance();
        if(!begun && mc.screen!=null && mc.getOverlay()==null){
            begun=true;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(5);mc.options.hideGui=false;
            mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.options.guiScale().set(2);mc.resizeDisplay();
            mc.createWorldOpenFlows().createFreshLevel("yard-hud-"+System.currentTimeMillis(),new LevelSettings("Cab",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),
                    new WorldOptions(104,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
        }
        if(mc.player!=null && mc.player.isPassenger() && mc.screen==null && !shot){
            var field=com.shanhaii.omiyadashpanels.cab.client.CabHud.class.getDeclaredField("data");field.setAccessible(true);
            var packet=(CabPackets.Data)field.get(null);
            if(packet!=null)for(var row:packet.rows())if(row.name().equals("车速") && !row.readings().isEmpty() && row.readings().getFirst().value()>3){
                shot=true;System.out.println("SEATED_HUD_ACTUAL_KMH "+row.readings().getFirst().value());
                Screenshot.grab(mc.gameDirectory,"cab-in-service.png",mc.getMainRenderTarget(),m->mc.execute(()->captured=true));break;
            }
        }
        if(complete && captured){System.out.println("TWO_TIMETABLES_AND_SEATED_HUD_PASS");mc.stop();}
        else if(System.nanoTime()-started>200_000_000_000L)throw new AssertionError("Cab timetable trial timed out at "+ticks+" captured="+captured+" complete="+complete);
    }
    @SubscribeEvent public static void server(ServerTickEvent.Post event){
        if(!Boolean.getBoolean("yardCabTrial")||event.getServer().getPlayerList().getPlayers().isEmpty())return;
        var world=event.getServer().overworld();var player=event.getServer().getPlayerList().getPlayers().getFirst();
        int t=++ticks;
        if(t==1){
            trains[1].trackX=20;
            for(int i=0;i<2;i++){var c=trains[i];c.number="H0"+(i+1);c.level=world;c.spawnZ=12;c.build();}
            player.connection.teleport(8,-52,13,0,8);
        }
        if(t==55)for(var c:trains){
            var data=DispatchSavedData.get(event.getServer());
            var start=c.point(16,1);var end=c.point(52,1);
            for(int z:List.of(16,52)){
                var name=c.number+"站"+z;var id=UUID.randomUUID();c.stations.put(name,id);
                var track=new StationTrack(UUID.randomUUID(),"正线",List.of(c.point(z,1).edgeId()),"");
                data.putStation(new StationZone(id,name,"#558899","","minecraft:overworld",List.of(),c.trackX-2,z-3,c.trackX+2,z+3,List.of(),List.of(track)));
            }
            var seen=new HashSet<String>();
            for(int z=0;z<=96;z+=2){
                var pt=c.point(z,1);if(!seen.add(pt.edgeId()))continue;
                String far=Arrays.stream(pt.edgeId().split("~")).filter(n->!n.equals(pt.fromNodeId())).findFirst().orElseThrow();
                data.putSignalSection(new SignalSection(UUID.randomUUID(),c.number+"-"+z,"up",pt.fromNodeId(),far,List.of(pt.edgeId()),false));
            }
            var rows=new JsonArray();rows.add(c.step("ORIGIN",c.number+"站16",start));
            var path=OperationalPathfinder.find(start,end,false,false,true).points();
            for(int i=0;i<path.size();i++){var w=path.get(i);boolean last=i==path.size()-1;
                rows.add(c.step(last?"TERMINATE":"PASS",last?c.number+"站52":"",new OperationalPathfinder.Point(w.edgeId(),w.fromNodeId(),w.position())));}
            c.publishSteps(c.number,rows,1);c.assemble();
            var m=CouplingSmoke.module(c.cab.parentBlockEntity,ReverserModules.SPEEDMETER.get(),"车速",15);
            var bound=CabBindings.get(world).at(c.cab.getParentPos().north());
            bound.layout.put(bound.panels.getFirst().id()+"/"+((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)m).moduleId(),new CabBindings.Widget(.03,.35,1,false));
        }
        if(t==100)for(var c:trains){c.enableAutomatic();}
        if(t==130){
            var c=trains[0];var pos=c.cab.getParentPos().north();
            var seat=new SeatEntity(world);seat.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
            world.addFreshEntity(seat);player.startRiding(seat,true);
            com.shanhaii.omiyadashpanels.controls.ControlSessions.pollSeat(player);
        }
        if(t>140 && t%40==0){
            boolean done=true;
            for(var c:trains){
                var run=RailwayOperations.get(event.getServer()).runs().stream().filter(r->r.trainNumber.equals(c.number)).findFirst().orElse(null);
                done &= run!=null && run.state.equals("COMPLETE") && Math.abs(c.train.logicalPose().position().z()-52.5)<2;
                System.out.println("TIMETABLE_CAB "+t+" "+c.number+" z="+c.train.logicalPose().position().z()+" "+(run==null?"unclaimed":run.state+" "+run.reason));
            }
            complete=done;
        }
    }
}
