package com.shanhaii.couplingsmoke;

import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.rail.RailIds;
import jp.omiyalab.omiyasignals.rail.SignalSectionService;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.world.phys.Vec3;
import jp.omiyalab.omiyasignals.*;
import jp.omiyalab.omiyasignals.block.*;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class WaysideNightTrial {
    static int stage,ticks;
    static Vec3 originalEye;
    static final String worldName="yard-"+System.currentTimeMillis();
    static final BlockPos target=new BlockPos(0,80,0);
    static long begin=System.nanoTime();
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("waysideNight"))return;
        var mc=Minecraft.getInstance();
        if(System.nanoTime()-begin>240_000_000_000L && stage!=10){System.out.println("WAYSIDE_TIMEOUT "+stage);mc.stop();return;}
        if(stage==0 && mc.screen!=null && mc.getOverlay()==null){
            stage++;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(4);mc.options.fov().set(44);mc.options.hideGui=true;
            mc.createWorldOpenFlows().createFreshLevel(worldName,new LevelSettings("Yard",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(104,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
        }else if(stage==1 && mc.player!=null&&mc.getSingleplayerServer()!=null){
            stage++;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            server.execute(()->{
                var world=server.overworld();world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);world.setDayTime(18000);
                for(int x=-8;x<=9;x++)for(int z=-12;z<=3;z++)world.setBlockAndUpdate(new BlockPos(x,79,z),Blocks.STONE.defaultBlockState());
                for(int i=0;i<8;i++){
                    var pos=new BlockPos(i-4,80,0);world.setBlockAndUpdate(pos,OmiyaBlocks.OMIYA_SIGNAL.get().defaultBlockState());
                    ((OmiyaSignalBlockEntity)world.getBlockEntity(pos)).configure(new SignalSettings(String.valueOf((char)('a'+i)),0,0,0,0,false,"trial"+i,i%2==1,"X"+(i+1)));
                }
                checkRadius(world);
                var old=SignalSettings.DEFAULT.save();
                for(var key:java.util.List.of("Pitch","Roll","PoleOffset","Radius","Rust","PlateOffset","NumberOffset"))old.remove(key);
                if(!SignalSettings.DEFAULT.equals(SignalSettings.read(old)))throw new AssertionError("legacy settings");
                SignalRuntimeAccess.install(new SignalRuntimeAccess.Provider(){
                    public java.util.List<SignalRuntimeAccess.Source> sources(ServerLevel w,BlockPos pos,int radius){return radius<65?java.util.List.of():java.util.List.of(new SignalRuntimeAccess.Source("trial7","候选调车",java.util.List.of()));}
                    public String bindTrack(ServerLevel l,BlockPos p){return null;}
                    public int aspectPower(String key,String dir){return switch(key){case "trial0","trial6"->9;case "trial1","trial3"->3;case "trial7"->6;default->0;};}
                    public SignalRuntimeAccess.Indication indication(String key){return new SignalRuntimeAccess.Indication(aspectPower(key,""),"3道");}
                });
                server.getPlayerList().getPlayer(id).connection.teleport(0,80,-8,0,5);
            });
        }else if(stage==2 && mc.level!=null && mc.player!=null && ++ticks>100 && mc.screen==null && mc.getOverlay()==null){
            var be=mc.level.getBlockEntity(new BlockPos(1,80,0));
            if(!(be instanceof OmiyaSignalBlockEntity s) || !s.settings().head().equals("f") || !s.destination().equals("3道"))return;
            mc.player.setYRot(0);mc.player.setXRot(5);stage++;
            Screenshot.grab(mc.gameDirectory,"wayside-night.png",mc.getMainRenderTarget(),m->mc.execute(()->{System.out.println("WAYSIDE_NIGHT_CAPTURE "+m.getString());stage=4;}));
        }else if(stage==4){
            stage=40;
            var server=mc.getSingleplayerServer();
            server.execute(()->{
                var world=server.overworld();
                world.setDayTime(6000);
                for(int i=0;i<4;i++){
                    var be=(OmiyaSignalBlockEntity)world.getBlockEntity(new BlockPos(2-i,80,0));
                    be.configure(new SignalSettings("b",0,0,0,0,false,"trial7",false,"",0,0,6,64,i));
                }
                server.getPlayerList().getPlayer(mc.player.getUUID()).connection.teleport(.9,80,-4.6,0,4);
            });
            ticks=0;
        }else if(stage==40 && ++ticks>35){
            if(mc.level.getBlockEntity(new BlockPos(-1,80,0)) instanceof OmiyaSignalBlockEntity last && last.settings().rust()==3){
                capture(mc,"wayside-finishes.png");stage=42;ticks=0;
                var server=mc.getSingleplayerServer();
                server.execute(()->{
                    for(int i=0;i<4;i++){
                        var be=(OmiyaSignalBlockEntity)server.overworld().getBlockEntity(new BlockPos(2-i,80,0));
                        var s=be.settings();
                        be.configure(s.appearance("g",false,false,"G"+i,-1+10*i,3));
                    }
                });
            }
        }else if(stage==42 && ++ticks>24){
            capture(mc,"wayside-pole-heights.png");stage=43;ticks=0;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            server.execute(()->{
                var world=server.overworld();
                for(int i=-4;i<=3;i++)if(i!=0)world.removeBlock(new BlockPos(i,80,0),false);
                var be=(OmiyaSignalBlockEntity)world.getBlockEntity(target);
                be.configure(new SignalSettings("a",0,0,0,0,false,"trial7",false,"X1",0,0,8,64,2));
                server.getPlayerList().getPlayer(id).connection.teleport(2.25,80,-.95,50,13);
            });
        }else if(stage==43 && ++ticks>24){
            capture(mc,"wayside-x1-mount.png");stage=44;ticks=0;
            var server=mc.getSingleplayerServer();
            server.execute(()->{
                var be=(OmiyaSignalBlockEntity)server.overworld().getBlockEntity(target);
                be.configure(new SignalSettings("e",0,0,0,0,false,"trial4",true,"X5").withNumberOffset(-6));
            });
        }else if(stage==44 && ++ticks>20){
            capture(mc,"wayside-hanging-mount.png");stage=41;ticks=0;
        }else if(stage==41 && ++ticks>6){
            stage=5;
            var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            server.execute(()->{
                var player=server.getPlayerList().getPlayer(id);
                var be=(OmiyaSignalBlockEntity)server.overworld().getBlockEntity(target);
                be.configure(new SignalSettings("e",0,0,0,0,false,"trial4",false,"X5",0,0,16,64,0));
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:wrench")).getDefaultInstance());
                player.connection.teleport(-1.5,81,-2.5,-33,9);
            });
        }else if(stage==5 && mc.player!=null && mc.player.getZ()>-3 &&
                jp.omiyalab.omiyasignals.network.WaysidePackets.wrench(mc.player.getMainHandItem())){
            stage++;ticks=0;mc.options.guiScale().set(2);mc.resizeDisplay();
            mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(target.getCenter(),Direction.NORTH,target,false));
        }else if(stage==6 && mc.screen instanceof jp.omiyalab.omiyasignals.client.SignalEditor){
            if(++ticks<12)return;
            if(ticks==12){capture(mc,"wayside-translate.png");return;}
            if(ticks<15)return;
            try {
                if(ticks<=17){ModuleGizmoPreview.dragTranslation(ticks-15,.2);return;}
                if(ticks==18){press(mc,"工具：三轴移动");return;}
                if(ticks<24)return;
                if(ticks==24){capture(mc,"wayside-rotate.png");return;}
                if(ticks>=25 && ticks<=27){ModuleGizmoPreview.dragRotation(ticks-25,17);return;}
                if(ticks==28){
                    var screen=mc.screen;
                    double x=screen.width/2d,y=screen.height/2d;
                    originalEye=mc.gameRenderer.getMainCamera().getPosition();
                    if(!screen.mouseClicked(x,y,1) || !screen.mouseDragged(x+125,y-12,1,125,-12) || !screen.mouseReleased(x+125,y-12,1))
                        throw new AssertionError("right orbit did not consume its gesture");
                    return;
                }
                if(ticks==34){
                    if(mc.gameRenderer.getMainCamera().getPosition().distanceTo(originalEye)<1)
                        throw new AssertionError("camera did not orbit");
                    capture(mc,"wayside-number-bracket.png");
                    press(mc,"附属股道号 关");
                    return;
                }
                if(ticks==36){
                    for(int n=0;n<6;n++)step(mc,200,"−");
                    return;
                }
                if(ticks==38){capture(mc,"wayside-indicator-before.png");return;}
                if(ticks==40){
                    int y=(mc.screen.height-229)/2+16+82;
                    for(int n=0;n<10;n++)step(mc,y,"−");
                    return;
                }
                if(ticks==44){capture(mc,"wayside-indicator-lowered.png");return;}
                if(ticks==45){
                    for(int n=0;n<10;n++)step(mc,200,"+");
                    return;
                }
                if(ticks==47){capture(mc,"wayside-number-raised.png");return;}
                if(ticks==48){
                    press(mc,"锈蚀：无锈");press(mc,"锈蚀：轻锈");
                    for(int n=0;n<16;n++)step(mc,146);
                    step(mc,177);return;
                }
                if(ticks==65){press(mc,"下个来源");return;}
                if(ticks<85)return;
                var field=mc.screen.getClass().getDeclaredField("sampledPower");field.setAccessible(true);
                if(field.getInt(mc.screen)!=6)throw new AssertionError("candidate code "+field.getInt(mc.screen));
            } catch(Exception e){throw new RuntimeException(e);}
            press(mc,"安装：立杆");
            press(mc,"安装：悬挂");
            mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.EditBox)
                    .map(w->(net.minecraft.client.gui.components.EditBox)w).findFirst().orElseThrow().setValue("X42");
            press(mc,"E 灯列中继");
            press(mc,"F 进路预告");
            press(mc,"保存");
            stage++;
        }else if(stage==7 && mc.level.getBlockEntity(target) instanceof OmiyaSignalBlockEntity be && be.settings().head().equals("g")){
            if(!valid(be))throw new AssertionError("editing appearance lost binding");
            if(mc.gameRenderer.getMainCamera().getPosition().distanceTo(originalEye)>.25)throw new AssertionError("camera did not restore on close");
            System.out.println("WAYSIDE_ORBIT_PLATE_OK");
            stage++;
            mc.level.disconnect();mc.disconnect();
            mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
        }else if(stage==8 && mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen && mc.getOverlay()==null){
            stage++;
            mc.createWorldOpenFlows().openWorld(worldName,()->{throw new AssertionError("world reopen cancelled");});
        }else if(stage==9 && mc.level!=null && mc.level.getBlockEntity(target) instanceof OmiyaSignalBlockEntity be){
            if(!be.settings().head().equals("g") || !valid(be))return;
            System.out.println("WAYSIDE_WRENCH_SAVE_REJOIN_OK");
            stage++;mc.stop();
        }
    }
    private static void checkRadius(ServerLevel level){
        var graph=new TrackGraph();
        var up=new Vec3(0,1,0);
        var a=new TrackNode(new TrackNodeLocation(0,80,0).in(level),1,up);
        var b=new TrackNode(new TrackNodeLocation(100,80,0).in(level),2,up);
        graph.addNode(a);graph.addNode(b);
        var material=TrackMaterial.ANDESITE;
        var track=new TrackEdge(a,b,null,material);
        graph.putConnection(a,b,track);
        graph.putConnection(b,a,new TrackEdge(b,a,null,material));
        var rails=com.simibubi.create.Create.RAILWAYS.trackNetworks;
        rails.put(graph.id,graph);
        try{
            var service=new SignalSectionService();
            var data=new DispatchSavedData();
            service.rebuildTopology();
            var edge=RailIds.edge(track);
            service.configure(java.util.UUID.randomUUID(),"remote span","up",java.util.List.of(edge+"#750000000",edge+"#950000000"),false,data);
            service.refresh(data,java.util.List.of());
            var near=service.sources(level,target,64);
            var far=service.sources(level,target,76);
            if(!near.isEmpty() || far.size()!=1)throw new AssertionError("section radius "+near+" / "+far);
            var be=(OmiyaSignalBlockEntity)level.getBlockEntity(target);
            var previous=be.settings();
            be.configure(previous.detection(far.getFirst().key(),64));
            if(service.locate(be)!=null)throw new AssertionError("projection outside section span");
            be.configure(previous.detection(far.getFirst().key(),76));
            if(service.locate(be)==null)throw new AssertionError("expanded projection");
            be.configure(previous);
            System.out.println("WAYSIDE_SECTION_RADIUS_OK");
        }finally{rails.remove(graph.id);}
    }
    private static void capture(Minecraft mc,String name){
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->System.out.println("WAYSIDE_CAPTURE "+m.getString()));
    }
    private static void step(Minecraft mc,int y){step(mc,y,"+");}
    private static void step(Minecraft mc,int y,String label){
        mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button)
                .map(w->(net.minecraft.client.gui.components.Button)w).filter(b->b.getY()==y && b.getMessage().getString().equals(label)).findFirst().orElseThrow().onPress();
    }
    private static boolean valid(OmiyaSignalBlockEntity be){
        var s=be.settings();
        return s.source().equals("trial7") && s.plate() && s.plateOffset()==-10 && s.numberOffset()==4 && s.number().equals("X42") && !s.hanging() && s.poleOffset()==32 && s.rust()==2 && s.radius()==65 && s.pitch()!=0 && s.roll()!=0 && s.x()!=0 && s.y()!=0 && s.z()!=0 && s.yaw()!=0;
    }
    private static void press(Minecraft mc,String label){
        mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button)
            .map(w->(net.minecraft.client.gui.components.Button)w).filter(b->b.getMessage().getString().equals(label))
            .findFirst().orElseThrow().onPress();
    }
}
