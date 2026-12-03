package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.CableLengthEditor;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.panel.*;
import moth.boxxed.panels.index.*;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Real Sable BER/shadow rendering, screen dragging and client -> server persistence. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class CableWorldPreview {
    static int stage,ticks;static long started=System.nanoTime();static volatile BlockPos aPos,bPos;
    static boolean capture;static ModuleConfigScreen screen;static double requested;
    static java.util.concurrent.CompletableFuture<Boolean> saved;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("cableWorldPreview"))return;
        var mc=Minecraft.getInstance();
        try{
            if(System.nanoTime()-started>200_000_000_000L)throw new AssertionError("timeout stage "+stage);
            if(capture)return;
            if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
                stage=1;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(4);mc.options.guiScale().set(2);mc.options.fov().set(55);mc.resizeDisplay();
                mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
                mc.createWorldOpenFlows().createFreshLevel("cable-"+System.currentTimeMillis(),new LevelSettings("Cable fixture",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(123,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==1&&mc.level!=null&&mc.player!=null&&mc.getSingleplayerServer()!=null){
                stage=2;ticks=0;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var level=server.overworld();for(int x=-7;x<9;x++)for(int z=-7;z<9;z++)level.setBlockAndUpdate(new BlockPos(x,79,z),Blocks.SMOOTH_STONE.defaultBlockState());
                    if(Boolean.getBoolean("cableWorldFixed")){
                        aPos=new BlockPos(0,82,0);bPos=new BlockPos(2,82,0);
                        for(int x=0;x<3;x++)level.setBlockAndUpdate(new BlockPos(x,82,2),Blocks.SMOOTH_STONE.defaultBlockState());
                        for(int x:new int[]{0,2})level.setBlockAndUpdate(new BlockPos(x,82,1),Blocks.SMOOTH_STONE.defaultBlockState());
                        var state=PanelBlocks.WALL_CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,Direction.NORTH);
                        level.setBlockAndUpdate(aPos,state);level.setBlockAndUpdate(bPos,state);
                        var a=(AbstractPanelBlockEntity)level.getBlockEntity(aPos);var b=(AbstractPanelBlockEntity)level.getBlockEntity(bPos);a.init();b.init();
                        var aa=CouplingSmoke.module(a,ReverserModules.DUAL_COUPLING_SOCKET.get(),"a",3);aa.setPos(3,4);
                        var bb=CouplingSmoke.module(b,ReverserModules.DUAL_COUPLING_SOCKET.get(),"b",3);bb.setPos(3,4);
                        aa.tick(level,aPos,state);bb.tick(level,bPos,state);CouplingPanels.observe(a);CouplingPanels.observe(b);
                        CouplingNetworkSavedData.disconnect(level,aa.port(0).reference());CouplingNetworkSavedData.disconnect(level,bb.port(0).reference());
                        check(CouplingNetworkSavedData.connect(level,aa.port(0).reference(),bb.port(1).reference()),"first static cable");
                        check(CouplingNetworkSavedData.connect(level,aa.port(1).reference(),bb.port(0).reference()),"second static cable");
                        a.blockChanged();b.blockChanged();
                        var player=server.getPlayerList().getPlayer(id);player.teleportTo(1.5,81,-3);player.getAbilities().flying=true;player.onUpdateAbilities();
                        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(PanelItems.WRENCH.get()));
                        level.setDayTime(3000);level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);return;
                    }
                    var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                    var pose=new dev.ryanhcode.sable.companion.math.Pose3d();pose.position().set(0,81,0);pose.orientation().rotateY(.25);
                    var body=(dev.ryanhcode.sable.sublevel.ServerSubLevel)container.allocateSubLevel(java.util.UUID.randomUUID(),32,0,pose);
                    body.getPlot().newEmptyChunk(body.getPlot().getCenterChunk());var world=body.getPlot().getEmbeddedLevelAccessor();
                    for(int x=0;x<3;x++)world.setBlock(new BlockPos(x,1,2),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                    for(int x:new int[]{0,2})world.setBlock(new BlockPos(x,1,1),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                    var state=PanelBlocks.WALL_CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,Direction.NORTH);
                    world.setBlock(new BlockPos(0,1,0),state,3);world.setBlock(new BlockPos(2,1,0),state,3);
                    var a=(AbstractPanelBlockEntity)world.getBlockEntity(new BlockPos(0,1,0));var b=(AbstractPanelBlockEntity)world.getBlockEntity(new BlockPos(2,1,0));a.init();b.init();
                    var aa=CouplingSmoke.module(a,ReverserModules.DUAL_COUPLING_SOCKET.get(),"a",3);aa.setPos(3,4);
                    var bb=CouplingSmoke.module(b,ReverserModules.DUAL_COUPLING_SOCKET.get(),"b",3);bb.setPos(3,4);
                    aa.tick(level,a.getBlockPos(),state);bb.tick(level,b.getBlockPos(),state);
                    CouplingPanels.observe(a);CouplingPanels.observe(b);
                    CouplingNetworkSavedData.disconnect(level,aa.port(0).reference());CouplingNetworkSavedData.disconnect(level,bb.port(0).reference());
                    check(CouplingNetworkSavedData.connect(level,aa.port(0).reference(),bb.port(1).reference()),"first cable");
                    check(CouplingNetworkSavedData.connect(level,aa.port(1).reference(),bb.port(0).reference()),"second cable");
                    a.blockChanged();b.blockChanged();body.updateLastPose();aPos=a.getBlockPos();bPos=b.getBlockPos();
                    container.physicsSystem().getPipeline().addConstraint(body,null,new dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration(
                            new org.joml.Vector3d(aPos.getX(),aPos.getY(),aPos.getZ()),body.logicalPose().transformPosition(new org.joml.Vector3d(aPos.getX(),aPos.getY(),aPos.getZ())),new org.joml.Quaterniond(pose.orientation())));
                    var player=server.getPlayerList().getPlayer(id);player.teleportTo(1,80.5,-3);player.getAbilities().flying=true;player.onUpdateAbilities();
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(PanelItems.WRENCH.get()));
                    level.setDayTime(3000);level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                });
            }else if(stage==2&&++ticks>90&&socket(aPos,"a")!=null&&socket(bPos,"b")!=null){
                aim();mc.options.hideGui=true;stage=3;ticks=0;
            }else if(stage==3&&++ticks>30){
                screenshot("cable-world-shadows.png");stage=4;ticks=0;
            }else if(stage==4&&++ticks>10){
                mc.options.hideGui=false;screen=new ModuleConfigScreen(socket(aPos,"a"),aPos);mc.setScreen(screen);
                check(editor().sliders().size()==2,"dual socket has independent sliders");
                var free=new CouplingSocketModule(0,0);free.setParentBE(socket(aPos,"a").parentBlockEntity);
                check(new CableLengthEditor(free).sliders().isEmpty(),"unconnected socket has no slider");
                var jumper=new DualCouplingSocketModule(0,0);jumper.setParentBE(free.parentBlockEntity);
                jumper.setLinkFromNetwork(0,jumper.port(1).reference());jumper.setLinkFromNetwork(1,jumper.port(0).reference());
                check(new CableLengthEditor(jumper).sliders().size()==1,"self jumper has one slider");stage=5;ticks=0;
            }else if(stage==5&&++ticks>20){
                var s=editor().sliders().getFirst();double x=s.getX()+4+(s.getWidth()-8)*.6,y=s.getY()+10;
                screen.mouseClicked(s.getX()+6,y,0);screen.mouseDragged(x,y,0,x-s.getX()-6,0);screen.mouseReleased(x,y,0);
                requested=s.slack();check(Math.abs(requested-1.8)<.04,"mouse drag changes slack");
                check(CableLengthEditor.preview(socket(bPos,"b").port(1),socket(aPos,"a").port(0),-1)==requested,"preview works from either UUID ordering");
                stage=6;ticks=0;
            }else if(stage==6&&++ticks>30){screenshot("cable-length-slider.png");stage=7;ticks=0;
            }else if(stage==7&&++ticks>5){
                screen.onClose();stage=8;ticks=0;
            }else if(stage==8&&++ticks>30){
                saved=mc.getSingleplayerServer().submit(()->{
                    var level=mc.getSingleplayerServer().overworld();
                    var a=(CouplingSocketModule)((AbstractPanelBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,aPos)).getModule("a");
                    var b=(CouplingSocketModule)((AbstractPanelBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,bPos)).getModule("b");
                    return a.cableSlack(0)==requested&&b.cableSlack(1)==requested&&a.cableSlack(1)==-1;
                });stage=9;ticks=0;
            }else if(stage==9&&saved.isDone()){
                check(saved.join(),"packet saved to both ends on server and left other wire unchanged");
                screen=new ModuleConfigScreen(socket(bPos,"b"),bPos);mc.setScreen(screen);
                check(editor().sliders().get(1).slack()==requested,"other endpoint editor reopens saved length");
                mc.options.guiScale().set(4);mc.resizeDisplay();stage=10;ticks=0;
            }else if(stage==10&&++ticks>20){
                var s=editor().sliders().get(1);check(s.getY()+s.getHeight()<=screen.height,"sliders fit compact GUI");
                screenshot("cable-length-compact.png");stage=11;ticks=0;
            }else if(stage==11&&++ticks>10){
                screen.onClose();mc.options.hideGui=true;stage=12;ticks=0;
            }else if(stage==12&&++ticks>20){screenshot("cable-adjusted-shadows.png");stage=13;ticks=0;
            }else if(stage==13&&++ticks>10){
                mc.options.fov().set(75);var id=mc.player.getUUID();mc.getSingleplayerServer().execute(()->mc.getSingleplayerServer().getPlayerList().getPlayer(id).teleportTo(4.5,84,-4));stage=14;ticks=0;
            }else if(stage==14&&++ticks>15){
                var d=new net.minecraft.world.phys.Vec3(2,79,0).subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));stage=15;ticks=0;
            }else if(stage==15&&++ticks>20){screenshot("cable-shadow-overview.png");stage=16;ticks=0;
            }else if(stage==16&&++ticks>10){System.out.println("CABLE_WORLD_PREVIEW_PASS dual drag preview packet reciprocal reopen compact");stage=17;mc.stop();}
        }catch(Throwable e){System.out.println("CABLE_WORLD_PREVIEW_FAIL stage="+stage);e.printStackTrace();stage=99;mc.stop();}
    }
    static CableLengthEditor editor(){return ((CableLengthEditor.Host)screen).sorr$cableEditor();}
    static CouplingSocketModule socket(BlockPos pos,String name){
        if(pos==null)return null;var panel=com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(Minecraft.getInstance().level,pos);
        return panel instanceof AbstractPanelBlockEntity p?(CouplingSocketModule)p.getModule(name):null;
    }
    static void aim(){var mc=Minecraft.getInstance();var target=socket(aPos,"a").port(0).worldPoint().add(socket(bPos,"b").port(1).worldPoint()).scale(.5).add(0,-.35,0);var d=target.subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);System.out.println("CABLE_WORLD_CHECK "+msg);}
    static void screenshot(String name){capture=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->mc.execute(()->capture=false));}
}
