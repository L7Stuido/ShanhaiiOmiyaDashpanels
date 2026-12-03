package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import jp.omiyalab.omiyasignals.rail.AtsPulseService;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class AutomaticOperationsSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void ats_pulse_and_restart(GameTestHelper h){
        var ats=new AtsPulseService();
        check(!ats.sample(new TrainSignal("red",9),10),"restrictive startup must not pulse");
        check(!ats.sample(new TrainSignal("clear",0),11),"clear transition stays low");
        check(ats.sample(new TrainSignal("next-red",6),12),"entering restrictive section pulses");
        check(ats.sample(new TrainSignal("next-red",6),12),"same-tick callers share pulse");
        check(ats.sample(new TrainSignal("next-red",6),13)&&!ats.sample(new TrainSignal("next-red",6),14),"pulse lasts exactly two ticks");
        var n=new CompoundTag();ats.save(n);var restored=new AtsPulseService();restored.load(n);
        check(!restored.sample(new TrainSignal("next-red",9),50),"restart never replays an already entered section");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void loops_conflicts_and_recovery(GameTestHelper h){
        var ops=new RailwayOperations();var request=JsonParser.parseString("{\"name\":\"Loop\",\"steps\":[{\"action\":\"ORIGIN\",\"station\":\"A\",\"offsetSeconds\":0},{\"action\":\"LOOP\",\"station\":\"A\",\"offsetSeconds\":30,\"loopTo\":0}]}").getAsJsonObject();
        var draft=ops.putRoute(request);var r=ops.publish(draft.id(),draft.revision());
        request.addProperty("id",r.id().toString());request.addProperty("expectedRevision",draft.revision());
        try{ops.putRoute(request);throw new AssertionError("stale route overwrote publication");}catch(RailwayOperations.RevisionConflict expected){}
        var service=new JsonObject();service.addProperty("route",r.id().toString());service.addProperty("trainNumber","001");service.addProperty("departureSecond",21600);service.addProperty("maxCycles",2);service.addProperty("minimumCycleInterval",60);ops.putService(service);ops.tick();
        var future=new JsonObject();future.addProperty("route",r.id().toString());future.addProperty("trainNumber","DEPOT");future.addProperty("departureSecond",21900);
        var plannedService=ops.putService(future);
        var ready=ops.prepareNext("depot",null);
        check(ready!=null && ready.departure>ops.seconds() && ready.step==0,"enabled automatic cab can collect a future service before departure");
        check(ops.prepareNext("depot",null)==null,"approach to origin cannot dispatch twice");
        ops.controlRun(ready.id,"cancel");ops.removeService(plannedService.id());ops.pruneCompleted(0);
        var run=ops.runs().iterator().next();run.state="FAULT";
        check(!ops.completeAction(run.id,run.actionId(),0),"fault cannot be completed by an adapter");
        ops.controlRun(run.id,"resume");var first=run.actionId();check(ops.completeAction(run.id,first,0),"explicit recovery permits verified action");
        run.state="DWELL";ops.completeAction(run.id,run.actionId(),1);check(run.cycle==1&&run.cycleOffset>=60,"loop interval applied");
        run.state="DWELL";check(!ops.completeAction(run.id,first,0),"previous-cycle action ID cannot complete new cycle");
        run.reversalTarget=-1;run.operationStage="COCKS_CLOSE";
        var restored=RailwayOperations.load(ops.save(new CompoundTag(),h.getLevel().registryAccess()),h.getLevel().registryAccess());var loaded=restored.runs().iterator().next();
        check(loaded.reversalTarget==-1&&loaded.operationStage.equals("COCKS_CLOSE"),"restart retains desired direction and coupling phase");
        restored.controlRun(loaded.id,"pause");check(!restored.completeAction(loaded.id,loaded.actionId(),0),"paused run cannot advance");restored.controlRun(loaded.id,"resume");
        restored.completeAction(loaded.id,loaded.actionId(),0);loaded.state="DWELL";restored.completeAction(loaded.id,loaded.actionId(),1);check(loaded.state.equals("COMPLETE"),"finite cycle count terminates");
        restored.tickWorld(0);for(int i=0;i<5;i++)restored.tick();check(restored.runs().size()==1,"clock rewind cannot duplicate a departure");
        check(CabNavigation.number(" 001a ").equals("001A"),"train-number normalization preserves leading zeroes");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void ticket_lifecycle_and_restart(GameTestHelper h)throws Exception{
        var ops=RailwayOperations.get(h.getLevel().getServer());
        var request=JsonParser.parseString("{\"name\":\"Tickets\",\"steps\":[{\"action\":\"ORIGIN\",\"station\":\"A\",\"offsetSeconds\":0},{\"action\":\"TERMINATE\",\"station\":\"B\",\"offsetSeconds\":60}]}").getAsJsonObject();
        var route=ops.putRoute(request);route=ops.publish(route.id(),route.revision());var service=new JsonObject();
        service.addProperty("route",route.id().toString());service.addProperty("trainNumber","TICKET-FIXTURE");service.addProperty("departureSecond",21600);service.addProperty("effectiveDay",0);var svc=ops.putService(service);ops.tick();
        var run=ops.runs().stream().filter(r->r.service.equals(svc.id())).findFirst().orElseThrow();
        run.controller=java.util.UUID.randomUUID();run.vehicle=java.util.UUID.randomUUID();run.dimension=h.getLevel().dimension().location().toString();
        run.loadingChunks.add(new net.minecraft.world.level.ChunkPos(h.absolutePos(net.minecraft.core.BlockPos.ZERO)).toLong());
        run.lastObserved=21600;run.lastSpeed=1;run.state="RUNNING";
        var active=OperationalChunkTickets.class.getDeclaredField("ACTIVE");active.setAccessible(true);
        OperationalChunkTickets.tick(h.getLevel().getServer());check(!((java.util.Map<?,?>)active.get(null)).isEmpty(),"server operation installs real tickets without players");
        ops.controlRun(run.id,"pause");check(OperationalChunkTickets.shouldRetain(run),"pause keeps moving vehicle loaded");
        run.lastSpeed=0;OperationalChunkTickets.tick(h.getLevel().getServer());check(((java.util.Map<?,?>)active.get(null)).isEmpty(),"confirmed stopped pause releases actual tickets");
        run.operationStage="CHARGE";run.endsSecured=false;check(OperationalChunkTickets.shouldRetain(run),"remote brake confirmation required before unloading coupling operation");
        run.endsSecured=true;check(!OperationalChunkTickets.shouldRetain(run),"both secured ends allow paused unload");
        var restored=RailwayOperations.load(ops.save(new CompoundTag(),h.getLevel().registryAccess()),h.getLevel().registryAccess());var copy=restored.runs().stream().filter(r->r.id.equals(run.id)).findFirst().orElseThrow();
        check(OperationalChunkTickets.shouldRetain(copy)&&copy.lastObserved<0&&!copy.endsSecured,"restart reacquires observation tickets instead of trusting saved pressure or speed");
        ops.controlRun(run.id,"cancel");run.lastSpeed=1;check(ops.pruneCompleted(0)==0,"moving cancellation cannot be pruned and lose its loading lease");
        run.operationStage="";run.lastSpeed=0;OperationalChunkTickets.tick(h.getLevel().getServer());check(!OperationalChunkTickets.shouldRetain(run),"stopped cancellation releases tickets");ops.removeService(svc.id());
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void coupling_lease_and_pause_brakes(GameTestHelper h){
        var aBody=CouplingSmoke.body(h,2);var bBody=CouplingSmoke.body(h,5);
        var a=CouplingSmoke.module(CouplingExtensionsSmoke.panel(aBody,0),ReverserModules.COUPLING_SOCKET.get(),"end",0);
        var b=CouplingSmoke.module(CouplingExtensionsSmoke.panel(bBody,0),ReverserModules.COUPLING_SOCKET.get(),"end",0);
        var ab=CouplingSmoke.module(CouplingExtensionsSmoke.panel(aBody,1),ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",0);
        var bb=CouplingSmoke.module(CouplingExtensionsSmoke.panel(bBody,1),ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",0);
        a.endConfig(0).enabled.set(true);b.endConfig(0).enabled.set(true);a.endConfig(0).brake.set("brake");b.endConfig(0).brake.set("brake");
        var ops=new RailwayOperations();var request=JsonParser.parseString("{\"name\":\"Lease\",\"steps\":[{\"action\":\"ORIGIN\",\"station\":\"A\",\"offsetSeconds\":0},{\"action\":\"ATTACH\",\"offsetSeconds\":10},{\"action\":\"TERMINATE\",\"station\":\"B\",\"offsetSeconds\":60}]}").getAsJsonObject();
        var point=request.getAsJsonArray("steps").get(1).getAsJsonObject();point.addProperty("vehicleEndId",a.socketId().toString());point.addProperty("targetEndId",b.socketId().toString());
        var route=ops.putRoute(request);route=ops.publish(route.id(),route.revision());
        for(int i=0;i<2;i++){var service=new JsonObject();service.addProperty("route",route.id().toString());service.addProperty("trainNumber","lease"+i);service.addProperty("departureSecond",21600+i*60);ops.putService(service);}ops.tickWorld(17);
        var runs=ops.runs().stream().toList();var owner=runs.getFirst();var contender=runs.getLast();
        for(var run:runs){run.step=1;run.state="WORKING";run.vehicle=aBody.getUniqueId();}
        owner.operationStage="CHARGE";CouplingControls.command(ab,8);CouplingControls.command(bb,8);
        var rejected=AutomaticCoupling.tick(h.getLevel(),ops,contender,route.steps().get(1));
        check(rejected.reason().contains("占用")&&contender.operationStage.isEmpty(),"busy run cannot acquire another operation's vehicle ends");
        check(ab.getPosition()==8&&bb.getPosition()==8,"rejected contender cannot touch either brake");
        ops.controlRun(owner.id,"pause");AutomaticCoupling.hold(h.getLevel(),ops,owner);
        check(ab.getPosition()<8&&bb.getPosition()<8&&!owner.endsSecured,"pause commands both brakes and awaits real pressure feedback");
        ops.controlRun(owner.id,"cancel");CouplingControls.command(ab,8);CouplingControls.command(bb,8);AutomaticCoupling.hold(h.getLevel(),ops,owner);
        check(ab.getPosition()<8&&bb.getPosition()<8,"cancellation during charging reapplies both end brakes");
        var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel());container.removeSubLevel(aBody,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);container.removeSubLevel(bBody,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void planned_resource_conflicts(GameTestHelper h){
        var vehicle=java.util.UUID.randomUUID();var routeId=java.util.UUID.randomUUID();
        var route=new RailwayOperations.Route(routeId,"Overnight",1,java.util.List.of(new RailwayOperations.Step(RailwayOperations.Action.ORIGIN,"A",0,0),new RailwayOperations.Step(RailwayOperations.Action.TERMINATE,"B",120,0)));
        var first=new RailwayOperations.Service(java.util.UUID.randomUUID(),routeId,"001",86370,true,0,1,14,0,0,vehicle);
        var overlap=new RailwayOperations.Service(java.util.UUID.randomUUID(),routeId,"002",10,true,0,2,14,0,0,vehicle);
        try{OperationalResourcePlanner.validate(overlap,java.util.List.of(first),id->route);throw new AssertionError("overnight same-vehicle conflict accepted");}catch(IllegalArgumentException expected){}
        var separate=new RailwayOperations.Service(overlap.id(),routeId,"002",10,true,0,4,14,0,0,vehicle);
        OperationalResourcePlanner.validate(separate,java.util.List.of(first),id->route);
        var expired=new RailwayOperations.Service(first.id(),routeId,"001",100,false,0,127,0,0,0,vehicle);
        var later=new RailwayOperations.Service(overlap.id(),routeId,"001",100,false,7,127,7,0,0,vehicle);
        OperationalResourcePlanner.validate(later,java.util.List.of(expired),id->route);
        var sameTime=new RailwayOperations.Service(overlap.id(),routeId,"001",150,false,0,127,0,0,0,null);
        try{OperationalResourcePlanner.validate(sameTime,java.util.List.of(expired),id->route);throw new AssertionError("overlapping same-number service accepted");}catch(IllegalArgumentException expected){}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void equipment_offsets_and_identity(GameTestHelper h){
        var body=CouplingSmoke.body(h,2);var panel=CouplingExtensionsSmoke.panel(body,0);var socket=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"end",0);
        socket.endConfig(0).enabled.set(true);socket.endConfig(0).coupler.set(new net.minecraft.world.phys.Vec3(2,0,0));
        var n=new CompoundTag();socket.saveData(n,h.getLevel().registryAccess());var copy=ReverserModules.COUPLING_SOCKET.get().create(0,0);copy.setParentBE(panel);copy.loadData(n,h.getLevel().registryAccess());
        check(copy.socketId().equals(socket.socketId())&&copy.endConfig(0).enabled.get()&&copy.endConfig(0).coupler.get().x==2,"end identity and equipment config survive reload");
        check(VehicleEnds.resolve(h.getLevel(),socket.socketId())!=null,"explicit end discoverable on real Sable body");
        try{VehicleEndConfig.offset(new net.minecraft.world.phys.Vec3(Double.NaN,0,0));throw new AssertionError("invalid equipment reference");}catch(IllegalArgumentException expected){}
        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);h.succeed();
    }
}
