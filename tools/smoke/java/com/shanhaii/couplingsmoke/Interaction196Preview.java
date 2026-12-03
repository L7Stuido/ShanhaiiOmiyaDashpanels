package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.block.*;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import moth.boxxed.panels.api.panel.*;
import moth.boxxed.panels.index.PanelBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.InputEvent;

/** Actual placement and BP use packets against an integrated server, beyond geometric predicates. */
public final class Interaction196Preview {
    static int stage,ticks,index;static volatile boolean setup;static volatile BlockPos bodyBp,bodyAirA,bodyAirB;
    static final BlockPos POS=new BlockPos(3,90,3),BP=new BlockPos(3,93,3);
    static final Direction[] DIRECTIONS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    static boolean tick(){
        var mc=Minecraft.getInstance();var server=mc.getSingleplayerServer();
        if(stage==0){
            stage=1;ticks=0;setup=false;
            server.execute(()->{
                var level=server.overworld();level.removeBlock(POS,false);
                level.setBlockAndUpdate(POS,PanelBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,DIRECTIONS[index]));
                var panel=(AbstractPanelBlockEntity)level.getBlockEntity(POS);panel.init();panel.blockChanged();
                var p=server.getPlayerList().getPlayer(mc.player.getUUID());p.teleportTo(3.5,92,3.5);
                p.getAbilities().flying=true;p.onUpdateAbilities();
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(ReverserItems.MR_INDICATOR.get(),16));
                setup=true;
            });
        }else if(stage==1&&setup&&++ticks>20){
            var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
            var target=PanelGeometry.point(PanelGeometry.facing(panel),new Vec3(.5,.75,.6)).add(Vec3.atLowerCornerOf(POS));
            aim(target);stage=2;ticks=0;
        }else if(stage==2&&++ticks>10){
            var expectedPanel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
            aim(PanelGeometry.point(PanelGeometry.facing(expectedPanel),new Vec3(.5,.75,.6)).add(Vec3.atLowerCornerOf(POS)));
            mc.gameRenderer.pick(1);
            PanelPickingPreview.check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(POS),"placement packet target "+DIRECTIONS[index]+" eye="+mc.player.getEyePosition()+" hit="+mc.hitResult);
            var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
            var result=panel.onItemUse(mc.player.getMainHandItem(),panel.getBlockState(),mc.level,POS,mc.player,(BlockHitResult)mc.hitResult);
            PanelPickingPreview.check(result==ItemInteractionResult.SUCCESS,"native click sends placement "+DIRECTIONS[index]);
            stage=3;ticks=0;
        }else if(stage==3&&++ticks>15){
            PanelPickingPreview.check(!((AbstractPanelBlockEntity)mc.level.getBlockEntity(POS)).getModules().isEmpty(),"server acknowledges placed instrument "+DIRECTIONS[index]);
            var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
            aim(PanelGeometry.point(PanelGeometry.facing(panel),new Vec3(.8,.75,.6)).add(Vec3.atLowerCornerOf(POS)));stage=30;ticks=0;
        }else if(stage==30&&++ticks>10){
            mc.gameRenderer.pick(1);var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
            panel.setSelectedModule(mc.player,Vec3.ZERO,panel.getModules().keySet().iterator().next());
            PanelPickingPreview.check(panel.onItemUse(mc.player.getMainHandItem(),panel.getBlockState(),mc.level,POS,mc.player,(BlockHitResult)mc.hitResult)==ItemInteractionResult.SUCCESS,"placement bypasses stale module selection "+DIRECTIONS[index]);
            stage=31;ticks=0;
        }else if(stage==31&&++ticks>15){
            PanelPickingPreview.check(((AbstractPanelBlockEntity)mc.level.getBlockEntity(POS)).getModules().size()==2,"second instrument synchronized "+DIRECTIONS[index]);
            if(++index<4){stage=0;}else{stage=4;ticks=0;}
        }else if(stage==4){
            stage=5;ticks=0;setup=false;
            server.execute(()->{
                var level=server.overworld();
                level.setBlockAndUpdate(BP,cn.wanggong.railbrakes.registry.ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.NORTH));
                var c=(BpConnectorBlockEntity)level.getBlockEntity(BP);c.setPositionOffset(192,64,0);c.onLoad();
                var p=server.getPlayerList().getPlayer(mc.player.getUUID());p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                p.teleportTo(6.55,95,3.1);setup=true;
            });
        }else if(stage==5&&setup&&++ticks>20){aim(new Vec3(6.55,94.65,3.1));stage=6;ticks=0;}
        else if(stage==6&&++ticks>10){
            mc.gameRenderer.pick(1);
            PanelPickingPreview.check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(BP),"3-block displaced connector picked over air");
            var event=new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(event);
            PanelPickingPreview.check(event.isCanceled(),"custom connector use replaces vanilla out-of-cell packet");
            stage=7;ticks=0;
        }else if(stage==7&&++ticks>15){
            PanelPickingPreview.check(mc.level.getBlockState(BP).getValue(BpConnectorBlock.OPEN),"server toggles offset cock once and synchronizes client");
            stage=8;ticks=0;setup=false;
            server.execute(()->{
                var level=server.overworld();var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,PanelPickingPreview.lower);
                var plot=body.getPlot().getEmbeddedLevelAccessor();var local=new BlockPos(2,4,2);
                plot.setBlock(local,cn.wanggong.railbrakes.registry.ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.NORTH),3);
                var c=(BpConnectorBlockEntity)plot.getBlockEntity(local);c.setPositionOffset(192,64,0);bodyBp=c.getBlockPos();
                PanelPickingPreview.check(!cn.wanggong.railbrakes.PneumaticLinkManager.getBpConnectors(level).isEmpty(),
                        "Sable BP connector discovery without explicit onLoad");
                var eye=body.logicalPose().transformPosition(Vec3.atLowerCornerOf(bodyBp).add(3.55,3,0.1));
                server.getPlayerList().getPlayer(mc.player.getUUID()).teleportTo(eye.x,eye.y,eye.z);setup=true;
            });
        }else if(stage==8&&setup&&++ticks>25){
            var c=(BpConnectorBlockEntity)mc.level.getBlockEntity(bodyBp);var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(c);
            aim(body.renderPose(1).transformPosition(Vec3.atLowerCornerOf(bodyBp).add(3.55,1.65,.1)));stage=9;ticks=0;
        }else if(stage==9&&++ticks>10){
            mc.gameRenderer.pick(1);
            PanelPickingPreview.check(mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(bodyBp),"Sable displaced connector picked over air");
            var input=new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(input);
            PanelPickingPreview.check(input.isCanceled(),"Sable BP use sends the custom interaction packet selected="+cn.wanggong.railbrakes.client.BpConnectorPickingClient.selectedConnector);
            stage=10;ticks=0;
        }else if(stage==10&&++ticks>15){
            boolean opened=mc.level.getBlockState(bodyBp).getValue(BpConnectorBlock.OPEN);
            if(!opened){
                var singleplayerServer=mc.getSingleplayerServer();var playerId=mc.player.getUUID();var diagnostic=new java.util.concurrent.atomic.AtomicReference<String>();
                var done=new java.util.concurrent.CountDownLatch(1);
                singleplayerServer.execute(()->{
                    var serverPlayer=singleplayerServer.getPlayerList().getPlayer(playerId);var level=singleplayerServer.overworld();
                    var discovered=cn.wanggong.railbrakes.PneumaticLinkManager.getEndpoints(level);
                    var eye=serverPlayer.getEyePosition();var end=eye.add(serverPlayer.getLookAngle().scale(serverPlayer.blockInteractionRange()));
                    var obstacle=level.clip(new net.minecraft.world.level.ClipContext(eye,end,net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,serverPlayer));
                    var hit=cn.wanggong.railbrakes.BpConnectorPicking.nearest(level,eye,end,eye.distanceToSqr(end),c->{var containing=dev.ryanhcode.sable.Sable.HELPER.getContaining(c);return containing==null?null:containing.logicalPose();});
                    var routed=cn.wanggong.railbrakes.BpConnectorPicking.trackOccludedConnector(serverPlayer,eye,end,obstacle,c->{var containing=dev.ryanhcode.sable.Sable.HELPER.getContaining(c);return containing==null?null:containing.logicalPose();});
                    var result=cn.wanggong.railbrakes.BpConnectorInteractionEvents.use(serverPlayer,bodyBp,InteractionHand.MAIN_HAND);
                    var fixture=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,bodyBp);
                    var requestedEntity=level.getBlockEntity(bodyBp);
                    var registered=cn.wanggong.railbrakes.PneumaticLinkManager.getEndpoints(level).contains(requestedEntity);
                    var endpoints=cn.wanggong.railbrakes.PneumaticLinkManager.getBpConnectors(level).stream().map(c->{
                        var byEntity=dev.ryanhcode.sable.Sable.HELPER.getContaining(c);
                        var byPos=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,c.getBlockPos());
                        var pose=byEntity==null?null:byEntity.logicalPose();
                        return c.getBlockPos()+" removed="+c.isRemoved()+" beLevelSame="+(c.getLevel()==level)+" bodyEntity="+(byEntity==null?null:byEntity.getUniqueId())+" bodyPos="+(byPos==null?null:byPos.getUniqueId())+" clip="+cn.wanggong.railbrakes.BpConnectorPicking.clip(c,eye,end,pose);
                    }).toList();
                    diagnostic.set("serverEye="+eye+" look="+serverPlayer.getLookAngle()+" obstacle="+obstacle.getType()+"/"+obstacle.getBlockPos()+" nearest="+hit+" track="+routed+" direct="+result+" fixture="+(fixture==null?null:fixture.getUniqueId())+" requested="+bodyBp+" rootState="+level.getBlockState(bodyBp)+" entity="+requestedEntity+" entityRemoved="+(requestedEntity==null?null:requestedEntity.isRemoved())+" entityBody="+(requestedEntity==null?null:dev.ryanhcode.sable.Sable.HELPER.getContaining(requestedEntity))+" registered="+registered+" discovered="+discovered.stream().anyMatch(endpoint->endpoint==requestedEntity)+" endpoints="+endpoints);
                    done.countDown();
                });
                try {
                    if(!done.await(2,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("Sable server interaction diagnostic timed out");
                } catch(InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("interrupted while checking Sable server interaction",interrupted);
                }
                System.out.println("SABLE_BP_SERVER_DIAGNOSTIC "+diagnostic.get());
            }
            PanelPickingPreview.check(opened,"Sable offset valve packet synchronized");
            server.execute(()->server.getPlayerList().getPlayer(mc.player.getUUID()).setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(moth.boxxed.panels.index.PanelItems.WRENCH.get())));
            stage=11;ticks=0;
        }else if(stage==11&&++ticks>15){
            var connector=(BpConnectorBlockEntity)mc.level.getBlockEntity(bodyBp);
            var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(connector);
            aim(body.renderPose(1).transformPosition(Vec3.atLowerCornerOf(bodyBp).add(3.5,1.5,.5)));
            mc.gameRenderer.pick(1);NeoForge.EVENT_BUS.post(new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND));stage=12;ticks=0;
        }else if(stage==12&&++ticks>15){
            PanelPickingPreview.check(mc.player.containerMenu instanceof cn.wanggong.railbrakes.menu.BpConnectorMenu,"real wrench opens displaced Sable connector editor");
            if(mc.screen!=null)mc.screen.onClose();mc.player.closeContainer();
            stage=13;ticks=0;setup=false;
            var gameServer=mc.getSingleplayerServer();var playerId=mc.player.getUUID();
            gameServer.execute(()->{
                var level=gameServer.overworld();var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,bodyBp);
                var plot=body.getPlot().getEmbeddedLevelAccessor();
                var firstLocal=new BlockPos(2,4,6);var secondLocal=new BlockPos(2,4,10);
                var state=cn.wanggong.railbrakes.registry.ModBlocks.C_AIR_CI.get().defaultBlockState()
                        .setValue(PneumaticEndpointBlock.FACING,Direction.SOUTH);
                plot.setBlock(firstLocal,state,3);plot.setBlock(secondLocal,state,3);
                var first=(PneumaticEndpointBlockEntity)plot.getBlockEntity(firstLocal);
                var second=(PneumaticEndpointBlockEntity)plot.getBlockEntity(secondLocal);
                bodyAirA=first.getBlockPos();bodyAirB=second.getBlockPos();
                var player=gameServer.getPlayerList().getPlayer(playerId);
                player.closeContainer();player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(cn.wanggong.railbrakes.registry.ModItems.BRAKE_PIPE.get()));
                setup=true;
            });
        }else if(stage==13&&setup&&++ticks>25){
            var first=(PneumaticEndpointBlockEntity)mc.level.getBlockEntity(bodyAirA);
            var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(first);
            var target=body.renderPose(1).transformPosition(PneumaticEndpointBlock.cablePortPosition(first,
                    PneumaticEndpointBlock.getFront(first.getBlockState())));
            teleportPlayer(mc,target.x,target.y+2,target.z-3);aim(target);stage=14;ticks=0;
        }else if(stage==14&&++ticks>10){
            mc.gameRenderer.pick(1);
            PanelPickingPreview.check(cn.wanggong.railbrakes.client.BpConnectorPickingClient.selectedEndpoint!=null
                    &&cn.wanggong.railbrakes.client.BpConnectorPickingClient.selectedEndpoint.endpoint().getBlockPos().equals(bodyAirA),
                    "Sable brake-pipe fitting selected through client picker");
            var input=new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(input);PanelPickingPreview.check(input.isCanceled(),"Sable first brake-pipe click sends interaction packet");
            stage=15;ticks=0;
        }else if(stage==15&&++ticks>15){
            var second=(PneumaticEndpointBlockEntity)mc.level.getBlockEntity(bodyAirB);
            var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(second);
            var target=body.renderPose(1).transformPosition(PneumaticEndpointBlock.cablePortPosition(second,
                    PneumaticEndpointBlock.getFront(second.getBlockState())));
            teleportPlayer(mc,target.x,target.y+2,target.z-3);aim(target);stage=16;ticks=0;
        }else if(stage==16&&++ticks>10){
            mc.gameRenderer.pick(1);
            PanelPickingPreview.check(cn.wanggong.railbrakes.client.BpConnectorPickingClient.selectedEndpoint!=null
                    &&cn.wanggong.railbrakes.client.BpConnectorPickingClient.selectedEndpoint.endpoint().getBlockPos().equals(bodyAirB),
                    "Sable second brake-pipe fitting selected through client picker");
            var input=new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(input);PanelPickingPreview.check(input.isCanceled(),"Sable second brake-pipe click sends interaction packet");
            stage=17;ticks=0;
        }else if(stage==17&&++ticks>15){
            var gameServer=mc.getSingleplayerServer();var level=gameServer.overworld();
            var endpoints=cn.wanggong.railbrakes.PneumaticLinkManager.getEndpoints(level);
            var first=(PneumaticEndpointBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,bodyAirA);
            var second=(PneumaticEndpointBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,bodyAirB);
            PanelPickingPreview.check(first!=null&&second!=null,"server resolves both authoritative Sable brake-pipe endpoints");
            PanelPickingPreview.check(endpoints.contains(first)&&endpoints.contains(second),
                    "server endpoint index retains loaded Sable brake-pipe endpoints");
            var linkA=java.util.Arrays.stream(Direction.values()).filter(face->first.getLink(face)!=null&&first.getLink(face).matches(second)).findFirst().orElse(null);
            var linkB=java.util.Arrays.stream(Direction.values()).filter(face->second.getLink(face)!=null&&second.getLink(face).matches(first)).findFirst().orElse(null);
            System.out.println("SABLE_BRAKE_LINK_DIAGNOSTIC first="+first.getBlockPos()+" links="+first.getLinks()
                    +" second="+second.getBlockPos()+" links="+second.getLinks()+" indexed="+endpoints.stream().anyMatch(endpoint->endpoint==first)+"/"+endpoints.stream().anyMatch(endpoint->endpoint==second)+" linkedFaces="+linkA+"/"+linkB);
            PanelPickingPreview.check(linkA!=null&&linkB!=null,
                    "Sable brake-pipe hose stored reciprocal physical-body links");
            System.out.println("INTERACTION_196_CLIENT_PASS sable_valve sable_wrench_menu sable_brake_pipe_reciprocal_link");return true;
        }
        return false;
    }
    static void aim(Vec3 target){
        var mc=Minecraft.getInstance();var p=mc.player;
        var d=target.subtract(p.getEyePosition());
        float yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z)));
        p.setYRot(yaw);p.setXRot(pitch);
        var server=mc.getSingleplayerServer();var id=p.getUUID();
        var applied=new java.util.concurrent.CountDownLatch(1);
        server.execute(()->{
            var serverPlayer=server.getPlayerList().getPlayer(id);
            if(serverPlayer!=null){serverPlayer.setYRot(yaw);serverPlayer.setXRot(pitch);}
            applied.countDown();
        });
        try {
            if(!applied.await(2,java.util.concurrent.TimeUnit.SECONDS))
                throw new AssertionError("server did not receive Sable test aim in time");
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while syncing Sable test aim",interrupted);
        }
    }
    static void teleportPlayer(Minecraft mc,double x,double y,double z){
        mc.player.setPos(x,y,z);
        var gameServer=mc.getSingleplayerServer();var playerId=mc.player.getUUID();
        gameServer.execute(()->{
            var player=gameServer.getPlayerList().getPlayer(playerId);
            if(player!=null)player.setPos(x,y,z);
        });
    }
}
