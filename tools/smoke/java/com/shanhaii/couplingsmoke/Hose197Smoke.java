package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.block.*;
import cn.wanggong.railbrakes.blockentity.*;
import cn.wanggong.railbrakes.registry.ModItems;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;

@GameTestHolder("cab_scope_smoke") @PrefixGameTestTemplate(false)
public final class Hose197Smoke {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}

    @GameTest(template="empty",timeoutTicks=100)
    public static void pick_and_join_hanging_heads_at_track_level(GameTestHelper h) {
        var level=h.getLevel();
        var cars=List.of(CouplingSmoke.body(h,2),CouplingSmoke.body(h,5));
        var player=Interaction196Smoke.player(level);
        var heads=new ArrayList<BpConnectorBlockEntity>();
        try {
            for(int i=0;i<2;i++) {
                var rail=h.absolutePos(new BlockPos(3+i,18,3));
                level.setBlockAndUpdate(rail.below(),Blocks.STONE.defaultBlockState());
                var track=i==0?Blocks.RAIL:BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
                level.setBlockAndUpdate(rail,track.defaultBlockState());
                var state=level.getBlockState(rail);
                var center=Vec3.atCenterOf(rail);
                var top=state.getShape(level,rail).clip(center.add(0,1,0),center.add(0,-1,0),rail);
                check(top!=null && BpHosePicking.isTrack(state),"real selectable rail at "+rail);

                var car=cars.get(i);
                var head=place(h,car,new BlockPos(2,3,2),cn.wanggong.railbrakes.registry.ModBlocks.SHORT_BP_CONNECTOR.get()
                        .defaultBlockState().setValue(PneumaticEndpointBlock.FACING,i==0?Direction.EAST:Direction.WEST));
                head.setHoseLength(80);
                Vec3 before=BpHoseHead.center(head,1);
                car.logicalPose().position().add(center.x-before.x,top.getLocation().y-.045-BpHose.serverPickBox(head).maxY,center.z-before.z);
                car.updateLastPose();
                heads.add(head);
            }
            for(int i=0;i<heads.size();i++) {
                var head=heads.get(i);
                var target=BpHoseHead.center(head,1);
                var rail=h.absolutePos(new BlockPos(3+i,18,3));
                var eye=target.add(0,1.6,1);
                Interaction196Smoke.aim(player,eye,target);
                var end=eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
                var raw=level.clip(new net.minecraft.world.level.ClipContext(eye,end,net.minecraft.world.level.ClipContext.Block.OUTLINE,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,player));
                check(raw.getBlockPos().equals(rail),"expected "+rail+" at fitting "+target+" from "+eye
                        +", got "+raw.getType()+" "+raw.getBlockPos()+" "+level.getBlockState(raw.getBlockPos()));
                check(BpHosePicking.nearest(level,eye,end,eye.distanceToSqr(raw.getLocation()),1,player)==null,
                        "old distance cutoff misses the hanging fitting");
                if(i==0) {
                    var car=cars.getFirst();
                    car.logicalPose().position().add(0,-.5,0);car.updateLastPose();
                    Interaction196Smoke.aim(player,eye,BpHoseHead.center(head,1));
                    check(BpConnectorInteractionEvents.use(player,head.getBlockPos(),InteractionHand.MAIN_HAND,true)==InteractionResult.FAIL,
                            "track priority does not pass through solid track bed");
                    car.logicalPose().position().add(0,.5,0);car.updateLastPose();
                    Interaction196Smoke.aim(player,eye,target);
                }
                check(BpConnectorInteractionEvents.use(player,head.getBlockPos(),InteractionHand.MAIN_HAND,true).consumesAction(),
                        "pick or join head through overlapping rail outline "+i);
                if(i==0)check(player.getUUID().equals(head.hoseState().holder),"first click takes fitting");
            }
            check(BpHose.peer(heads.getFirst())==heads.getLast()&&BpHose.peer(heads.getLast())==heads.getFirst(),
                    "second click joins both train hoses at rail height");
        } finally {
            RailBrakesIntegrationSmoke.remove(h,cars);
            for(int i=0;i<2;i++) {
                var rail=h.absolutePos(new BlockPos(3+i,18,3));
                level.removeBlock(rail,false);level.removeBlock(rail.below(),false);
            }
        }
        System.out.println("HOSE_TRACK_PICK_VERIFIED vanilla_rail create_track two_sable_cars take join solid_track_bed");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void hose_item_connects_track_occluded_connector_ports(GameTestHelper h) {
        var level=h.getLevel();
        var cars=List.of(CouplingSmoke.body(h,2),CouplingSmoke.body(h,5));
        var connectors=new ArrayList<BpConnectorBlockEntity>();
        var faces=List.of(Direction.EAST,Direction.WEST);
        var rails=new ArrayList<BlockPos>();
        var player=Interaction196Smoke.player(level);
        player.getAbilities().mayBuild=true;
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(cn.wanggong.railbrakes.registry.ModItems.BRAKE_PIPE.get()));
        try {
            for(int i=0;i<cars.size();i++) {
                var rail=h.absolutePos(new BlockPos(3+i,18,3));rails.add(rail);
                level.setBlockAndUpdate(rail.below(),Blocks.STONE.defaultBlockState());
                var track=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
                level.setBlockAndUpdate(rail,track.defaultBlockState());
                check(BpHosePicking.isTrack(level.getBlockState(rail)),"Create rail is recognized for port selection");

                var connector=place(h,cars.get(i),new BlockPos(2,3,2),
                        cn.wanggong.railbrakes.registry.ModBlocks.SHORT_BP_CONNECTOR.get().defaultBlockState()
                                .setValue(PneumaticEndpointBlock.FACING,faces.get(i)));
                var desired=Vec3.atCenterOf(rail);
                var port=BpHose.world(connector,PneumaticEndpointBlock.cablePortPosition(connector,faces.get(i)),1);
                cars.get(i).logicalPose().position().add(desired.x-port.x,desired.y-port.y,desired.z-port.z);
                cars.get(i).updateLastPose();
                connectors.add(connector);
            }
            for(int i=0;i<connectors.size();i++) {
                var connector=connectors.get(i);
                var face=faces.get(i);
                var port=BpHose.world(connector,PneumaticEndpointBlock.cablePortPosition(connector,face),1);
                var eye=port.add(face.getStepX()*1.5,.8,face.getStepZ()*1.5);
                Interaction196Smoke.aim(player,eye,port);
                var end=eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
                var vanilla=level.clip(new net.minecraft.world.level.ClipContext(eye,end,
                        net.minecraft.world.level.ClipContext.Block.OUTLINE,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,player));
                check(vanilla.getBlockPos().equals(rails.get(i)),
                        "normal ray hits rail before the hose-item connector port "+i);
                var hit=BpConnectorPicking.trackOccludedHosePort(player,eye,end,vanilla,1);
                check(hit!=null&&hit.connector()==connector&&hit.blockHit().getDirection()==face,
                        "hose-item picking resolves the intended front port "+i);
                check(BpConnectorInteractionEvents.use(player,connector.getBlockPos(),InteractionHand.MAIN_HAND,false).consumesAction(),
                        "standard hose-item port click passes track priority "+i);
                if(i==0)check(connector.getLink(face)==null,"first endpoint is selected and held pending");
            }
            check(connectors.getFirst().getLink(faces.getFirst())!=null
                            &&connectors.getLast().getLink(faces.getLast())!=null
                            &&connectors.getFirst().resolve(connectors.getFirst().getLink(faces.getFirst()))==connectors.getLast(),
                    "two hose-item clicks connect reciprocal front ports");
        } finally {
            RailBrakesIntegrationSmoke.remove(h,cars);
            for(var rail:rails){level.removeBlock(rail,false);level.removeBlock(rail.below(),false);}
        }
        System.out.println("HOSE_ITEM_PORT_PICK_VERIFIED create_track both_front_ports item_selected reciprocal_connection");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=200)
    public static void accelerated_hose_wall_safety(GameTestHelper h) {
        var body=CouplingSmoke.body(h,3);body.logicalPose().position().add(0,50,0);body.updateLastPose();
        try {
            int tautSamples=0;
            for(var facing:Direction.Plane.HORIZONTAL)for(int units:new int[]{16,48,192}) {
                var pos=new BlockPos(3,8,3);
                var c=place(h,body,pos,cn.wanggong.railbrakes.registry.ModBlocks.SHORT_BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,facing));
                c.setHoseLength(units);
                c.configureRack(0,0);
                var blocks=body.getPlot().getEmbeddedLevelAccessor();
                for(int down=0;down<=4;down++)blocks.setBlock(pos.relative(facing.getOpposite()).below(down),Blocks.STONE.defaultBlockState(),3);
                for(int tick=0;tick<90;tick++) {
                    // Alternating sharp starts/stops, reversals and rotation; up to 60 m/s.
                    double movement=tick%30<10?3:tick%30<20?-2:0;
                    body.logicalPose().position().add(facing.getStepX()*movement,0,facing.getStepZ()*movement);
                    body.logicalPose().orientation().rotateY(tick%2==0?.08:-.08);body.updateLastPose();
                    if(tick==45) {
                        c.configureRack(1,2);c.configureRack(0,1);
                        c.setChainUnits(32);
                        var saved=c.saveWithoutMetadata(h.getLevel().registryAccess());
                        c.configureRack(1,0);c.configureRack(0,0);c.setChainUnits(96);
                        c.loadWithComponents(saved,h.getLevel().registryAccess());
                        check(c.rackEnabled()&&c.rackOffset(0)==2&&c.chainUnits()==32,"rack adjustment survives reload");
                    }
                    BpHose.tick(c);
                    var anchor=BpHose.anchor(c,1);var head=BpHose.head(c,1);
                    if(tick>=45) {
                        Vec3 rack=BpHose.world(c,c.rackAnchor(),1);
                        Vec3 collar=BpHoseHead.collarEye(BpHoseHead.frame(c,1),rack);
                        check(collar.distanceTo(rack)<=c.chainLength()+.002,"chain restrains collar "+facing+"/"+units+" distance="+collar.distanceTo(rack));
                        if(collar.distanceTo(rack)>=c.chainLength()-.003&&collar.distanceTo(rack)<=c.chainLength()+.003) {
                            tautSamples++;
                            double outward=c.hoseState().velocity().dot(collar.subtract(rack).normalize());
                            check(outward<=.03,"taut hose tether removes outward velocity to prevent snapping: "+outward);
                        }
                    }
                    check(Double.isFinite(head.lengthSqr()),"moving hose finite");
                    check(head.distanceTo(anchor)<=c.hoseLength()+1e-6,"accelerated hose does not stretch "+facing+" units="+units);
                    check(head.subtract(anchor).dot(BpHose.outward(c,1))>0,"head stays outside mounting plane");
                    var la=BpHose.local(c,anchor);var lp=BpHose.local(c,head);
                    var collision=BpHoseCollision.boxes(c,new AABB(la,lp).inflate(.3)).stream().filter(b->!b.inflate(.005).contains(la)).toList();
                    check(BpHoseCollision.clear(lp,collision,Math.min(.14,c.hoseLength()*.3)),"head does not lodge in backing blocks");
                }
                for(int down=0;down<=4;down++)blocks.setBlock(pos.relative(facing.getOpposite()).below(down),Blocks.AIR.defaultBlockState(),3);
                blocks.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
            }
            check(tautSamples>0,"moving-hose test must exercise a taut chain");
        }finally{RailBrakesIntegrationSmoke.remove(h,List.of(body));}
        System.out.println("HOSE_198_VERIFIED acceleration_reversal_rotation_wall min_default_max four_facings length_bounds");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void connector_editor_free_view_range(GameTestHelper h) {
        var pos=h.absolutePos(new BlockPos(3,8,3));
        var connector=place(h,null,pos,cn.wanggong.railbrakes.registry.ModBlocks.SHORT_BP_CONNECTOR.get().defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING,Direction.NORTH));
        var player=Interaction196Smoke.player(h.getLevel());player.getAbilities().mayBuild=true;
        var center=Vec3.atCenterOf(pos);player.setPos(center.x,center.y-.9,center.z);
        var menu=new cn.wanggong.railbrakes.menu.BpConnectorMenu(1,player.getInventory(),connector);player.containerMenu=menu;
        try {
            check(menu.stillValid(player),"editor starts within normal reach");
            check(menu.setOffset(player,9,1),"authorized player can enable free view");
            player.setPos(center.x+12,center.y-.9,center.z);
            check(menu.stillValid(player),"free view remains open while moving to inspect the hose");
            check(menu.setOffset(player,0,32),"free-view movement keeps position controls live");
            check(connector.offsetX()==32,"position packet still updates the server-side connector");
            check(menu.setOffset(player,9,0),"player can leave free view at the inspection position");
            check(!menu.stillValid(player),"closing free view restores standard editor distance");
        } finally {
            player.containerMenu=player.inventoryMenu;
            h.getLevel().removeBlock(pos,false);
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=200)
    public static void physical_hose_heads(GameTestHelper h) {
        verify(h,null);
        var body=CouplingSmoke.body(h,3);body.logicalPose().position().add(0,40,0);body.logicalPose().orientation().rotateY(.8);body.updateLastPose();
        try{verify(h,body);}finally{dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        System.out.println("HOSE_197_VERIFIED nine_variants four_facings displaced_sable pickup contested join cut legacy length save runtime_not_persisted obstruction range gravity");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=200)
    public static void physical_hose_blueprint_and_air(GameTestHelper h) {
        var aBody=CouplingSmoke.body(h,2);var bBody=CouplingSmoke.body(h,4);var all=new ArrayList<ServerSubLevel>(List.of(aBody,bBody));
        try {
            var a=place(h,aBody,new BlockPos(2,3,2),cn.wanggong.railbrakes.registry.ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.EAST));
            var b=place(h,bBody,new BlockPos(2,3,2),cn.wanggong.railbrakes.registry.ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.WEST));
            var aw=aBody.getPlot().getEmbeddedLevelAccessor();var bw=bBody.getPlot().getEmbeddedLevelAccessor();
            aw.setBlock(new BlockPos(1,3,2),cn.wanggong.railbrakes.registry.ModBlocks.L_AIR_MV.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.EAST),3);
            bw.setBlock(new BlockPos(3,3,2),cn.wanggong.railbrakes.registry.ModBlocks.C_AIR_CI.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.WEST),3);
            var host=(AirBrakeBlockEntity)aw.getBlockEntity(new BlockPos(1,3,2));var car=(AirBrakeBlockEntity)bw.getBlockEntity(new BlockPos(3,3,2));host.onLoad();car.onLoad();
            a.setHoseLength(96);b.setHoseLength(128);var player=Interaction196Smoke.player(h.getLevel());
            check(BpHose.takeOrJoin(player,a)&&BpHose.takeOrJoin(player,b),"join between two bodies");
            check(!PneumaticLinkManager.findAirEndpoints(host,Direction.EAST).contains(car),"closed valves isolate pipe");
            a.getLevel().setBlock(a.getBlockPos(),a.getBlockState().setValue(BpConnectorBlock.OPEN,true),3);
            b.getLevel().setBlock(b.getBlockPos(),b.getBlockState().setValue(BpConnectorBlock.OPEN,true),3);
            check(PneumaticLinkManager.findAirEndpoints(host,Direction.EAST).contains(car),"open joined hoses transmit BP route");
            var origin=BpHose.anchor(a,1);
            var blueprint=dev.rew1nd.sableschematicapi.blueprint.SableBlueprint.load(dev.rew1nd.sableschematicapi.blueprint.SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(aBody.getUniqueId(),bBody.getUniqueId())).save());
            var result=dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer.place(h.getLevel(),blueprint,origin.add(20,0,0));
            var copies=result.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();all.addAll(copies);
            var endpoints=copies.stream().flatMap(body->RailBrakesIntegrationSmoke.entities(body).stream()).filter(BpConnectorBlockEntity.class::isInstance).map(BpConnectorBlockEntity.class::cast).toList();
            endpoints.forEach(BpConnectorBlockEntity::onLoad);
            check(endpoints.size()==2&&endpoints.stream().allMatch(c->c.hoseJoined()&&BpHose.peer(c)!=null&&c.hoseState().holder==null),"actual blueprint restores joined heads without holder");
            check(endpoints.stream().map(BpConnectorBlockEntity::hoseLengthUnits).sorted().toList().equals(List.of(96,128)),"each hose length survives blueprint");
            var partial=dev.rew1nd.sableschematicapi.blueprint.SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(aBody.getUniqueId()));
            var one=dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer.place(h.getLevel(),partial,origin.add(40,0,0));
            for(var id:one.subLevelUuidMap().values()) {
                var body=(ServerSubLevel)dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id);all.add(body);
                var c=RailBrakesIntegrationSmoke.entities(body).stream().filter(BpConnectorBlockEntity.class::isInstance).map(BpConnectorBlockEntity.class::cast).findFirst().orElseThrow();
                check(!c.hoseJoined()&&c.getLink(BpHose.face(c))==null&&BpHose.visible(c),"partial blueprint restores a free hose");
            }
            PneumaticLinkManager.cutAt(a,BpHose.face(a));
            check(a.hasOpenUncoupledValve()&&b.hasOpenUncoupledValve(),"cut open heads vent again");
            check(!PneumaticLinkManager.findAirEndpoints(host,Direction.EAST).contains(car),"cut removes BP path");
        }finally{RailBrakesIntegrationSmoke.remove(h,all);}
        System.out.println("HOSE_BLUEPRINT_197_VERIFIED cross_body pressure_gate full_partial_export lengths disconnected_leak");h.succeed();
    }
    static void verify(GameTestHelper h,ServerSubLevel body) {
        var level=h.getLevel();var player=Interaction196Smoke.player(level);var second=Interaction196Smoke.player(level);
        var aLocal=body==null?h.absolutePos(new BlockPos(3,12,3)):new BlockPos(3,12,3);
        for(String prefix:List.of("","full_copycat_","half_copycat_"))for(String length:List.of("","medium_","short_"))for(var facing:Direction.Plane.HORIZONTAL) {
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:"+prefix+length+"bp_connector"));
            var a=place(h,body,aLocal,block.defaultBlockState().setValue(PneumaticEndpointBlock.FACING,facing));
            var b=place(h,body,aLocal.relative(facing,3),block.defaultBlockState().setValue(PneumaticEndpointBlock.FACING,facing.getOpposite()));
            try {
                a.setPositionOffset(192,64,0);b.setPositionOffset(192,64,0);a.setHoseLength(192);b.setHoseLength(192);
                check(BpHose.visible(a)&&BpHose.visible(b),"new connectors have hose heads");
                for(int i=0;i<80;i++)BpHose.tick(a);
                check(BpHose.head(a,1).distanceTo(BpHose.anchor(a,1))<=3.00001,"free end length constraint");
                check(BpHose.head(a,1).y<BpHose.anchor(a,1).y-2.5,"gravity lowers free head");
                aim(player,a);player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                check(BpConnectorInteractionEvents.use(player,a.getBlockPos(),InteractionHand.MAIN_HAND,true).consumesAction(),"pick head "+prefix+length+facing+" body="+(body!=null));
                check(player.getUUID().equals(a.hoseState().holder),"holder is authoritative");
                aim(second,a);check(BpConnectorInteractionEvents.use(second,a.getBlockPos(),InteractionHand.MAIN_HAND,true)==InteractionResult.FAIL,"second player cannot take held head");
                var saved=a.saveWithoutMetadata(level.registryAccess());check(!saved.contains("hose_holder")&&!saved.contains("hose_tip_x"),"runtime not in save or blueprint");
                check(a.getUpdateTag(level.registryAccess()).hasUUID("hose_holder"),"holder synced to client");
                aim(player,b);check(BpConnectorInteractionEvents.use(player,b.getBlockPos(),InteractionHand.MAIN_HAND,true).consumesAction(),"join heads");
                check(BpHose.peer(a)==b&&BpHose.peer(b)==a&&a.hoseState().holder==null,"reciprocal physical connection");
                check(BpHose.head(a,1).distanceToSqr(BpHose.head(b,1))<1e-10,"shared joint point");
                check(BpHoseHead.frame(a,1).forward().dot(BpHoseHead.frame(b,1).forward())<-.9999,"two coupling mouths face each other");
                check(BpHoseHead.tail(a,1).distanceTo(BpHoseHead.tail(b,1))>.4,"each hose has its own separate coupling tail");
                check(!a.hasOpenUncoupledValve(),"joined cock does not leak");
                check(!a.setHoseLength(-1)&&!a.setHoseLength(193),"invalid lengths rejected");
                double span=BpHose.anchor(a,1).distanceTo(BpHose.anchor(b,1));
                check(b.setHoseLength(16)==(span<=3.25),"shortening validates actual connector port distance");
                check(!a.setHoseLength(16),"combined length cannot become shorter than span");b.setHoseLength(192);
                var snapshot=a.saveWithoutMetadata(level.registryAccess());a.loadWithComponents(snapshot,level.registryAccess());
                check(a.hoseLengthUnits()==192&&BpHose.peer(a)==b,"length and link survive reload");
                aim(player,a);player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(ModItems.CABLE_CUTTER.get()));
                var joinedOwner=BpHosePicking.nearest(level,player.getEyePosition(),player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange())),100,1).connector();
                check(BpConnectorInteractionEvents.use(player,joinedOwner.getBlockPos(),InteractionHand.MAIN_HAND,true).consumesAction(),"cut head with RailBrakes cutter "+prefix+length+facing);
                check(a.getLink(facing)==null&&b.getLink(facing.getOpposite())==null&&!a.hoseJoined()&&!b.hoseJoined(),"both ends detached");
                check(player.getMainHandItem().getDamageValue()==1,"one cutter durability");
                player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                // Load an existing front cable without the physical marker: preserve it and avoid duplicate hanging tubes.
                PneumaticLinkManager.selectOrLink(player,a,facing,true,true);PneumaticLinkManager.selectOrLink(player,b,facing.getOpposite(),true,true);
                check(!a.hoseJoined()&&!BpHose.visible(a)&&a.getLink(facing).hidden()&&a.getLink(facing).linear(),"legacy front links remain compatible");
                PneumaticLinkManager.unlinkAll(a);
                aim(player,a);var tip=BpHose.head(a,1);Interaction196Smoke.aim(player,tip.add(0,0,10),tip);
                check(BpConnectorInteractionEvents.use(player,a.getBlockPos(),InteractionHand.MAIN_HAND,true)==InteractionResult.FAIL,"head reach validated");
                aim(player,a);
                var wall=BlockPos.containing(player.getEyePosition().lerp(BpHoseHead.center(a,1),.5));var oldWall=level.getBlockState(wall);
                try {level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
                    check(BpConnectorInteractionEvents.use(player,a.getBlockPos(),InteractionHand.MAIN_HAND,true)==InteractionResult.FAIL,"head cannot be picked through wall");
                }finally{level.setBlockAndUpdate(wall,oldWall);}
                // FakePlayer is absent from the world's player list: equivalent to disconnecting a holder.
                a.hoseState().holder=player.getUUID();BpHose.tick(a);check(a.hoseState().holder==null,"offline holder releases hose");
            }finally{
                level.removeBlock(a.getBlockPos(),false);level.removeBlock(b.getBlockPos(),false);
            }
        }
    }
    static BpConnectorBlockEntity place(GameTestHelper h,ServerSubLevel body,BlockPos pos,net.minecraft.world.level.block.state.BlockState state) {
        if(body==null)h.getLevel().setBlockAndUpdate(pos,state);else body.getPlot().getEmbeddedLevelAccessor().setBlock(pos,state,3);
        var c=(BpConnectorBlockEntity)(body==null?h.getLevel().getBlockEntity(pos):body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(pos));c.onLoad();return c;
    }
    static void aim(net.neoforged.neoforge.common.util.FakePlayer player,BpConnectorBlockEntity c){var target=BpHoseHead.center(c,1);Interaction196Smoke.aim(player,target.add(0,.1,1.5),target);}
}
