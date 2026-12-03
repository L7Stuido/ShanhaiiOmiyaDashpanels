package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingSmoke.module;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.*;

@net.neoforged.fml.common.Mod("cab_scope_smoke")
@GameTestHolder("cab_scope_smoke") @PrefixGameTestTemplate(false)
public class CabScopeSmoke {
    @GameTest(template="empty",timeoutTicks=100,batch="operations_clock")
    public static void world_clock_and_immediate_departure(GameTestHelper h){
        var ops=new RailwayOperations();
        ops.tickWorld(0);check(ops.seconds()==21600,"sunrise clock");
        ops.tickWorld(18000);check(ops.seconds()==86400,"midnight advances service day");
        ops.tickWorld(18000);check(ops.seconds()==86400,"frozen daylight");
        var draft=ops.putRoute(JsonParser.parseString("""
                {"name":"Test","steps":[{"action":"ORIGIN","station":"A","offsetSeconds":0},
                {"action":"STOP","station":"B","offsetSeconds":3600,"departureOffsetSeconds":3660,"minimumDwell":60},
                {"action":"TERMINATE","station":"C","offsetSeconds":7200}]}
                """).getAsJsonObject());
        var route=ops.publish(draft.id(),draft.revision());
        var request=new JsonObject();
        request.addProperty("route",route.id().toString());request.addProperty("trainNumber","0001");
        request.addProperty("departureSecond",43200);
        var service=ops.putService(request);var run=ops.departNow(service.id());
        check(ops.departNow(service.id())==run && run.pathOnly && run.step==0 && !run.departureDue((long)ops.seconds()),"retry keeps one run and requires arrival");
        run.step=1;run.arrived=(long)ops.seconds();
        check(run.departureDue(run.arrived),"test skips timetable and dwell after arrival");
        run.pathOnly=false;check(!run.departureDue(run.arrived),"scheduled stop still waits");
        run.state="EMERGENCY";ops.controlRun(run.id,"depart-now");check(run.state.equals("EMERGENCY"),"immediate dispatch preserves emergency");
        var restored=RailwayOperations.load(ops.save(new CompoundTag(),h.getLevel().registryAccess()),h.getLevel().registryAccess());
        check(restored.runs().iterator().next().pathOnly,"mode survives restart");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100,batch="train_identity")
    public static void controller_recognizes_assigned_train(GameTestHelper h) throws Exception {
        var level=h.getLevel();
        var body=CouplingSmoke.body(h,2);
        var ops=RailwayOperations.get(level.getServer());
        UUID serviceId=null;
        try {
            var cab=module(panel(body,0),ReverserModules.TRAIN_CONTROL.get(),"cab",0);
            var route=ops.putRoute(JsonParser.parseString("""
                    {"name":"Identity fixture","steps":[{"action":"ORIGIN","station":"A","offsetSeconds":0},
                    {"action":"TERMINATE","station":"B","offsetSeconds":30}]}
                    """).getAsJsonObject());
            route=ops.publish(route.id(),route.revision());
            var request=new JsonObject();
            request.addProperty("route",route.id().toString());
            request.addProperty("trainNumber","0017");
            request.addProperty("departureSecond",75000);
            request.addProperty("requiredVehicle",body.getUniqueId().toString());
            serviceId=ops.putService(request).id();
            check(ops.nextAssignedNumber(UUID.randomUUID()).isEmpty(),"unassigned body cannot inherit another train's number");
            check(ControllerTrainIdentity.resolve(cab).number().equals("0017"),"bound service supplies the train number with leading zeroes");
            check(cab.trainNumber.get().isEmpty(),"live number must leave the override empty");
            cab.trainNumber.set("0008");
            check(ControllerTrainIdentity.resolve(cab).number().equals("0008"),"manual number has priority");
            cab.trainNumber.set("");
            ops.removeService(serviceId);
            check(ControllerTrainIdentity.resolve(cab).number().isEmpty(),"removing the service clears its live number");
            h.succeed();
        } finally {
            if(serviceId!=null)ops.removeService(serviceId);
            remove(level,body);
        }
    }

