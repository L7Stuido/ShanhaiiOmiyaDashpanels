package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.block.*;
import cn.wanggong.railbrakes.blockentity.*;
import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.*;
import moth.boxxed.panels.network.packet.DefaultModuleUpdatePacket;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import java.util.*;

@GameTestHolder("cab_scope_smoke") @PrefixGameTestTemplate(false)
public class Interaction196Smoke {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static FakePlayer player(ServerLevel level){return new FakePlayer(level,new GameProfile(UUID.randomUUID(),"Interaction196")) {
        // FakePlayer normally discards openMenu; retain the actual supplied menu for assertions.
        @Override public OptionalInt openMenu(net.minecraft.world.MenuProvider provider,
                java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer) {
            containerMenu=provider.createMenu(1,getInventory(),this);return OptionalInt.of(1);
        }
    };}
    @GameTest(template="empty",timeoutTicks=100)
    public static void standby_valve_keys(GameTestHelper h) {
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(1,3,1));
        level.setBlockAndUpdate(pos,PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
        var panel=(AbstractPanelBlockEntity)level.getBlockEntity(pos);panel.init();
        var player=player(level);player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        try {
            for(boolean single:new boolean[]{true,false}) {
                panel.clearModules();
                Module valve=single?CouplingSmoke.module(panel,ReverserModules.SINGLEVALVE.get(),"valve",0):
                        CouplingSmoke.module(panel,ReverserModules.MULTIVALVE.get(),"valve",0);
                Item item=single?ReverserItems.SINGLEVALVE_CONTROLLER.get():ReverserItems.MULTIVALVE_CONTROLLER.get();
                int detent=single?SingleValveModule.RUNNING_POSITION:MultiValveModule.RECONNECT_POSITION;
                CabOutputAuthority.commit(level,Map.of(valve,CabOutputAuthority.Access.STANDBY),Set.of(),Set.of(),Set.of());
                panel.setSelectedModule(player,Vec3.ZERO,"valve");
                var hit=new BlockHitResult(pos.getCenter(),Direction.UP,pos,false);
                var blank=new ItemStack(item);
                check(panel.onItemUse(blank,panel.getBlockState(),level,pos,player,hit)==ItemInteractionResult.SUCCESS&&blank.isEmpty(),"standby binds "+single);
                var key=take(player,item);var spare=key.copy();
                check(panel.onItemUse(key,panel.getBlockState(),level,pos,player,hit)==ItemInteractionResult.SUCCESS&&key.isEmpty(),"standby inserts "+single);
                check(!CabOutputAuthority.outputAllowed(valve)&&TrainControlNetwork.locked(valve),"key does not activate cab");
                check(panel.onItemUse(spare,panel.getBlockState(),level,pos,player,hit)!=ItemInteractionResult.SUCCESS&&!spare.isEmpty(),"occupied lock rejects spare");
                var engaged=new CompoundTag();engaged.putInt("position",detent);engaged.putBoolean("engaged",true);
                update(player,pos,engaged);
                check(single?!((SingleValveModule)valve).isEngaged():!((MultiValveModule)valve).isEngaged(),"standby cannot engage valve");
                var slide=new CompoundTag();slide.putInt("position",detent);slide.putBoolean("controller_slid_out",true);
                update(player,pos,slide);
                check(single?((SingleValveModule)valve).isControllerSlidOut():((MultiValveModule)valve).isControllerSlidOut(),"standby permits extraction slide");
                player.setShiftKeyDown(true);
                check(panel.onUse(panel.getBlockState(),level,pos,player,hit).consumesAction()&&((Container)valve).isEmpty(),"standby extracts at detent");
                player.setShiftKeyDown(false);key=take(player,item);
                CabOutputAuthority.commit(level,Map.of(valve,CabOutputAuthority.Access.REMOTE),Set.of(),Set.of(),Set.of());
                check(panel.onItemUse(key,panel.getBlockState(),level,pos,player,hit)!=ItemInteractionResult.SUCCESS&&!key.isEmpty(),"remote key lock preserved");
            }
        } finally {CabOutputAuthority.forget(level);level.removeBlock(pos,false);}
        System.out.println("VALVE_KEYS_196_VERIFIED standby_bind_insert_extract output_lock remote_lock");h.succeed();
    }
    static void update(FakePlayer p,BlockPos pos,CompoundTag tag){new DefaultModuleUpdatePacket(pos,"valve",tag).handle(new ServerPayloadContext(p.connection,DefaultModuleUpdatePacket.TYPE.id()));}
    static ItemStack take(FakePlayer p,Item item){for(int i=0;i<p.getInventory().getContainerSize();i++)if(p.getInventory().getItem(i).is(item))return p.getInventory().removeItem(i,1);throw new AssertionError("missing returned key");}

