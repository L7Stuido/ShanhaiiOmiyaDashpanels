package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity.EndpointReference;
import cn.wanggong.railbrakes.client.BpConnectorScreen;
import cn.wanggong.railbrakes.registry.ModItems;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class BpEditorPreview {
    static final BlockPos POS=new BlockPos(0,80,0), OTHER=new BlockPos(3,80,0);
    static int stage,ticks;static long started=System.nanoTime();
    static java.util.concurrent.CompletableFuture<Vec3> saved;
    static boolean capturing;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("bpEditorPreview"))return;
        var mc=Minecraft.getInstance();
        try {
            if(System.nanoTime()-started>180_000_000_000L)throw new AssertionError("timeout stage="+stage);
            if(capturing)return;
            if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
                stage=-1;mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);mc.options.renderDistance().set(4);mc.options.fov().set(50);mc.resizeDisplay();
                mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
            }else if(stage==-1&&mc.getOverlay()==null){
                stage=1;
                mc.createWorldOpenFlows().createFreshLevel("bp-editor-"+System.currentTimeMillis(),new LevelSettings("BP editor fixture",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(123,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==1&&mc.level!=null&&mc.player!=null&&mc.getSingleplayerServer()!=null){
                stage=2;ticks=0;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var level=server.overworld();
                    for(int x=-4;x<8;x++)for(int z=-7;z<7;z++)level.setBlockAndUpdate(new BlockPos(x,79,z),Blocks.SMOOTH_STONE.defaultBlockState());
                    var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:full_copycat_bp_connector"));
                    level.setBlockAndUpdate(POS,block.defaultBlockState().setValue(BpConnectorBlock.OPEN,true));
                    level.setBlockAndUpdate(OTHER,block.defaultBlockState().setValue(BpConnectorBlock.OPEN,true));
                    var a=(BpConnectorBlockEntity)level.getBlockEntity(POS);var b=(BpConnectorBlockEntity)level.getBlockEntity(OTHER);a.onLoad();b.onLoad();
                    var ar=a.endpointReference();var br=b.endpointReference();
                    a.setLink(Direction.NORTH,new EndpointReference(br.pos(),br.subLevelId(),10,false,true));
                    b.setLink(Direction.NORTH,new EndpointReference(ar.pos(),ar.subLevelId(),10,false,true));
                    var player=server.getPlayerList().getPlayer(id);player.teleportTo(4,80,-5);level.setDayTime(6000);
                });
            }else if(stage==2&&++ticks>60&&mc.level.getBlockEntity(POS) instanceof BpConnectorBlockEntity){
                look();var id=mc.player.getUUID();mc.getSingleplayerServer().execute(()->{
                    var server=mc.getSingleplayerServer();var level=server.overworld();
                    ((BpConnectorBlock)level.getBlockState(POS).getBlock()).openPositionMenu(level,POS,server.getPlayerList().getPlayer(id));
                });stage=3;ticks=0;
            }else if(stage==3&&mc.screen instanceof BpConnectorScreen s&&++ticks>20){
                check(frame()!=null,"projected translation handles");
                var blocked=new ScreenEvent.MouseButtonPressed.Pre(s,20,s.height/2.,0);ModuleTransformGizmo.mousePressed(blocked);check(!blocked.isCanceled(),"form retains mouse input");
                capture("bp-editor-before.png");drag(0,.5);drag(1,.25);
                check(s.translation().distanceTo(new Vec3(.5,.25,0))<1e-6,"actual mouse-axis drag updates draft");
                check(s.target().positionOffset().equals(s.translation()),"model uses live drag preview");
                stage=4;ticks=0;
            }else if(stage==4&&++ticks>20&&mc.screen instanceof BpConnectorScreen s){
                saved=mc.getSingleplayerServer().submit(()->((BpConnectorBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS)).positionOffset());
                capture("bp-editor-dragged.png");stage=5;ticks=0;
            }else if(stage==5&&saved.isDone()&&mc.screen instanceof BpConnectorScreen s){
                check(saved.join().distanceTo(new Vec3(.5,.25,0))<1e-6,"server received drag packets");
                s.setTranslation(2,9);check(s.translation().z==3,"client clamps at three blocks");stage=6;ticks=0;
            }else if(stage==6&&++ticks>20&&mc.screen instanceof BpConnectorScreen s){
                saved=mc.getSingleplayerServer().submit(()->((BpConnectorBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS)).positionOffset());
                capture("bp-editor-three-blocks.png");stage=7;
            }else if(stage==7&&saved.isDone()&&mc.screen instanceof BpConnectorScreen s){
                check(saved.join().z==3,"server persists three-block offset");
                for(int i=0;i<3;i++)s.setTranslation(i,0);s.onClose();stage=8;ticks=0;
            }else if(stage==8&&++ticks>25){
                look();mc.mouseHandler.releaseMouse();capture("hidden-hose-empty.png");held(InteractionHand.MAIN_HAND);stage=9;ticks=0;
            }else if(stage==9&&++ticks>25){
                capture("hidden-hose-main-hand.png");held(InteractionHand.OFF_HAND);stage=10;ticks=0;
            }else if(stage==10&&++ticks>25){
                capture("hidden-hose-off-hand.png");held(null);stage=11;ticks=0;
            }else if(stage==11&&++ticks>25){
                capture("hidden-hose-cleared.png");System.out.println("BP_EDITOR_PREVIEW_VERIFIED drag_packets range client_preview main_off_hand");stage=12;ticks=0;
            }else if(stage==12&&++ticks>10)mc.stop();
        }catch(Throwable e){System.out.println("BP_EDITOR_PREVIEW_FAILED stage="+stage);e.printStackTrace();mc.stop();}
    }
    static void held(InteractionHand hand){
        var mc=Minecraft.getInstance();var id=mc.player.getUUID();mc.getSingleplayerServer().execute(()->{
            var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
            p.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);p.setItemInHand(InteractionHand.OFF_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            if(hand!=null)p.setItemInHand(hand,ModItems.HIDDEN_BRAKE_PIPE.get().getDefaultInstance());
        });
    }
    static void look(){var mc=Minecraft.getInstance();Vec3 d=new Vec3(1.5,80.5,.5).subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
    static Object frame()throws Exception{var f=ModuleTransformGizmo.class.getDeclaredField("frame");f.setAccessible(true);return f.get(null);}
    static Object get(Object o,String name)throws Exception{var m=o.getClass().getDeclaredMethod(name);m.setAccessible(true);return m.invoke(o);}
    static Object project(Object f,Vec3 p)throws Exception{for(var m:ModuleTransformGizmo.class.getDeclaredMethods())if(m.getName().equals("project")){m.setAccessible(true);return m.invoke(null,p,get(f,"clip"),get(f,"width"),get(f,"height"));}throw new AssertionError();}
    static void drag(int axis,double amount)throws Exception{
        var f=frame();Vec3 o=(Vec3)get(f,"origin"),d=((Vec3[])get(f,"axes"))[axis];
        var a=project(f,o.add(d.scale(.32)));var b=project(f,o.add(d.scale(.32+amount)));
        double x=(double)get(a,"x"),y=(double)get(a,"y"),tx=(double)get(b,"x"),ty=(double)get(b,"y");var screen=Minecraft.getInstance().screen;
        var press=new ScreenEvent.MouseButtonPressed.Pre(screen,x,y,0);ModuleTransformGizmo.mousePressed(press);check(press.isCanceled(),"handle picked "+axis);
        ModuleTransformGizmo.mouseDragged(new ScreenEvent.MouseDragged.Pre(screen,tx,ty,0,tx-x,ty-y));
        ModuleTransformGizmo.mouseReleased(new ScreenEvent.MouseButtonReleased.Pre(screen,tx,ty,0));
    }
    static void capture(String name){capturing=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->{System.out.println("BP_CAPTURE "+m.getString());mc.execute(()->capturing=false);});}
    static void check(boolean value,String name){if(!value)throw new AssertionError(name);System.out.println("BP_CHECK "+name);}
}