    @GameTest(template="empty",timeoutTicks=100,batch="train_rejoin")
    public static void external_body_survives_region_save_and_reopen(GameTestHelper h) throws Exception {
        // Same two stores, external directory, and slot as Sable 2.0.6 uses at [64, -96].
        var root=java.nio.file.Files.createTempDirectory(h.getLevel().getServer().getWorldPath(
                net.minecraft.world.level.storage.LevelResource.ROOT),"sable-region-");
        var dir=java.nio.file.Files.createDirectory(root.resolve("r.2.-3.r"));
        var payloadFile=root.resolve("r.2.-3.0.s/0.slvl");
        var legacy=dir.resolve("0.slvl");
        var data=root.resolve("r.2.-3.0.slvls");
        var index=root.resolve("r.2.-3.slvlr");
        var body=new CompoundTag();
        byte[] payload=new byte[1200000];
        new Random(104).nextBytes(payload);
        body.putByteArray("plot",payload);
        body.putString("display_name","02");
        var small=new CompoundTag();
        small.putIntArray("pointers",new int[]{0});
        try(var store=new dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile(data,dir)){
            store.write(0,body);
            check(java.nio.file.Files.isRegularFile(payloadFile),"body stored in its own external directory");
            java.nio.file.Files.move(payloadFile,legacy);
            check(body.equals(store.read(0)),"legacy external body remains readable before rewriting");
            try(var region=new dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile(index,dir)){
                region.write(0,small);
                check(java.nio.file.Files.isRegularFile(legacy),"saving holding chunk deleted legacy body at slot 0");
                body.putInt("revision",2);
                store.write(0,body);
                var largeIndex=new CompoundTag();
                largeIndex.putByteArray("fixture",Arrays.copyOf(payload,64000));
                region.write(0,largeIndex);
                check(largeIndex.equals(region.read(0)) && body.equals(store.read(0)),
                        "simultaneous external holding and body records at slot zero stay independent");
                region.write(0,null);
                check(java.nio.file.Files.isRegularFile(payloadFile),"clearing holding chunk deleted external body");
            }
            var emptyRegion=new dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile(index,dir);
            java.nio.file.Files.deleteIfExists(index);
            check(java.nio.file.Files.isRegularFile(payloadFile),"pruning empty region deleted external body");
        }
        try(var reloaded=new dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile(data,dir)){
            check(body.equals(reloaded.read(0)),"external train payload intact after reopen");
            reloaded.write(0,small);
            check(!java.nio.file.Files.exists(payloadFile) && small.equals(reloaded.read(0)),"owner cleans its copy, inline data supersedes legacy");
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100,batch="train_rejoin")
    public static void map_label_and_service_identity_after_reload(GameTestHelper h) throws Exception {
        var level=h.getLevel();
        var body=CouplingSmoke.body(h,2);
        var ops=RailwayOperations.get(level.getServer());
        var services=new ArrayList<UUID>();
        try{
            var panel=panel(body,0);
            var control=module(panel,ReverserModules.TRAIN_CONTROL.get(),"cab",0);
            control.trainName.set("02");
            var saved=panel.saveWithoutMetadata(level.registryAccess());
            panel.loadWithComponents(saved,level.registryAccess());
            CouplingPanels.observe(panel);
            var cab=(TrainControlModule)panel.getModule("cab");
            var draft=ops.putRoute(JsonParser.parseString("""
                    {"name":"Rejoin","steps":[{"action":"ORIGIN","station":"A","offsetSeconds":0},
                    {"action":"TERMINATE","station":"B","offsetSeconds":30}]}
                    """).getAsJsonObject());
            var route=ops.publish(draft.id(),draft.revision());
            var request=new JsonObject();request.addProperty("route",route.id().toString());
            request.addProperty("departureSecond",75000);
            for(var number:List.of("01","02")){
                request.addProperty("trainNumber",number);services.add(ops.putService(request).id());
            }
            var first=ops.departNow(services.get(0));var second=ops.departNow(services.get(1));
            first.controller=((ModuleIdentity)(Object)cab).moduleId();
            first.vehicle=UUID.randomUUID();
            check(ops.serviceNumberForAts("0002").equals("02"),"unique padded ATS matches published number");
            check(com.shanhaii.omiyadashpanels.operations.CabNavigation.matchingRun(level,cab)==second,
                    "same controller UUID on a different body cannot take over 01");
            if(net.neoforged.fml.ModList.get().isLoaded("simurail")){
                var views=new jp.omiyalab.omiyasignals.compat.simurail.SimurailIntegration().capture(level.getServer());
                check(views.stream().anyMatch(v->!v.atsActive() && v.name().equals("02") && v.trainNumber().equals("02")),
                        "reloaded standby train remains identifiable on the map");
            }
            first.vehicle=null;first.requiredVehicle=body.getUniqueId();
            check(com.shanhaii.omiyadashpanels.operations.CabNavigation.matchingRun(level,cab)==first,"legacy controller-only binding on assigned vehicle");
            first.requiredVehicle=null;first.vehicle=UUID.randomUUID();
            var reasons=ControllerTrainIdentity.pendingMatches(level.getServer());
            check(reasons.get(second.id.toString()).getAsString().contains("启用自动"),"identified standby cab explains waiting");
            var plot=body.getPlot().getEmbeddedLevelAccessor();
            var atsPos=new BlockPos(3,0,0);
            plot.setBlock(atsPos,jp.omiyalab.omiyasignals.block.OmiyaBlocks.ATS_RESPONDER.get().defaultBlockState(),3);
            var ats=(jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity)plot.getBlockEntity(atsPos);
            ats.onLoad();
            ats.setSettings("","",true,"02","");
            cab.trainName.set("");
            check(ats.trainNumber().equals("0002") && ControllerTrainIdentity.resolve(cab).number().equals("02"),
                    "active physical responder supplies the short timetable number");
            if(net.neoforged.fml.ModList.get().isLoaded("simurail")){
                new jp.omiyalab.omiyasignals.compat.simurail.SimurailIntegration().capture(level.getServer());
                cab.trainNumber.set("01");
                check(ControllerTrainIdentity.pendingMatches(level.getServer()).get(second.id.toString()).getAsString().contains("手填车次为 01"),
                        "reports conflict between the native ATS and the cab override");
            }
            first.vehicle=body.getUniqueId();cab.trainNumber.set("02");
            check(com.shanhaii.omiyadashpanels.operations.CabNavigation.matchingRun(level,cab)==first,
                    "a bound vehicle keeps its existing assignment");
            check(ControllerTrainIdentity.pendingMatches(level.getServer()).get(second.id.toString()).getAsString().contains("01"),
                    "waiting 02 names the occupying 01 service");
            var restored=RailwayOperations.load(ops.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            check(restored.runs().stream().anyMatch(r->r.id.equals(second.id)&&r.controller==null&&r.vehicle==null),
                    "unclaimed run survives reload");
            for(var number:List.of("2","0002")){
                request.addProperty("trainNumber",number);services.add(ops.putService(request).id());
                check(ops.serviceNumberForAts("0002").equals("0002"),"ambiguous short numbers and exact numbers keep original spelling");
            }
            ops.controlRun(first.id,"cancel");ops.controlRun(second.id,"cancel");
        }finally{
            for(UUID id:services)ops.removeService(id);
            remove(level,body);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=120,batch="cable_length")
    public static void cable_length_persistence_and_blueprint(GameTestHelper h) throws Exception {
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);
        try{
            var a=module(panel(body,0),ReverserModules.DUAL_COUPLING_SOCKET.get(),"a",0);
            var b=module(panel(body,1),ReverserModules.DUAL_COUPLING_SOCKET.get(),"b",0);
            a.tick(level,a.getParentPos(),a.parentBlockEntity.getBlockState());b.tick(level,b.getParentPos(),b.parentBlockEntity.getBlockState());
            CouplingNetworkSavedData.disconnect(level,a.port(0).reference());CouplingNetworkSavedData.disconnect(level,b.port(0).reference());
            check(CouplingNetworkSavedData.connect(level,a.port(0).reference(),b.port(0).reference()),"first wire");
            check(CouplingNetworkSavedData.connect(level,a.port(1).reference(),b.port(1).reference()),"second wire");
            double installed=CouplingNetworkSavedData.links(level).stream().filter(l->l.contains(a.port(0).reference())).findFirst().orElseThrow().installedLength();
            check(CouplingNetworkSavedData.adjustSlack(level,a.port(0),b.socketId(0),-1,1.25),"edit from first end");
            check(a.cableSlack(0)==1.25&&b.cableSlack(0)==1.25&&a.cableSlack(1)==-1,"two ends agree, other port unchanged");
            check(CouplingNetworkSavedData.adjustSlack(level,b.port(0),a.socketId(0),1.25,.5),"edit from other end");
            check(!CouplingNetworkSavedData.adjustSlack(level,a.port(0),b.socketId(0),1.25,2),"stale editor rejected");
            for(double bad:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,3.01})check(!CouplingNetworkSavedData.adjustSlack(level,a.port(0),b.socketId(0),.5,bad),"invalid slack rejected");
            check(!CouplingNetworkSavedData.adjustSlack(level,a.port(0),b.socketId(1),.5,1),"rewired peer rejected");
            check(CouplingNetworkSavedData.adjustSlack(level,a.port(1),b.socketId(1),-1,2.5),"independent second cable");
            var nbt=CouplingNetworkSavedData.get(level).save(new CompoundTag(),level.registryAccess());
            var load=CouplingNetworkSavedData.class.getDeclaredMethod("load",CompoundTag.class,net.minecraft.core.HolderLookup.Provider.class);load.setAccessible(true);
            var reload=(CouplingNetworkSavedData)load.invoke(null,nbt,level.registryAccess());
            check(reload.save(new CompoundTag(),level.registryAccess()).equals(nbt),"network NBT round trip");
            check(CouplingNetworkSavedData.links(level).stream().filter(l->l.contains(a.port(0).reference())).findFirst().orElseThrow().installedLength()==installed,"break distance unchanged");
            var origin=new net.minecraft.world.phys.Vec3(body.logicalPose().position().x(),body.logicalPose().position().y(),body.logicalPose().position().z());
            var blueprint=dev.rew1nd.sableschematicapi.blueprint.SableBlueprint.load(dev.rew1nd.sableschematicapi.blueprint.SableBlueprintExporter.exportSelected(level,origin,List.of(body.getUniqueId())).save());
            var result=dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer.place(level,blueprint,origin.add(0,0,10));
            var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            try{
                for(var id:result.subLevelUuidMap().values()){
                    var copy=container.getSubLevel(id);
                    var sockets=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream()).filter(m->m instanceof CouplingSocketModule&&CouplingPanels.body(m)==copy).map(m->(CouplingSocketModule)m).toList();
                    check(sockets.size()==2,"blueprint sockets restored");
                    for(var socket:sockets)check(socket.cableSlack(0)==.5&&socket.cableSlack(1)==2.5,"blueprint keeps both cable lengths");
                    check(CouplingNetworkSavedData.links(level).stream().filter(l->sockets.stream().anyMatch(soc->l.contains(soc.port(0).reference()))).allMatch(l->l.slack()==.5),"blueprint network keeps length");
                }
            }finally{for(var id:result.subLevelUuidMap().values())container.removeSubLevel(container.getSubLevel(id),dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
            System.out.println("CABLE_LENGTH_VERIFIED reciprocal dual stale invalid NBT blueprint unchanged_break_distance");
        }finally{dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=240,batch="copied_brake")
    public static void ctrl_pick_brake_pressure(GameTestHelper h) {
        var level=h.getLevel();var a=CouplingSmoke.body(h,2);var b=a;
        var bodies=List.of(a);bodies.forEach(RailBrakesIntegrationSmoke::retain);
        for(var body:bodies)for(int x=0;x<=7;x++)body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(x,-1,0),Blocks.STONE.defaultBlockState(),3);
        var original=end(level,a,0,Direction.NORTH);var target=end(level,b,1,Direction.SOUTH);
        var brake=module(original.panel,ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",10);
        CouplingControls.command(brake,8);
        // Ctrl+middle pick copies the entire block entity, including its native network id.
        var tag=original.panel.saveWithoutMetadata(level.registryAccess());
        target.panel.loadWithComponents(tag,level.registryAccess());
        target.panel.tick(level,target.panel.getBlockPos(),target.panel.getBlockState());
        var copied=(MNotchControllerModule)target.panel.getModule("brake");
        var master=(TrainControlModule)target.panel.getModule(original.controller.getName());
        target.panel.renameModule("brake","rear brake");
        target.panel.renameModule(master.getName(),"rear master");
        ((PanelNameAccess)target.panel).panelName("rear desk");
        CabBindings.get(level).remove(target.cab.seat);
        check(CabBindings.get(level).bind(level,target.cab.seat,target.panel.getBlockPos()),"rebind copied desk to opposite seat");
        var air=(cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)RailBrakesIntegrationSmoke.put(b,4,"railbrakes:l_auto_mv");
        RailBrakesIntegrationSmoke.put(b,6,"railbrakes:l_air_sg");
        b.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(7,0,0),Blocks.REDSTONE_BLOCK.defaultBlockState(),3);
        air.applyBaseState(850,500,0,500);
        var inputFace=cn.wanggong.railbrakes.block.AirBrakeBlock.getFront(air.getBlockState());
        check(CableNetworkManager.createConnection(level,brake.getParentPos(),air.getBlockPos(),Direction.UP,brake.getName(),"").isSuccess(),"original brake remains wired");
        check(CableNetworkManager.createConnection(level,copied.getParentPos(),air.getBlockPos(),inputFace,copied.getName(),"").isSuccess(),"rewire renamed copied brake on front face");
        CouplingControls.command(brake,0); // Inactive original must not keep the shared host braking.
        mode(level,h.absolutePos(new BlockPos(1,2,4)),master,15);
        TrainControlNetwork.tick(level);CouplingControls.command(copied,0);
        h.runAfterDelay(20,()->{
            try {
                check(CabOutputAuthority.outputAllowed(copied),"copied brake has cab authority status="+master.status());
                check(cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air)==15,"copied brake reaches actual input: "+cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air));
                check(air.getBpPressure()<500&&air.getBcPressure()>0,"copied brake builds pressure BP="+air.getBpPressure()+" BC="+air.getBcPressure());
                check(brake.getPosition()==0,"copied handle leaves original alone");
                System.out.println("CAB_COPY_BRAKE_VERIFIED BP="+air.getBpPressure()+" BC="+air.getBcPressure());
                CouplingControls.command(copied,8);
                double pressure=air.getBcPressure();
                h.runAfterDelay(100,()->{
                    try {
                        check(cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air)==0&&air.getBcPressure()<pressure,"copied brake releases pressure");
                        CableNetworkManager.get(level).removeConnectionInternal(level,copied.getParentPos(),air.getBlockPos(),inputFace,copied.getName(),"");
                        copiedBrakeFace(h,bodies,air,copied,0);
                    } catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
                });
            } catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
        });
    }
    private static void copiedBrakeFace(GameTestHelper h,List<ServerSubLevel> bodies,
            cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity air,MNotchControllerModule handle,int index) {
        if(index==Direction.values().length){
            System.out.println("CAB_COPY_SIX_FACES_VERIFIED renamed opposite_cab original_standby apply_release");
            RailBrakesIntegrationSmoke.remove(h,bodies);h.succeed();return;
        }
        var level=h.getLevel();var face=Direction.values()[index];
        air.applyBaseState(850,500,0,500);
        check(CableNetworkManager.createConnection(level,handle.getParentPos(),air.getBlockPos(),face,handle.getName(),"").isSuccess(),"wire face "+face);
        CouplingControls.command(handle,0);TrainControlNetwork.tick(level);
        h.runAfterDelay(8,()->{
            try {
                check(cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air)==15&&air.getBcPressure()>0&&air.getBpPressure()<500,
                        "copied brake pressure on "+face+": BP="+air.getBpPressure()+" BC="+air.getBcPressure());
                CableNetworkManager.get(level).removeConnectionInternal(level,handle.getParentPos(),air.getBlockPos(),face,handle.getName(),"");
                check(cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air)==0,"disconnect removes face "+face);
                copiedBrakeFace(h,bodies,air,handle,index+1);
            } catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
        });
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void cab_output_authority_and_copied_identity(GameTestHelper h) {
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);
        var front=end(level,body,0,Direction.NORTH);var rear=end(level,body,1,Direction.SOUTH);
        try {
            var enable=module(front.panel,ReverserModules.BLACKSWITCH.get(),"enable",9);
            var other=module(rear.panel,ReverserModules.BLACKSWITCH.get(),"enable",9);
            var auxiliary=module(front.panel,ReverserModules.BLACKSWITCH.get(),"aux",12);
            var lamp=module(front.panel,ReverserModules.MR_INDICATOR.get(),"probe",15);
            var clone=module(rear.panel,ReverserModules.MR_INDICATOR.get(),"probe",15);
            var copied=new CompoundTag();lamp.saveData(copied,level.registryAccess());clone.loadData(copied,level.registryAccess());
            check(((ModuleIdentity)(Object)lamp).moduleId().equals(((ModuleIdentity)(Object)clone).moduleId()),"Ctrl-pick preserves the copied NBT UUID");
            check(!ModuleInstanceKey.of(lamp).equals(ModuleInstanceKey.of(clone)),"copied panels have independent runtime/animation identities");
            var stable=ModuleInstanceKey.of(lamp);lamp.loadData(copied,level.registryAccess());
            check(stable.equals(ModuleInstanceKey.of(lamp)),"ordinary sync/reload preserves animation identity");
            var cables=CableNetworkManager.get(level);
            for(var pair:List.of(new Object[]{enable,front.controller},new Object[]{other,rear.controller})) {
                var sw=(BlackSwitchModule)pair[0];var controller=(TrainControlModule)pair[1];
                check(CableNetworkManager.createConnection(level,sw.getParentPos(),controller.getParentPos(),Direction.UP,sw.getName()+" - signal",controller.getName()+" - switch").name().equals("OK"),"wire local enable");
            }
            check(CableNetworkManager.createConnection(level,other.getParentPos(),lamp.getParentPos(),Direction.UP,other.getName()+" - signal",lamp.getName()).name().equals("OK"),"selector second device edge");
            check(CableNetworkManager.createConnection(level,auxiliary.getParentPos(),clone.getParentPos(),Direction.UP,auxiliary.getName()+" - signal",clone.getName()).name().equals("OK"),"auxiliary device edge");
            TrainControlNetwork.tick(level);
            check(TrainControlNetwork.locked(auxiliary)&&!TrainControlNetwork.locked(enable),"standby locks controls but leaves enable operable");
            CouplingControls.command(auxiliary,true);CouplingControls.command(front.power,3);CouplingControls.command(enable,true);
            cables.setSource(level,enable.getParentPos(),enable.getName()+" - signal",15);TrainControlNetwork.tick(level);
            check(front.controller.isTransmitter()&&front.controller.status()==TrainControlModule.WAITING,"high throttle must return to zero before enabling");
            check(!CabOutputAuthority.outputAllowed(auxiliary)&&!TrainControlNetwork.locked(front.power),"arming permits zeroing but suppresses output");
            CouplingControls.command(front.power,0);TrainControlNetwork.tick(level);
            check(front.controller.status()==TrainControlModule.TRANSMITTING&&rear.controller.status()==TrainControlModule.WAITING,"only selected cab active");
            check(cables.getModuleSinkSignal(clone.getParentPos(),clone.getName())==15,"active latching output propagated");
            CouplingControls.command(other,true);cables.setSource(level,other.getParentPos(),other.getName()+" - signal",15);TrainControlNetwork.tick(level);
            check(front.controller.status()==TrainControlModule.CONFLICT&&rear.controller.status()==TrainControlModule.CONFLICT,"both transmitters red/conflicting");
            check(cables.getModuleSinkSignal(lamp.getParentPos(),lamp.getName())==0,"inactive selector cannot leak through its second edge");
            check(cables.getModuleSinkSignal(clone.getParentPos(),clone.getName())==0&&auxiliary.getAnalog()==15,"conflict revokes cached output without destroying latch state");
            check(CabOutputAuthority.holdBrakes(level,front.controller.getParentPos()),"conflict preserves pneumatic brake state");
            CouplingControls.command(other,false);cables.setSource(level,other.getParentPos(),other.getName()+" - signal",0);TrainControlNetwork.tick(level);
            check(front.controller.status()==TrainControlModule.TRANSMITTING&&cables.getModuleSinkSignal(clone.getParentPos(),clone.getName())==15,"single cab recovers through live enable edge");
            CouplingControls.command(enable,false);cables.setSource(level,enable.getParentPos(),enable.getName()+" - signal",0);TrainControlNetwork.tick(level);
            check(cables.getModuleSinkSignal(clone.getParentPos(),clone.getName())==0&&CabOutputAuthority.holdBrakes(level,clone.getParentPos()),"both off removes outputs and holds brakes");
            // Native stripped-cable reads must obey the same authority.
            var embedded=body.getPlot().getEmbeddedLevelAccessor();var pos=new BlockPos(4,0,0);
            embedded.setBlock(pos,moth.boxxed.panels.index.PanelBlocks.STRIPPED_CABLE.get().defaultBlockState(),3);
            var stripped=(moth.boxxed.panels.content.cable.stripped.StrippedCableBlockEntity)embedded.getBlockEntity(pos);
            stripped.init();stripped.boundModule=auxiliary.getName()+" - signal";stripped.setNetwork(front.panel.getOrCreate().id);
            check(stripped.getBlockState().getSignal(stripped.getLevel(),stripped.getBlockPos(),Direction.UP)==0,"native redstone is gated");
            var airPos=new BlockPos(5,0,0);
            embedded.setBlock(airPos,BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:small_l_air")).defaultBlockState(),3);
            var air=(cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)embedded.getBlockEntity(airPos);
            air.applyBaseState(850,400,200,500);air.setIndependentPressure(150);
            cn.wanggong.railbrakes.AirBrakeNetwork.register(air);cn.wanggong.railbrakes.AirBrakeNetwork.tick(level);
            check(air.getIndependentPressure()>=150&&air.getBpPressure()<=400.01,"zeroed controls do not release existing brake pressures");
            System.out.println("CAB_OUTPUT_VERIFIED dual_conflict cached_revoke enable_edge zero_interlock native_redstone brake_hold ctrl_pick_identity");
        } finally {remove(level,body);}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void unbound_panel_manual_output(GameTestHelper h) {
        var level = h.getLevel();
        var body = CouplingSmoke.body(h, 2);
        try {
            var front = end(level, body, 0, Direction.NORTH);
            var auxiliary = panel(body, 1);
            var lightSwitch = module(auxiliary, ReverserModules.BLACKSWITCH.get(), "lights", 0);
            var lamp = module(front.panel, ReverserModules.MR_INDICATOR.get(), "lamp", 12);
            var channel = lightSwitch.getName() + " - signal";
            check(CableNetworkManager.createConnection(level, lightSwitch.getParentPos(), lamp.getParentPos(),
                    Direction.UP, channel, lamp.getName()).isSuccess(), "wire independent switch");
            check(!TrainControlNetwork.locked(lightSwitch), "unbound switch available before arbitration");
            TrainControlNetwork.tick(level);
            check(!TrainControlNetwork.locked(lightSwitch) && TrainControlNetwork.locked(front.power),
                    "only bound driving controls wait for cab authority");
            lightSwitch.onUse(level, Interaction196Smoke.player(level));
            TrainControlNetwork.tick(level);
            var cables = CableNetworkManager.get(level);
            check(cables.getModuleSinkSignal(lamp.getParentPos(), lamp.getName()) == 15, "manual switch drives its wired lamp");
            mode(level, front.panel.getBlockPos().above(2), front.controller, 15);
            TrainControlNetwork.tick(level);
            check(front.controller.status() == TrainControlModule.TRANSMITTING
                    && !TrainControlNetwork.view(level, front.controller).source().contains(lightSwitch)
                    && !TrainControlNetwork.locked(lightSwitch), "independent switch stays manual with active cab");
            mode(level, front.panel.getBlockPos().above(2), front.controller, 0);
            var bindings = CabBindings.get(level);
            check(bindings.bind(level, front.cab.seat, auxiliary.getBlockPos()), "bind auxiliary panel");
            TrainControlNetwork.tick(level);
            check(TrainControlNetwork.locked(lightSwitch) && cables.getModuleSinkSignal(lamp.getParentPos(), lamp.getName()) == 0,
                    "binding revokes cached manual output in standby");
            bindings.remove(auxiliary.getBlockPos());
            TrainControlNetwork.tick(level);
            check(!TrainControlNetwork.locked(lightSwitch) && cables.getModuleSinkSignal(lamp.getParentPos(), lamp.getName()) == 15,
                    "unbinding restores manual output without retoggling the switch");
        } finally { remove(level, body); }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void standalone_bench_compatibility(GameTestHelper h){
        CouplingSmoke.sockets_and_control(h);
    }
    record End(AbstractPanelBlockEntity panel,TrainControlModule controller,MNotchControllerModule power,
                       KeyedReverserModule reverser,CabBindings.Cab cab) {}
    static End end(ServerLevel level,ServerSubLevel body,int x,Direction forward){
        var panel=panel(body,x);
        var c=module(panel,ReverserModules.TRAIN_CONTROL.get(),"master-"+x,6);
        var power=module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",0);
        var reverse=module(panel,ReverserModules.KEYED_REVERSER.get(),"reverse",3);
        reverse.setItem(0,ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
        var pos=new BlockPos(x+2,0,0);
        body.getPlot().getEmbeddedLevelAccessor().setBlock(pos,BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:white_seat")).defaultBlockState(),3);
        var seat=panel.getBlockPos().offset(2,0,0);
        var bindings=CabBindings.get(level);bindings.remove(seat);
        check(bindings.bind(level,seat,panel.getBlockPos()),"bind cab");
        var cab=bindings.at(seat);cab.forward=forward;
        return new End(panel,c,power,reverse,cab);
    }
    static void mode(ServerLevel level,BlockPos source,TrainControlModule c,int value){
        channel(level,source,c,"switch",value);
    }
    static void channel(ServerLevel level,BlockPos source,TrainControlModule c,String channel,int value){
        level.setBlockAndUpdate(source,(value>0?Blocks.REDSTONE_BLOCK:Blocks.STONE).defaultBlockState());
        CableNetworkManager.createConnection(level,source,c.getParentPos(),Direction.UP,CableNetworkManager.WORLD_CHANNEL,c.getName()+" - "+channel);
        CableNetworkManager.trySetSignalAt(level,source,CableNetworkManager.WORLD_CHANNEL,value);
        CableNetworkManager.get(level).flushPendingGraphRebuild(level);
    }
    private static ServerPlayer driver(ServerLevel level,End end){
        var fake=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"CabConnection"));
        var player=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"CabScopeDriver"),ClientInformation.createDefault());
        player.connection=fake.connection;
        var seat=new SeatEntity(level);seat.setPos(end.cab.seat.getX()+.5,end.cab.seat.getY(),end.cab.seat.getZ()+.5);
        level.addFreshEntity(seat);player.startRiding(seat,true);ControlSessions.pollSeat(player);
        end.cab.editors.add(player.getUUID());
        return player;
    }
    private static void removeDriver(ServerPlayer player){
        var seat=player.getVehicle();ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
        player.stopRiding();if(seat!=null)seat.discard();
    }
    private static void remove(ServerLevel level,ServerSubLevel... bodies){
        PhysicalTraction.clear();
        for(var body:bodies){
            for(var cab:List.copyOf(CabBindings.get(level).all()))if(body.getUniqueId().equals(cab.body))CabBindings.get(level).remove(cab.seat);
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void seat_driver_changes(GameTestHelper h) {
        var level=h.getLevel(); var body=CouplingSmoke.body(h,2);
        var front=end(level,body,0,Direction.NORTH);var rear=end(level,body,1,Direction.SOUTH);
        var player=driver(level,front);
        try{
            level.addNewPlayer(player);
            check(front.controller.currentDriver().equals("CabScopeDriver") && rear.controller.currentDriver().isEmpty(),"only occupied end reports driver");
            removeDriver(player);
            check(front.controller.currentDriver().isEmpty(),"dismount clears driver without rewriting vehicle settings");
        }finally{
            level.removePlayerImmediately(player,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            remove(level,body);
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void multiple_cabs_direction_and_traction(GameTestHelper h){
        var level=h.getLevel();var a=CouplingSmoke.body(h,2);var b=CouplingSmoke.body(h,8);var c=CouplingSmoke.body(h,14);
        var tx=end(level,a,0,Direction.NORTH);var txRear=end(level,a,1,Direction.SOUTH);
        var rx=end(level,b,0,Direction.NORTH);var rxRear=end(level,b,1,Direction.SOUTH);var single=end(level,c,0,Direction.NORTH);
        c.logicalPose().orientation().rotateY(Math.PI);
        c.updateLastPose();
        var player=driver(level,tx);
        try{
            var out=module(tx.panel,ReverserModules.COUPLING_SOCKET.get(),"socket",10);
            var in=module(rx.panel,ReverserModules.COUPLING_SOCKET.get(),"socket",10);
            var next=module(rxRear.panel,ReverserModules.COUPLING_SOCKET.get(),"next",10);
            var last=module(single.panel,ReverserModules.COUPLING_SOCKET.get(),"socket",10);
            check(CouplingNetworkSavedData.connect(level,CouplingEndpointReference.of(out),CouplingEndpointReference.of(in)),"first body link");
            check(CouplingNetworkSavedData.connect(level,CouplingEndpointReference.of(next),CouplingEndpointReference.of(last)),"second body link");
            mode(level,h.absolutePos(new BlockPos(1,2,4)),tx.controller,15);
            var left=module(tx.panel,ReverserModules.BLACKSWITCH.get(),"左侧车门",7);
            var right=module(tx.panel,ReverserModules.BLACKSWITCH.get(),"右侧车门",8);
            var otherEndLeft=module(txRear.panel,ReverserModules.BLACKSWITCH.get(),"左侧车门",7);
            var oneSided=module(tx.panel,ReverserModules.BLACKSWITCH.get(),"左侧开门2",9);
            var missingPeer=module(single.panel,ReverserModules.BLACKSWITCH.get(),"右侧开门2",9);
            var alignedLeft=module(rx.panel,ReverserModules.BLACKSWITCH.get(),"左侧车门",7);
            var rearLeft=module(rxRear.panel,ReverserModules.BLACKSWITCH.get(),"左侧车门",7);
            var flippedLeft=module(single.panel,ReverserModules.BLACKSWITCH.get(),"左侧车门",7);
            var flippedRight=module(single.panel,ReverserModules.BLACKSWITCH.get(),"右侧车门",8);
            var doorLamp=module(txRear.panel,ReverserModules.MR_INDICATOR.get(),"door probe",15);
            var cables=CableNetworkManager.get(level);
            check(CableNetworkManager.createConnection(level,right.getParentPos(),doorLamp.getParentPos(),Direction.UP,
                    "右侧车门 - signal",doorLamp.getName()).name().equals("OK"),"wire physical right door output");
            var worldA=a.getPlot().getEmbeddedLevelAccessor();
            var cablePos=new BlockPos(4,0,0);
            worldA.setBlock(cablePos,moth.boxxed.panels.index.PanelBlocks.STRIPPED_CABLE.get().defaultBlockState(),3);
            var stripped=(moth.boxxed.panels.content.cable.stripped.StrippedCableBlockEntity)worldA.getBlockEntity(cablePos);
            stripped.init();stripped.boundModule="右侧车门 - signal";stripped.setNetwork(tx.panel.getOrCreate().id);
            CouplingControls.command(left,true);
            CouplingControls.command(oneSided,true);
            CouplingControls.command(tx.reverser,1);CouplingControls.command(rxRear.reverser,-1);
            TrainControlNetwork.tick(level);
            check(tx.controller.status()==TrainControlModule.TRANSMITTING&&txRear.controller.status()==TrainControlModule.WAITING,"multiple controllers on transmitter body do not conflict");
            check(rx.controller.status()==TrainControlModule.RECEIVING&&rxRear.controller.status()==TrainControlModule.WAITING,"same-direction receiving cab selected");
            check(rx.reverser.getPosition()==1&&rxRear.reverser.getPosition()==0&&single.reverser.getPosition()==-1,"double cab forward / inactive neutral / single opposite reverse");
            check(alignedLeft.getAnalog()==15 && flippedLeft.getAnalog()==0 && flippedRight.getAnalog()==15,
                    "forward maps left to physical right on a rotated car");
            check(missingPeer.getAnalog()==15 && TrainControlMonitor.page(single.controller,UUID.randomUUID(),false,0,false,0,16,"右侧开门2")
                    .rows().getFirst().match().equals("controlled"),"monitor resolves a door with only the opposite named source");
            check(cables.getModuleSinkSignal(doorLamp.getParentPos(),doorLamp.getName())==0,"leading car forward right door off");
            CouplingControls.command(left,false);CouplingControls.command(right,true);TrainControlNetwork.tick(level);
            check(flippedLeft.getAnalog()==15 && flippedRight.getAnalog()==0 && alignedLeft.getAnalog()==0,
                    "right command maps across rotated car and clears previous side");
            CouplingControls.command(left,true);CouplingControls.command(right,false);TrainControlNetwork.tick(level);
            CouplingControls.command(tx.power,3);TrainControlNetwork.tick(level);
            check(rx.power.getPosition()==3&&single.power.getPosition()==3&&rxRear.power.getPosition()==0,"only selected cab gets traction");
            var isolation=h.absolutePos(new BlockPos(1,2,10));
            channel(level,isolation,rx.controller,"isolate",15);TrainControlNetwork.tick(level);
            check(rx.controller.status()==TrainControlModule.ISOLATED && !TrainControlNetwork.locked(rx.power),"isolated cab accepts local handles");
            CouplingControls.command(rx.power,1);CouplingControls.command(tx.power,4);TrainControlNetwork.tick(level);
            check(rx.power.getPosition()==1 && single.power.getPosition()==4,"isolated middle car does not interrupt through trainline");
            channel(level,isolation,rx.controller,"isolate",0);TrainControlNetwork.tick(level);
            check(rx.controller.status()==TrainControlModule.RECEIVING && rx.power.getPosition()==4,"rejoin uses live leading cab value");
            int remotePower=rx.power.getAnalog();CouplingControls.command(rx.power,5);
            check(CabOutputAuthority.publishedSignal(rx.power,rx.power.getName(),rx.power.getAnalog())==remotePower,"local/script mutation cannot replace the remote publication snapshot");
            TrainControlNetwork.tick(level);
            var view=TrainControlNetwork.view(level,rx.controller);
            check(view.controllable().contains(rx.power)&&!view.controllable().contains(rxRear.power),"each controller owns only its seat panels");
            var unresolvedDoorView=new TrainControlNetwork.View(view.local(),view.source(),view.controllable(),
                    view.modeSelectors(),view.transmitter(),view.vehicles(),0);
            check(TrainControlMonitor.peerModules(alignedLeft,unresolvedDoorView,false).contains(left)
                    &&TrainControlMonitor.match(alignedLeft,unresolvedDoorView,false,rx.controller.status()).equals("door_direction_unknown"),
                    "monitor reports an available door source while physical heading is unresolved");
            var rows=TrainControlMonitor.page(rx.controller,UUID.randomUUID(),false,0,false,0,32,"power").rows();
            check(rows.stream().filter(row->row.match().equals("other_cab")).count()==1
                    &&rows.stream().filter(row->row.match().equals("controlled")).count()==1,"other cab is grey instead of a name conflict");
            check(rows.stream().filter(row->row.match().equals("other_cab"))
                    .allMatch(row->!row.peer().getString().contains("无对应元件")),
                    "monitor still shows a same-name source for an unbound opposite cab");
            check(TrainControlNetwork.locked(rxRear.power),"inactive cab cannot issue local commands");
            CouplingControls.command(tx.power,0);CouplingControls.command(tx.reverser,-1);TrainControlNetwork.tick(level);
            check(rx.reverser.getPosition()==0&&rxRear.reverser.getPosition()==1&&single.reverser.getPosition()==1,"reversing chooses the other cab and maps single cab direction");
            check(alignedLeft.getAnalog()==0 && rearLeft.getAnalog()==15 && flippedLeft.getAnalog()==15 && flippedRight.getAnalog()==0,
                    "reverse switches receiving end and clears the previous door latches");
            check(missingPeer.getAnalog()==0 && CabOutputAuthority.publishedSignal(oneSided,"左侧开门2 - signal",15)==0,
                    "missing opposite source clears old command and cannot energize the wrong wire");
            check(left.getAnalog()==15 && right.getAnalog()==0 && cables.getModuleSinkSignal(doorLamp.getParentPos(),doorLamp.getName())==15
                    && CabOutputAuthority.publishedSignal(left,"左侧车门 - signal",15)==0
                    && CabOutputAuthority.publishedFloat(right,"右侧车门 - signal",0)==1
                    && stripped.getBlockState().getSignal(stripped.getLevel(),stripped.getBlockPos(),Direction.UP)==15,
                    "leading cab routes integer and float outputs without overwriting the driver's controls");
            CouplingControls.command(tx.reverser,0);TrainControlNetwork.tick(level);
            check(rxRear.controller.status()==TrainControlModule.RECEIVING&&rxRear.reverser.getPosition()==0,"neutral retains the selected cab");
            check(flippedLeft.getAnalog()==15 && flippedRight.getAnalog()==0 && cables.getModuleSinkSignal(doorLamp.getParentPos(),doorLamp.getName())==15,
                    "neutral retains the last door direction while stopped");
            b.logicalPose().orientation().rotateY(Math.toRadians(60));b.updateLastPose();
            c.logicalPose().orientation().rotateY(Math.toRadians(120));c.updateLastPose();
            TrainControlNetwork.tick(level);
            check(flippedLeft.getAnalog()==15 && flippedRight.getAnalog()==0,
                    "door side follows adjacent cars around a 120-degree bend");
            b.logicalPose().orientation().rotateY(Math.toRadians(-60));b.updateLastPose();
            c.logicalPose().orientation().rotateY(Math.toRadians(-120));c.updateLastPose();
            var directionTag=new CompoundTag();
            tx.controller.saveData(directionTag,level.registryAccess());
            var restored=ReverserModules.TRAIN_CONTROL.get().create(0,0);
            restored.loadData(directionTag,level.registryAccess());
            check(restored.rememberTravelSign(0)==-1,"neutral retains heading across a save and reload");
            mode(level,h.absolutePos(new BlockPos(1,2,4)),tx.controller,0);
            var rearEnable=h.absolutePos(new BlockPos(5,2,8));
            mode(level,rearEnable,txRear.controller,15);
            TrainControlNetwork.tick(level);
            check(txRear.controller.status()==TrainControlModule.TRANSMITTING,"rear driving end selected, front/rear status "
                    +tx.controller.status()+"/"+txRear.controller.status());
            CouplingControls.command(txRear.reverser,1);CouplingControls.command(otherEndLeft,true);TrainControlNetwork.tick(level);
            check(txRear.controller.status()==TrainControlModule.TRANSMITTING && flippedLeft.getAnalog()==15
                    && flippedRight.getAnalog()==0 && rearLeft.getAnalog()==15,
                    "rear cab forward: rotated left/right and selected receiver left = "
                            +flippedLeft.getAnalog()+"/"+flippedRight.getAnalog()+"/"+rearLeft.getAnalog());
            mode(level,rearEnable,txRear.controller,0);
            mode(level,h.absolutePos(new BlockPos(1,2,4)),tx.controller,15);
            TrainControlNetwork.tick(level);
            System.out.println("CAB_DOORS_VERIFIED forward reverse neutral rotated_car curve change_ends missing_peer monitor drive stripped float reload");

            // Actual SimuRail commands must have one writer despite two total controllers.
            if(net.neoforged.fml.ModList.get().isLoaded("simurail")){
                var world=b.getPlot().getEmbeddedLevelAccessor();
                world.setBlock(new BlockPos(4,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState(),3);
                world.setBlock(new BlockPos(5,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:small_l_air")).defaultBlockState(),3);
                var air=(cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)world.getBlockEntity(new BlockPos(5,0,0));
                air.applyBaseState(850,500,0,500);
                var bogey=(com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity)world.getBlockEntity(new BlockPos(4,0,0));
                PhysicalTraction.saveSharedConfiguration(rx.controller,TractionSettings.DEFAULT.withMode(TractionSettings.Mode.FULL),rx.controller.vehicleParameters());
                CouplingControls.command(tx.reverser,-1);TrainControlNetwork.tick(level);
                CouplingControls.command(tx.power,2);
                for(int i=0;i<4;i++){
                    TrainControlNetwork.tick(level);var command=SimurailTractionBackend.command(bogey,b);
                    check(command!=null&&command.request()==.4&&command.direction()==1&&command.forwardZ()==1,"standby controller cannot overwrite active rear cab physics");
                }
                mode(level,h.absolutePos(new BlockPos(9,2,4)),rx.controller,15);TrainControlNetwork.tick(level);
                check(tx.controller.status()==TrainControlModule.CONFLICT&&SimurailTractionBackend.command(bogey,b).request()==0,"competing transmitters still cut traction");
            }
            CouplingNetworkSavedData.disconnect(level,CouplingEndpointReference.of(out));
            CouplingNetworkSavedData.disconnect(level,CouplingEndpointReference.of(next));
            System.out.println("CAB_SCOPE_VERIFIED dual_forward single_reverse neutral end_switch physics_single_writer");
        }finally{removeDriver(player);remove(level,a,b,c);}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void shared_parameters_names_disconnect_and_persistence(GameTestHelper h)throws Exception{
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var foreign=CouplingSmoke.body(h,8);
        var front=end(level,body,0,Direction.NORTH);var rear=end(level,body,1,Direction.SOUTH);var other=end(level,foreign,0,Direction.NORTH);
        var player=driver(level,front);
        try{
            check(!CabBindings.get(level).bind(level,rear.cab.seat,front.panel.getBlockPos()),"cross-cab double binding rejected");
            ((PanelNameAccess)front.panel).panelName("一端仪表台");
            var savedPanel=front.panel.saveWithFullMetadata(level.registryAccess());
            ((PanelNameAccess)front.panel).panelName("");front.panel.loadWithComponents(savedPanel,level.registryAccess());
            check(((PanelNameAccess)front.panel).panelName().equals("一端仪表台"),"panel name persists");
            // Reloading a panel replaces module instances; use the current modules for the GUI packet.
            var controller=(TrainControlModule)front.panel.getModule(front.controller.getName());
            CouplingPanels.observe(front.panel);TrainControlNetwork.tick(level);
            TrainControlMonitor.open(player,controller);
            var sessionsField=TrainControlMonitor.class.getDeclaredField("SESSIONS");sessionsField.setAccessible(true);
            var session=((Map<?,?>)sessionsField.get(null)).get(player.getUUID());
            var tokenField=session.getClass().getDeclaredField("token");tokenField.setAccessible(true);var token=(UUID)tokenField.get(session);
            var settings=new TractionSettings(false,7000,350,210,190,3,.3,4);
            var parameters=new TrainControlModule.VehicleParameters("K12","同步列车","司机","blue","power","","reverse","",2,.7,"主控一端");
            TrainControlMonitor.vehicle(player,new TractionPackets.Edit(token,controller.tractionRevision(),true,false,settings,parameters));
            check(controller.getName().equals("主控一端")&&rear.controller.getName().equals("master-1"),"only the edited controller is renamed");
            check(rear.controller.traction().equals(settings)&&rear.controller.vehicleParameters().equals(parameters.withModuleName("master-1")),"vehicle/audio/automatic mappings synchronize to other cab");
            check(rear.controller.tractionRevision()==controller.tractionRevision(),"all controllers share the revision");
            check(!other.controller.traction().equals(settings),"another body is not synchronized");
            // A stale editor at the opposite end cannot overwrite the latest shared profile.
            int oldRevision=rear.controller.tractionRevision();
            var revised=settings.withMode(TractionSettings.Mode.HALF);
            PhysicalTraction.saveSharedConfiguration(rear.controller,revised,rear.controller.vehicleParameters());
            var lastRequest=session.getClass().getDeclaredField("lastVehicleRequest");lastRequest.setAccessible(true);lastRequest.setLong(session,Long.MIN_VALUE);
            TrainControlMonitor.vehicle(player,new TractionPackets.Edit(token,oldRevision,true,false,settings,parameters));
            check(controller.traction().equals(revised)&&rear.controller.traction().equals(revised),"stale save cannot overwrite either end");
            PhysicalTraction.saveSharedConfiguration(controller,settings,parameters);
            var tag=new CompoundTag();rear.controller.saveData(tag,level.registryAccess());
            var restored=ReverserModules.TRAIN_CONTROL.get().create(0,0);restored.loadData(tag,level.registryAccess());
            check(restored.traction().equals(settings)&&restored.vehicleParameters().equals(rear.controller.vehicleParameters()),"shared configuration survives reload");
            var before=rear.controller.tractionRevision();
            var fresh=module(rear.panel,ReverserModules.TRAIN_CONTROL.get(),"fresh",12);
            TrainControlNetwork.tick(level);
            check(fresh.traction().equals(settings)&&fresh.tractionRevision()>before,"new controller inherits vehicle profile and invalidates old drafts");
            check(controller.status()==TrainControlModule.CONFLICT,"two controllers claiming the same cab still conflict");
            rear.panel.removeModule("fresh");
            var list=TrainControlMonitor.page(controller,token,false,0,false,true,0,32,"");
            check(list.panelRows().size()==1&&list.panelRows().getFirst().name().equals("一端仪表台"),"bound-panel page identifies only this cab");
            // Disconnect the owning panel through the server session, after its anti-spam interval.
            var last=session.getClass().getDeclaredField("lastQuery");last.setAccessible(true);last.setLong(session,level.getGameTime()-3);
            TrainControlMonitor.disconnect(player,new TrainControlPackets.Disconnect(token,0,front.cab.panels.getFirst().id()));
            TrainControlNetwork.tick(level);
            check(TrainControlNetwork.view(level,controller).controllable().isEmpty(),"disconnected controller cannot control the remaining vehicle");
            check(TrainControlMonitor.page(controller,token,false,0,false,0,32,"power").rows().stream().allMatch(row->row.match().equals("other_cab")),"unbound modules are grey");
            System.out.println("CAB_SHARED_VERIFIED save_packet body_isolation names revisions reload disconnect");
        }finally{removeDriver(player);remove(level,body,foreign);}
        h.succeed();
    }
}