    @GameTest(template="empty",timeoutTicks=200)
    public static void bp_displaced_interactions(GameTestHelper h) throws Exception {
        verifyConnectors(h,null);
        var body=CouplingSmoke.body(h,2);
        try {
            body.logicalPose().position().add(0,40,0);
            body.logicalPose().orientation().rotateY(.7);body.updateLastPose();
            verifyConnectors(h,body);
        } finally {dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        System.out.println("BP_INTERACTION_196_VERIFIED nine_variants four_facings max_offsets valve hose wrench occlusion range world_rotated_sable");h.succeed();
    }
    static void verifyConnectors(GameTestHelper h,ServerSubLevel body) throws Exception {
        var level=h.getLevel();var player=player(level);
        BlockPos local=body==null?h.absolutePos(new BlockPos(4,12,4)):new BlockPos(4,8,4);
        var valveMethod=BpConnectorBlock.class.getDeclaredMethod("valveShape",net.minecraft.world.level.block.state.BlockState.class);valveMethod.setAccessible(true);
        for(String prefix:List.of("","full_copycat_","half_copycat_"))for(String length:List.of("","medium_","short_"))for(var facing:Direction.Plane.HORIZONTAL) {
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:"+prefix+length+"bp_connector"));
            var state=block.defaultBlockState().setValue(PneumaticEndpointBlock.FACING,facing);
            if(body==null)level.setBlockAndUpdate(local,state);else body.getPlot().getEmbeddedLevelAccessor().setBlock(local,state,3);
            var connector=(BpConnectorBlockEntity)(body==null?level.getBlockEntity(local):body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(local));connector.onLoad();
            var pos=connector.getBlockPos();
            for(int offset:new int[]{0,192,-192,192}) {
                connector.setPositionOffset(offset,offset==0?0:64,0);
                var handle=(net.minecraft.world.phys.shapes.VoxelShape)valveMethod.invoke(block,state);
                Vec3 target=handle.bounds().getCenter().add(Vec3.atLowerCornerOf(pos)).add(connector.positionOffset());
                Vec3 eye=target.add(0,2,0);Vec3 worldTarget=world(body,target);Vec3 worldEye=world(body,eye);
                aim(player,worldEye,worldTarget);player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                boolean before=connector.isValveOpen();
                var result=BpConnectorInteractionEvents.use(player,pos,InteractionHand.MAIN_HAND);
                check(result.consumesAction()&&connector.isValveOpen()!=before,"valve click "+prefix+length+facing+" offset="+offset+" body="+(body!=null)+" result="+result);
                check(BpConnectorInteractionEvents.use(player,pos.above(),InteractionHand.MAIN_HAND)==InteractionResult.FAIL,"wrong owner rejected");
                aim(player,world(body,target.add(0,9,0)),worldTarget);
                check(BpConnectorInteractionEvents.use(player,pos,InteractionHand.MAIN_HAND)==InteractionResult.FAIL,"out of range rejected");
                // Hose endpoint is chosen by the actual hit face, including recessed short variants.
                var hoseFace=facing.getOpposite();
                Vec3 port=PneumaticEndpointBlock.cablePortPosition(connector,hoseFace);
                aim(player,world(body,port.add(Vec3.atLowerCornerOf(hoseFace.getNormal()).scale(2))),world(body,port));
                player.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(cn.wanggong.railbrakes.registry.ModItems.HIDDEN_BRAKE_PIPE.get()));
                check(BpConnectorInteractionEvents.use(player,pos,InteractionHand.OFF_HAND).consumesAction(),"offhand hidden hose selection "+prefix+length+facing);
                // A second click cancels that same pending selection; no state leaks across fixtures.
                BpConnectorInteractionEvents.use(player,pos,InteractionHand.OFF_HAND);
                player.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                if(offset!=0) {
                    var oldEye=world(body,handle.bounds().getCenter().add(Vec3.atLowerCornerOf(pos)).add(0,2,0));
                    aim(player,oldEye,world(body,handle.bounds().getCenter().add(Vec3.atLowerCornerOf(pos))));
                    check(BpConnectorInteractionEvents.use(player,pos,InteractionHand.MAIN_HAND)==InteractionResult.FAIL,"old anchor no longer clickable");
                }
            }
            // A real block above the displayed valve must win over the displaced shape.
            Vec3 target=((net.minecraft.world.phys.shapes.VoxelShape)valveMethod.invoke(block,state)).bounds().getCenter().add(Vec3.atLowerCornerOf(pos)).add(connector.positionOffset());
            var obstacle=BlockPos.containing(target.add(0,1,0));
            connector.getLevel().setBlock(obstacle,Blocks.STONE.defaultBlockState(),3);
            // This synchronous fixture never ticks; publish changed plot bounds before the world ray.
            if(body!=null){body.updateBoundingBox();body.forceUpdateGlobalBounds();}
            aim(player,world(body,target.add(0,3,0)),world(body,target));
            var blockedResult=BpConnectorInteractionEvents.use(player,pos,InteractionHand.MAIN_HAND);
            var obstacleHit=level.clip(new net.minecraft.world.level.ClipContext(player.getEyePosition(),player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange())),net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
            check(blockedResult==InteractionResult.FAIL,"wall occludes displaced valve "+prefix+length+facing+" body="+(body!=null)+" result="+blockedResult+" wall="+connector.getLevel().getBlockState(obstacle)+" ray="+obstacleHit.getType()+" pos="+obstacleHit.getBlockPos());
            connector.getLevel().removeBlock(obstacle,false);
            aim(player,world(body,target.add(0,2,0)),world(body,target));
            player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(PanelItems.WRENCH.get()));
            check(BpConnectorInteractionEvents.use(player,pos,InteractionHand.MAIN_HAND).consumesAction()&&player.containerMenu instanceof cn.wanggong.railbrakes.menu.BpConnectorMenu,"wrench opens displaced connector");
            player.closeContainer();
            verifyHoseLinks(player,connector,body,local.above(4));
            if(body==null)level.removeBlock(local,false);else body.getPlot().getEmbeddedLevelAccessor().removeBlock(local,false);
        }
    }
    static void verifyHoseLinks(FakePlayer player,BpConnectorBlockEntity source,ServerSubLevel body,BlockPos secondLocal) {
        var level=source.getLevel();var state=source.getBlockState();
        if(body==null)level.setBlockAndUpdate(secondLocal,state);else body.getPlot().getEmbeddedLevelAccessor().setBlock(secondLocal,state,3);
        var other=(BpConnectorBlockEntity)(body==null?level.getBlockEntity(secondLocal):body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(secondLocal));other.onLoad();
        var face=PneumaticEndpointBlock.getBack(state);
        var items=List.of(cn.wanggong.railbrakes.registry.ModItems.BRAKE_PIPE.get(),cn.wanggong.railbrakes.registry.ModItems.STRAIGHT_BRAKE_PIPE.get(),cn.wanggong.railbrakes.registry.ModItems.HIDDEN_BRAKE_PIPE.get());
        for(int i=0;i<items.size();i++) {
            var hand=i==0?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;
            player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);player.setItemInHand(hand,new ItemStack(items.get(i)));
            for(var endpoint:List.of(source,other)) {
                var port=PneumaticEndpointBlock.cablePortPosition(endpoint,face);
                aim(player,world(body,port.add(Vec3.atLowerCornerOf(face.getNormal()).scale(2))),world(body,port));
                check(BpConnectorInteractionEvents.use(player,endpoint.getBlockPos(),hand).consumesAction(),"hose endpoint click");
            }
            var link=source.getLink(face);var reverse=other.getLink(face);
            check(link!=null&&link.matches(other)&&reverse!=null&&reverse.matches(source),"actual reciprocal hose connection "+state);
            check(link.linear()==(i==1)&&link.hidden()==(i==2),"hose type retained");
            PneumaticLinkManager.unlinkAll(source);
            player.setItemInHand(hand,ItemStack.EMPTY);
        }
        if(body==null)level.removeBlock(secondLocal,false);else body.getPlot().getEmbeddedLevelAccessor().removeBlock(secondLocal,false);
    }
    static Vec3 world(ServerSubLevel body,Vec3 point){return body==null?point:body.logicalPose().transformPosition(point);}
    static void aim(FakePlayer player,Vec3 eye,Vec3 target){player.setPos(eye.x,eye.y-player.getEyeHeight(),eye.z);var d=target.subtract(eye);player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
}
