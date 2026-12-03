package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.api.BrakePressureSnapshot;
import cn.wanggong.railbrakes.blockentity.*;
import cn.wanggong.railbrakes.compat.BlueprintReadiness;
import cn.wanggong.railbrakes.EndOfTrainNetwork;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.telemetry.drive.FloatSources;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.rew1nd.sableschematicapi.blueprint.*;
import dev.rew1nd.sableschematicapi.survival.BlueprintPlacementPlan;
import edn.lakeopossmc.drivebysable.cable.ModuleSinkTarget;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class RailBrakesIntegrationSmoke {
    static void retain(ServerSubLevel body){
        ((dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer)SubLevelContainer.getContainer(body.getLevel()))
                .addForceLoadTicket(body,dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType.COMMAND_FORCED,net.minecraft.util.Unit.INSTANCE);
    }
    static BlockEntity put(ServerSubLevel body,int x,String id){
        var world=body.getPlot().getEmbeddedLevelAccessor();var pos=new BlockPos(x,0,0);
        world.setBlock(pos,BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState(),3);
        var be=world.getBlockEntity(pos);
        check(be!=null,"fixture must fit in the allocated plot chunk: "+id+" at "+pos);
        be.onLoad();return be;
    }
    static List<BlockEntity> entities(ServerSubLevel body){
        var result=new ArrayList<BlockEntity>();
        for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())if(!be.isRemoved())result.add(be);
        return result;
    }
    static void remove(GameTestHelper h,Collection<ServerSubLevel> bodies){
        var container=SubLevelContainer.getContainer(h.getLevel());var bindings=CabBindings.get(h.getLevel());
        for(var body:bodies){
            ((dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer)container).removeForceLoadTicket(body,dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType.COMMAND_FORCED,net.minecraft.util.Unit.INSTANCE);
            for(var cab:List.copyOf(bindings.all()))if(body.getUniqueId().equals(cab.body))bindings.remove(cab.seat);
            container.removeSubLevel(body,SubLevelRemovalReason.REMOVED);
        }
        PhysicalTraction.clear();
    }
    static void hose(PneumaticEndpointBlockEntity a,Direction af,PneumaticEndpointBlockEntity b,Direction bf){
        var ar=a.endpointReference();var br=b.endpointReference();
        a.setLink(af,new PneumaticEndpointBlockEntity.EndpointReference(br.pos(),br.subLevelId(),12,false));
        b.setLink(bf,new PneumaticEndpointBlockEntity.EndpointReference(ar.pos(),ar.subLevelId(),12,false));
    }
    static int verifyLinks(Collection<ServerSubLevel> bodies){return verifyLinks(bodies,false);}
    static int verifyLinks(Collection<ServerSubLevel> bodies,boolean runtime){
        var ids=new HashSet<UUID>();bodies.forEach(b->ids.add(b.getUniqueId()));int links=0;
        for(var body:bodies){
            check(BlueprintReadiness.pending(body.getUniqueId()).isEmpty(),"blueprint restoration barrier released");
            for(var be:entities(body))if(be instanceof PneumaticEndpointBlockEntity endpoint)for(var ref:endpoint.getLinks()){
                check(ids.contains(ref.subLevelId()),"hose must only reference bodies in this placement");
                var peer=runtime?endpoint.resolve(ref):bodies.stream().filter(b->b.getUniqueId().equals(ref.subLevelId()))
                        .flatMap(b->entities(b).stream()).filter(PneumaticEndpointBlockEntity.class::isInstance)
                        .map(PneumaticEndpointBlockEntity.class::cast).filter(ref::matches).findFirst().orElse(null);
                check(peer!=null,"copied hose resolves "+(runtime?"registered":"placed")+" peer");
                check(peer.getLinks().stream().anyMatch(back->back.matches(endpoint)),"copied hose is reciprocal");links++;
            }
        }
        return links;
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void typed_pressure_roles_and_controller_failures(GameTestHelper h){
        var body=CouplingSmoke.body(h,2);var neighbor=CouplingSmoke.body(h,7);
        try{
            var mods=net.neoforged.fml.ModList.get();
            check(mods.isLoaded("railbrakes")&&mods.isLoaded("omiyasignals")&&mods.isLoaded("reverser_addon"),"all three bundled mod identities loaded");
            var panel=CouplingExtensionsSmoke.panel(body,0);
            // Vanilla Create seats have no BE; the optional Plus seat mixin adds one.
            body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(2,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:white_seat")).defaultBlockState(),3);
            var bogey=(PhysicsBogeyBlockEntity)put(body,3,"simurail:physics_bogey");
            var c=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"total",0);
            var power=CouplingSmoke.module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",3);
            var reverse=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"reverse",6);
            reverse.setItem(0,ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
            c.traction(new TractionSettings(true,6400,300,180,160,2.5,.24,3));
            var seat=panel.getBlockPos().offset(2,0,0);check(CabBindings.get(h.getLevel()).bind(h.getLevel(),seat,panel.getBlockPos()),"cab binds");
            CabBindings.get(h.getLevel()).at(seat).forward=Direction.NORTH;
            CabScopeSmoke.mode(h.getLevel(),h.absolutePos(new BlockPos(1,2,4)),c,15);
            TrainControlNetwork.tick(h.getLevel());
            CouplingControls.command(reverse,1);TrainControlNetwork.tick(h.getLevel());
            for(String id:List.of("l_air_mv","l_auto_mv","small_l_air")){
                var air=(AirBrakeBlockEntity)put(body,4,"railbrakes:"+id);air.applyBaseState(850,500,123.375,500);air.setIndependentPressure(83.125);
                var snapshot=BrakePressureSnapshot.read(air);
                check(snapshot.valid()&&snapshot.role().master()&&snapshot.value("BC")==123.375,"typed fractional read: "+id);
                check(snapshot.channels().containsKey("BP")!=id.equals("small_l_air"),"BP capability follows actual equipment");
                var tag=air.saveWithFullMetadata(h.getLevel().registryAccess());
                var loaded=(AirBrakeBlockEntity)BlockEntity.loadStatic(air.getBlockPos(),air.getBlockState(),tag,h.getLevel().registryAccess());
                check(loaded!=null&&loaded.getBcPressure()==123.375,"old registry and pressure NBT reload: "+id);
                check(FloatSources.read(h.getLevel(),air,"BC").value()==123.375,"typed instrument reader agrees");
                CouplingControls.command(power,5);TrainControlNetwork.tick(h.getLevel());
                var command=SimurailTractionBackend.command(bogey,body);
                check(command.bc()==123.375&&command.request()==1&&command.direction()==1,
                        "forward reverser permits P5 while BC braking remains applied");
                air.applyBaseState(850,500,0,500);TrainControlNetwork.tick(h.getLevel());
                check(PhysicalTraction.pressures(body).tractionReady()&&SimurailTractionBackend.command(bogey,body).request()==1,"all locomotive types permit P5 after release");
            }
            var car=(AirBrakeBlockEntity)put(body,5,"railbrakes:c_air_ci");car.applyBaseState(0,450,80.125,0);
            var p=PhysicalTraction.pressures(body);check(p.masters()==1&&p.tractionReady()&&p.bc()==80.125,"car equipment does not count as a second master");
            check(p.devices().stream().anyMatch(s->s.contains("small_l_air")&&s.contains("4, 0, 0")),"GUI reports local device position and role");
            var extra=(AirBrakeBlockEntity)put(body,6,"railbrakes:l_auto_mv");extra.applyBaseState(850,450,170.25,500);
            TrainControlNetwork.tick(h.getLevel());var cmd=SimurailTractionBackend.command(bogey,body);
            check(cmd.request()==0&&cmd.pressureValid()&&cmd.bc()==170.25,"multiple masters cut traction but preserve measured braking");
            check(PhysicalTraction.status(c).message().contains("2 台"),"specific multiple-master diagnosis");
            body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(6,0,0),Blocks.AIR.defaultBlockState(),3);
            var bad=(AirBrakeBlockEntity)body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(new BlockPos(4,0,0));
            var corrupt=bad.saveWithoutMetadata(h.getLevel().registryAccess());corrupt.putDouble("bc",Double.NaN);bad.loadWithComponents(corrupt,h.getLevel().registryAccess());
            p=PhysicalTraction.pressures(body);check(!p.tractionReady()&&p.problem().contains("BC")&&p.valid()&&p.bc()==80.125,"invalid cylinder cannot masquerade as zero; valid car brakes survive");
            bad.applyBaseState(850,0,0,0);car.applyBaseState(0,500,0,0);
            Object session=new Object();BlueprintReadiness.begin(session,body.getUniqueId(),BlueprintReadiness.Phase.PNEUMATIC);
            BlueprintReadiness.begin(session,body.getUniqueId(),BlueprintReadiness.Phase.PANELS);
            TrainControlNetwork.tick(h.getLevel());check(SimurailTractionBackend.command(bogey,body).request()==0,"placement barrier inhibits traction");
            BlueprintReadiness.complete(session,BlueprintReadiness.Phase.PNEUMATIC);
            check(!PhysicalTraction.pressures(body).tractionReady(),"panels must finish too");
            BlueprintReadiness.complete(session,BlueprintReadiness.Phase.PANELS);
            TrainControlNetwork.tick(h.getLevel());check(SimurailTractionBackend.command(bogey,body).request()==1,"traction resumes after both restoration phases");
            body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(4,0,0),Blocks.AIR.defaultBlockState(),3);
            p=PhysicalTraction.pressures(body);check(p.valid()&&!p.tractionReady()&&p.masters()==0&&p.problem().contains("车厢"),"trailer-only body retains brakes without powered authority");
            check(!PhysicalTraction.pressures(neighbor).valid(),"other physical body never shares sources");
        }finally{remove(h,List.of(body,neighbor));}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=200)
    public static void pneumatic_blueprint_rotation_partial_and_generations(GameTestHelper h){
        var a=CouplingSmoke.body(h,2);var b=CouplingSmoke.body(h,5);var all=new ArrayList<ServerSubLevel>(List.of(a,b));
        boolean scheduled=false;
        try{
            for(var body:List.of(a,b))for(int x=0;x<=6;x++)body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(x,-1,0),Blocks.STONE.defaultBlockState(),3);
            var air=(AirBrakeBlockEntity)put(a,4,"railbrakes:l_auto_mv");air.applyBaseState(830.5,451.25,71.375,480.5);
            var ca=(PneumaticEndpointBlockEntity)put(a,6,"railbrakes:bp_connector");
            var cb=(PneumaticEndpointBlockEntity)put(b,6,"railbrakes:bp_connector");
            var car=(AirBrakeBlockEntity)put(b,4,"railbrakes:c_air_ci");car.applyBaseState(0,440.5,82.125,0);
            hose(air,Direction.NORTH,ca,Direction.SOUTH);hose(ca,Direction.NORTH,cb,Direction.SOUTH);hose(cb,Direction.NORTH,car,Direction.SOUTH);
            var origin=new Vec3(a.logicalPose().position().x(),a.logicalPose().position().y(),a.logicalPose().position().z());
            var original=SableBlueprint.load(SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(a.getUniqueId(),b.getUniqueId())).save());
            check(verifyLinks(List.of(a,b))==6,"source has three reciprocal hoses");
            SableBlueprint next=original;var copies=new ArrayList<List<ServerSubLevel>>();
            for(int i=0;i<3;i++){
                var pose=new dev.ryanhcode.sable.companion.math.Pose3d();pose.position().set(origin.x,origin.y,origin.z+20+i*20);pose.orientation().rotateY(Math.PI/2*i);
                var result=SableBlueprintPlacer.place(h.getLevel(),i==2?next:original,BlueprintPlacementPlan.forPose(i==2?next:original,pose));
                check(result.placedSubLevels()==2,"rotated placement recreated both bodies");
                var placed=result.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();all.addAll(placed);copies.add(placed);
                placed.forEach(RailBrakesIntegrationSmoke::retain);
                check(verifyLinks(placed)==6,"all hoses retained per placement");
                var copiedAir=placed.stream().flatMap(body->entities(body).stream()).filter(AutoLocomotiveAirBlockEntity.class::isInstance).map(AirBrakeBlockEntity.class::cast).findFirst().orElseThrow();
                check(copiedAir.getBcPressure()==71.375&&copiedAir.getBpPressure()==451.25,"blueprint preserves fractional pressures");
                var tag=copiedAir.saveWithFullMetadata(h.getLevel().registryAccess());copiedAir.loadWithComponents(tag,h.getLevel().registryAccess());
                check(copiedAir.getLinks().size()==1,"world NBT reload retains migrated hose");
                next=SableBlueprint.load(SableBlueprintExporter.exportSelected(h.getLevel(),new Vec3(pose.position().x,pose.position().y,pose.position().z),List.copyOf(result.subLevelUuidMap().values())).save());
            }
            var partial=SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(a.getUniqueId()));
            var result=SableBlueprintPlacer.place(h.getLevel(),partial,origin.add(30,0,0));
            var partialBodies=result.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();all.addAll(partialBodies);
            check(verifyLinks(partialBodies)==2,"partial blueprint keeps local hose and excludes external vehicle");
            remove(h,List.of(a,b));all.remove(a);all.remove(b);
            for(var copy:copies)check(verifyLinks(copy)==6,"copies remain connected after original removal");
            h.runAfterDelay(3,()->{
                try{for(var copy:copies){int count=verifyLinks(copy,true);check(count==6,"native endpoint registry resolves copied hoses after game ticks: "+count);}}
                catch(AssertionError failure){h.fail(failure.getMessage());return;}
                finally{remove(h,all);}
                h.succeed();
            });scheduled=true;
        }finally{if(!scheduled)remove(h,all);}
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void eot_float_reading_integer_vent_and_pressure_tick(GameTestHelper h){
        var body=CouplingSmoke.body(h,2);
        retain(body);
        for(int x=0;x<=6;x++)body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(x,-1,0),Blocks.STONE.defaultBlockState(),3);
        var air=(AirBrakeBlockEntity)put(body,4,"railbrakes:c_air_ci");air.applyBaseState(0,412.375,0,500);
        var eot=(EndOfTrainDetectorBlockEntity)put(body,6,"railbrakes:eot_detector");
        EndOfTrainDetectorBlockEntity.tick(eot.getLevel(),eot.getBlockPos(),eot.getBlockState(),eot);
        check(FloatSources.read(h.getLevel(),eot,"EOT_BP").value()==412.375,"EOT supplies continuous pressure");
        check(eot.getBlockState().getBlock() instanceof ModuleSinkTarget,"EOT integer command mixin loaded");
        var sink=(ModuleSinkTarget)eot.getBlockState().getBlock();
        check(sink.cable$applySinkSignal(eot.getLevel(),eot.getBlockPos(),"EOT_VENT",15),"integer vent command accepted");
        EndOfTrainDetectorBlockEntity.tick(eot.getLevel(),eot.getBlockPos(),eot.getBlockState(),eot);
        check(EndOfTrainNetwork.ventingAirNodes(h.getLevel()).contains(air),"EOT vents its own physical body's brake pipe");
        h.runAfterDelay(6,()->{
            try{
                check(air.getBpPressure()<412.375&&air.getBcPressure()>0,"real game/physics tick reduces BP and applies car cylinder: BP="+air.getBpPressure()+" BC="+air.getBcPressure()+" removed="+air.isRemoved()+" vent="+eot.isVentRequested());
                sink.cable$applySinkSignal(eot.getLevel(),eot.getBlockPos(),"EOT_VENT",0);
                EndOfTrainDetectorBlockEntity.tick(eot.getLevel(),eot.getBlockPos(),eot.getBlockState(),eot);
                check(!EndOfTrainNetwork.ventingAirNodes(h.getLevel()).contains(air),"vent reset closes exhaust");
            }catch(AssertionError failure){h.fail(failure.getMessage());return;}finally{remove(h,List.of(body));}
            h.succeed();
        });
    }
}
