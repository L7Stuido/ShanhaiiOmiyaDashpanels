package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.pantograph.*;
import com.shanhaii.omiyadashpanels.pantograph.client.PantographPositionScreen;
import com.george_vi.electroenergetics.content.railway_electrification.pantograph.*;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class PantographPreview {
    static final BlockPos POS=new BlockPos(0,80,0),OTHER=POS.south();
    static int stage,ticks;static long started=System.nanoTime();static boolean capturing;
    static java.util.concurrent.CompletableFuture<Vec3[]> saved;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("pantographPreview"))return;
        var mc=Minecraft.getInstance();
        try{
            if(System.nanoTime()-started>180_000_000_000L)throw new AssertionError("timeout stage="+stage);
            if(capturing)return;
            if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
                stage=-1;mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);mc.options.renderDistance().set(4);mc.options.fov().set(50);mc.resizeDisplay();mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
            }else if(stage==-1&&mc.getOverlay()==null){
                stage=1;mc.createWorldOpenFlows().createFreshLevel("pantograph-"+System.currentTimeMillis(),new LevelSettings("Pantograph fixture",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(123,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==1&&mc.level!=null&&mc.player!=null&&mc.getSingleplayerServer()!=null){
                stage=2;ticks=0;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{
                    var level=server.overworld();for(int x=-4;x<8;x++)for(int z=-7;z<7;z++)level.setBlockAndUpdate(new BlockPos(x,79,z),Blocks.SMOOTH_STONE.defaultBlockState());
                    level.setBlockAndUpdate(POS,PantographSmoke.block().defaultBlockState().setValue(PantographBlock.FACING,Direction.NORTH));
                    level.setBlockAndUpdate(OTHER,PantographSmoke.block().defaultBlockState().setValue(PantographBlock.FACING,Direction.SOUTH));
                    level.setBlockAndUpdate(POS.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
                    var p=server.getPlayerList().getPlayer(id);p.teleportTo(3.2,80,-3.2);p.setItemInHand(InteractionHand.MAIN_HAND,BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:wrench")).getDefaultInstance());level.setDayTime(6000);
                });
            }else if(stage==2&&++ticks>65&&mc.level.getBlockEntity(POS) instanceof PantographBlockEntity){
                check(PantographOffsets.partner(mc.level.getBlockEntity(POS))==mc.level.getBlockEntity(OTHER),"native double formation on client");
                aim(POS);shiftUse(POS);stage=3;ticks=0;
            }else if(stage==3&&mc.screen instanceof PantographPositionScreen s&&++ticks>20){
                check(BpEditorPreview.frame()!=null,"visual drag handles are projected");capture("pantograph-before.png");
                BpEditorPreview.drag(0,.5);BpEditorPreview.drag(1,.25);
                check(s.translation().distanceTo(new Vec3(.5,.25,0))<1e-6,"mouse axes change translation");
                check(PantographPositionScreen.preview(mc.level.getBlockEntity(OTHER)).equals(s.translation()),"other half shares immediate preview");
                stage=4;ticks=0;
            }else if(stage==4&&++ticks>20&&mc.screen instanceof PantographPositionScreen s){
                saved=mc.getSingleplayerServer().submit(()->new Vec3[]{PantographOffsets.offset(mc.getSingleplayerServer().overworld().getBlockEntity(POS)),PantographOffsets.offset(mc.getSingleplayerServer().overworld().getBlockEntity(OTHER))});
                capture("pantograph-dragged.png");stage=5;ticks=0;
            }else if(stage==5&&saved.isDone()&&mc.screen instanceof PantographPositionScreen s){
                check(saved.join()[0].equals(new Vec3(.5,.25,0))&&saved.join()[1].equals(saved.join()[0]),"server saves identical pair offsets");
                s.setTranslation(0,2);s.onClose();stage=6;ticks=0;
            }else if(stage==6&&++ticks>20){
                aim(POS);mc.gameRenderer.pick(1);
                check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(POS),"displaced base is picked outside anchor voxel");
                shiftUse(POS);stage=7;ticks=0;
            }else if(stage==7&&mc.screen instanceof PantographPositionScreen s&&++ticks>15){
                check(s.translation().x==2,"native wrench reopens editor on displaced base");s.setTranslation(2,9);check(s.translation().z==3,"three block limit");capture("pantograph-reopened.png");
                for(int i=0;i<3;i++)s.setTranslation(i,0);s.onClose();stage=8;ticks=0;
            }else if(stage==8&&++ticks>20){
                saved=mc.getSingleplayerServer().submit(()->new Vec3[]{PantographOffsets.offset(mc.getSingleplayerServer().overworld().getBlockEntity(POS)),PantographOffsets.offset(mc.getSingleplayerServer().overworld().getBlockEntity(OTHER))});stage=9;
            }else if(stage==9&&saved.isDone()){
                check(saved.join()[0].equals(Vec3.ZERO)&&saved.join()[1].equals(Vec3.ZERO),"reset synchronizes both halves");System.out.println("PANTOGRAPH_PREVIEW_PASS native_wrench drag pair_preview pair_packets moved_picking reset");stage=10;mc.stop();
            }
        }catch(Throwable e){System.out.println("PANTOGRAPH_PREVIEW_FAIL stage="+stage);e.printStackTrace();stage=99;mc.stop();}
    }
    static void aim(BlockPos pos){var mc=Minecraft.getInstance();var be=mc.level.getBlockEntity(pos);var d=be.getBlockState().getShape(mc.level,pos).bounds().getCenter().add(Vec3.atLowerCornerOf(pos)).subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
    static void shiftUse(BlockPos pos){var mc=Minecraft.getInstance();mc.player.setShiftKeyDown(true);mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(mc.player,net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new BlockHitResult(pos.getCenter(),Direction.UP,pos,false));}
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);System.out.println("PANTO_PREVIEW_CHECK "+s);}
    static void capture(String name){capturing=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->mc.execute(()->capturing=false));}
}
