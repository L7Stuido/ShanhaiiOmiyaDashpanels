package com.shanhaii.couplingsmoke;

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
    static final String worldName="yard-"+System.currentTimeMillis();
    static final BlockPos target=new BlockPos(0,80,0);
    static long begin=System.nanoTime();
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("waysideNight"))return;
        var mc=Minecraft.getInstance();
        if(System.nanoTime()-begin>240_000_000_000L && stage<10){System.out.println("WAYSIDE_TIMEOUT "+stage);mc.stop();return;}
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
                SignalRuntimeAccess.install(new SignalRuntimeAccess.Provider(){
                    public java.util.List<SignalRuntimeAccess.Source> sources(ServerLevel w,BlockPos pos){return java.util.List.of(new SignalRuntimeAccess.Source("trial7","候选调车",java.util.List.of()));}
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
            stage++;
            var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            server.execute(()->{
                var player=server.getPlayerList().getPlayer(id);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:wrench")).getDefaultInstance());
                player.connection.teleport(-1.5,81,-2.5,-33,24);
            });
        }else if(stage==5 && mc.player!=null && mc.player.getZ()>-3 &&
                jp.omiyalab.omiyasignals.network.WaysidePackets.wrench(mc.player.getMainHandItem())){
            stage++;ticks=0;mc.options.guiScale().set(1);mc.resizeDisplay();
            mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(target.getCenter(),Direction.NORTH,target,false));
        }else if(stage==6 && mc.screen instanceof jp.omiyalab.omiyasignals.client.SignalEditor){
            if(++ticks<15)return;
            try {
                if(ticks<=17){ModuleGizmoPreview.dragTranslation(ticks-15,.2);return;}
                if(ticks==18){press(mc,"工具：三轴移动");return;}
                if(ticks<24)return;
                if(ticks==24){ModuleGizmoPreview.dragRotation(1,17);press(mc,"下个来源");return;}
                if(ticks<45)return;
                var field=mc.screen.getClass().getDeclaredField("sampledPower");field.setAccessible(true);
                if(field.getInt(mc.screen)!=6)throw new AssertionError("candidate code "+field.getInt(mc.screen));
            } catch(Exception e){throw new RuntimeException(e);}
            press(mc,"安装：立杆");
            mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.EditBox)
                    .map(w->(net.minecraft.client.gui.components.EditBox)w).findFirst().orElseThrow().setValue("X42");
            press(mc,"E 灯列中继");
            press(mc,"保存");
            stage++;
        }else if(stage==7 && mc.level.getBlockEntity(target) instanceof OmiyaSignalBlockEntity be && be.settings().head().equals("f")){
            if(!valid(be))throw new AssertionError("editing appearance lost binding");
            stage++;
            mc.level.disconnect();mc.disconnect();
            mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
        }else if(stage==8 && mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen && mc.getOverlay()==null){
            stage++;
            mc.createWorldOpenFlows().openWorld(worldName,()->{throw new AssertionError("world reopen cancelled");});
        }else if(stage==9 && mc.level!=null && mc.level.getBlockEntity(target) instanceof OmiyaSignalBlockEntity be){
            if(!be.settings().head().equals("f") || !valid(be))return;
            System.out.println("WAYSIDE_WRENCH_SAVE_REJOIN_OK");
            stage++;mc.stop();
        }
    }
    private static boolean valid(OmiyaSignalBlockEntity be){
        var s=be.settings();
        return s.source().equals("trial7") && s.number().equals("X42") && s.hanging() && s.x()!=0 && s.y()!=0 && s.z()!=0 && s.yaw()!=0;
    }
    private static void press(Minecraft mc,String label){
        mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button)
            .map(w->(net.minecraft.client.gui.components.Button)w).filter(b->b.getMessage().getString().equals(label))
            .findFirst().orElseThrow().onPress();
    }
}
