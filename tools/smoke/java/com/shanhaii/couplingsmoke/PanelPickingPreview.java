package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.PanelPicking;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import dev.ryanhcode.sable.companion.SableCompanion;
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
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Regression uses actual Sable plot rays and the renderer's native selected-module/white-outline state. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public class PanelPickingPreview {
    static int stage,ticks;static long started=System.nanoTime();static volatile BlockPos lower,upper;static boolean capture;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("panelPickingPreview"))return;
        var mc=Minecraft.getInstance();
        try{
            if(System.nanoTime()-started>180_000_000_000L)throw new AssertionError("timeout stage "+stage);
            if(capture)return;
            if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
                stage=1;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(4);mc.options.guiScale().set(2);mc.resizeDisplay();
                mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
                mc.createWorldOpenFlows().createFreshLevel("panel-picking-"+System.currentTimeMillis(),new LevelSettings("Panel picking",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(123,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==1&&mc.level!=null&&mc.player!=null&&mc.getSingleplayerServer()!=null){
                stage=2;ticks=0;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var level=server.overworld();for(int x=-5;x<8;x++)for(int z=-5;z<8;z++)level.setBlockAndUpdate(new BlockPos(x,79,z),Blocks.STONE.defaultBlockState());
                    var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                    var pose=new dev.ryanhcode.sable.companion.math.Pose3d();pose.position().set(0,80,0);
                    var body=(dev.ryanhcode.sable.sublevel.ServerSubLevel)container.allocateSubLevel(java.util.UUID.randomUUID(),32,0,pose);
                    body.getPlot().newEmptyChunk(body.getPlot().getCenterChunk());var world=body.getPlot().getEmbeddedLevelAccessor();
                    for(int x=0;x<4;x++)for(int z=0;z<4;z++)world.setBlock(new BlockPos(x,0,z),Blocks.STONE.defaultBlockState(),3);
                    var state=PanelBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,Direction.NORTH);
                    world.setBlock(new BlockPos(1,1,1),state,3);world.setBlock(new BlockPos(1,2,1),state,3);
                    var a=(AbstractPanelBlockEntity)world.getBlockEntity(new BlockPos(1,1,1));var b=(AbstractPanelBlockEntity)world.getBlockEntity(new BlockPos(1,2,1));a.init();b.init();
                    CouplingSmoke.module(a,ReverserModules.MR_INDICATOR.get(),"lower_meter",6).setPos(6,4);
                    CouplingSmoke.module(b,ReverserModules.MR_INDICATOR.get(),"upper_meter",6).setPos(6,4);
                    ((PanelTransformAccess)b).panelTransform(new PanelTransform(new Vec3(2,0,0),Vec3.ZERO,new Vec3(.5,.5,.5)));
                    a.blockChanged();b.blockChanged();body.updateLastPose();lower=a.getBlockPos();upper=b.getBlockPos();
                    container.physicsSystem().getPipeline().addConstraint(body,null,new dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration(
                            new org.joml.Vector3d(lower.getX()+.5,lower.getY()+.5,lower.getZ()+.5),new org.joml.Vector3d(1.5,81.5,1.5),new org.joml.Quaterniond()));
                    var player=server.getPlayerList().getPlayer(id);player.teleportTo(1.5,84,1.5);player.getAbilities().flying=true;player.onUpdateAbilities();level.setDayTime(6000);
                });
            }else if(stage==2&&++ticks>70&&panel(lower)!=null&&panel(upper)!=null){
                aim(panel(lower),"lower_meter");stage=3;ticks=0;
            }else if(stage==3&&++ticks>15){
                var a=panel(lower);var eye=SableCompanion.INSTANCE.getEyePositionInterpolated(mc.player,1);var end=eye.add(mc.player.getViewVector(1).scale(mc.player.blockInteractionRange()));
                var nativeHit=mc.level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
                check(nativeHit.getBlockPos().equals(upper),"fixture reproduces stale upper anchor blocking ordinary ray");
                var filtered=PanelPicking.clipOccluders(mc.player,eye,end);
                check(!filtered.getBlockPos().equals(upper)&&!filtered.getBlockPos().equals(lower),"Sable reconstructed ray skips all panel anchors");
                check(!PanelPicking.ignoresPanelAnchors(),"occluder scope is restored");
                mc.gameRenderer.pick(1);
                check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(lower),"game renderer selects lower visible panel");
                check(a.getSelectedModule(mc.player).equals("lower_meter"),"native white outline selects exposed lower instrument");
                screenshot("panel-old-position-cleared.png");stage=4;ticks=0;
            }else if(stage==4&&++ticks>10){aim(panel(upper),"upper_meter");stage=5;ticks=0;
            }else if(stage==5&&++ticks>15){
                check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(upper),"moved panel remains selectable at rendered position");
                check(panel(upper).getSelectedModule(mc.player).equals("upper_meter"),"moved instrument white outline remains active");
                screenshot("panel-new-position-selected.png");stage=6;ticks=0;
            }else if(stage==6&&++ticks>10){auditEmptyPanelDirections();System.out.println("PANEL_PICKING_PREVIEW_PASS stale_anchor lower_white_outline moved_white_outline");stage=7;}
            else if(stage==7&&Interaction196Preview.tick()){
                if(Boolean.getBoolean("sableInteractionPreview"))mc.stop();else stage=8;
            }
            else if(stage==8&&Hose197Preview.tick()){stage=9;}
            else if(stage==9&&Electronic197Preview.tick()){stage=10;mc.stop();}
        }catch(Throwable e){System.out.println("PANEL_PICKING_PREVIEW_FAIL stage="+stage);e.printStackTrace();stage=99;mc.stop();}
    }
    static AbstractPanelBlockEntity panel(BlockPos pos){return pos==null?null:(AbstractPanelBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(Minecraft.getInstance().level,pos);}
    static void aim(AbstractPanelBlockEntity panel,String name){
        var mc=Minecraft.getInstance();var module=panel.getModule(name);
        Vec3 target=PanelGeometry.point(PanelGeometry.shape(module),module.getVoxelShape().bounds().getCenter()).add(Vec3.atLowerCornerOf(panel.getBlockPos()));
        var body=SableCompanion.INSTANCE.getContainingClient(panel);if(body!=null)target=body.renderPose(1).transformPosition(target);
        var d=target.subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);System.out.println("PANEL_PICK_CHECK "+msg);}
    /** Diagnostic only: exercise the actual picker and native placement gate on empty, untransformed panels. */
    static void auditEmptyPanelDirections() {
        var mc=Minecraft.getInstance();
        var pos=new BlockPos(2,87,2);
        for(var facing:Direction.Plane.HORIZONTAL) {
            mc.level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
            mc.level.setBlock(pos,PanelBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,facing),3);
            var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(pos);
            if(panel==null)throw new AssertionError("empty panel missing");
            panel.clearModules();
            ((PanelTransformAccess)panel).panelTransform(PanelTransform.IDENTITY);
            PanelModulesHitHandler.getNear().clear();
            for(double x:new double[]{.2,.5,.8})for(double z:new double[]{.4,.6,.8}) {
                Vec3 target=PanelGeometry.point(PanelGeometry.facing(panel),new Vec3(x,.75,z)).add(Vec3.atLowerCornerOf(pos));
                mc.player.setPos(target.x,target.y+2-mc.player.getEyeHeight(),target.z);
                mc.player.setXRot(90);mc.player.setYRot(0);
                PanelModulesHitHandler.tick(panel);
                mc.gameRenderer.pick(1);
                boolean valid=false;String details=String.valueOf(mc.hitResult);
                if(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(pos)) {
                    Vec3 local=new Vec3(com.mojang.math.Axis.YP.rotationDegrees(facing.toYRot()).transform(hit.getLocation().subtract(pos.getBottomCenter()).toVector3f()));
                    valid=panel.canPlaceModuleOnSurface(local,hit.getDirection());
                    details="face="+hit.getDirection()+" hit="+hit.getLocation()+" local="+local;
                }
                System.out.println("EMPTY_PANEL_AUDIT facing="+facing+" x="+x+" z="+z+" valid="+valid+" "+details);
                check(valid,"empty panel placement gate "+facing+" "+x+" "+z);
            }
        }
    }
    static void screenshot(String name){capture=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->mc.execute(()->capture=false));}
}
