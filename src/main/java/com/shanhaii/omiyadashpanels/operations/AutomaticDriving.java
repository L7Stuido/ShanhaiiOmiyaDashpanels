package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry;
import com.shanhaii.omiyadashpanels.consist.CabTurnback;
import com.shanhaii.omiyadashpanels.consist.ConsistService;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import com.shanhaii.omiyadashpanels.instrument.CombinedHandle;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import com.simibubi.create.content.trains.graph.TrackEdge;
import jp.omiyalab.omiyasignals.rail.RailIds;

/** Server-owned timetable actuator using vehicle feedback and the driving desk's ATS switch. */
public final class AutomaticDriving {
    private static final Map<ServerLevel,Set<Module>> OWNED=new WeakHashMap<>();
    /**
     * Automatic mode is a physics authority.  The map is consumed by the
     * SimuRail backend before it reads any cab handle, so a delayed valve or
     * throttle packet cannot add a tick of latency to the consist command.
     */
    public record DirectCommand(double request,double brakeDemand,int direction,boolean charging) {
        public DirectCommand(double request,double brakeDemand,int direction) {
            this(request,brakeDemand,direction,false);
        }
        public DirectCommand {
            request=Math.clamp(request,0,1);
            brakeDemand=Math.clamp(brakeDemand,0,1);
            direction=Integer.signum(direction);
        }
    }
    private static final Map<TrainControlModule,DirectCommand> DIRECT=new IdentityHashMap<>();
    private record EntryFailure(String edge,String from,long retryAt,String reason) {}
    private static final Map<RailwayOperations.Run,EntryFailure> failedEntries=new WeakHashMap<>();
    private static final StationRouteService ROUTES=new StationRouteService();
    private static final Map<RailwayOperations.Run,BrakeObservation> BRAKES=new WeakHashMap<>();
    private static final class BrakeObservation {
        long tick,started,commandTick=Long.MIN_VALUE;
        double speed,demand,capacity=Double.NaN;
        void sample(long now,double actual){
            if(now!=tick+1 || commandTick!=tick || demand<.25 || actual<1){started=now;speed=actual;}
            else if(now-started>=10){
                double measured=(speed-actual)*20/(now-started)/demand;
                if(Double.isFinite(measured)){
                    measured=Math.max(.04,measured);
                    capacity=Double.isFinite(capacity)?capacity+(measured-capacity)*(measured<capacity?.5:.10):measured;
                }
                started=now;speed=actual;
            }
            tick=now;
        }
        void command(double next,double actual){
            if(Math.abs(next-demand)>.08){started=tick;speed=actual;}
            demand=next;commandTick=tick;
        }
    }
    private record BrakingCurve(double deceleration,double latency,double acceleration){
        double signalHorizon(double speed) {
            double approachSpeed = speed + Math.min(acceleration, 2) * latency;
            return Math.max(120, approachSpeed * approachSpeed / (2 * deceleration) + approachSpeed * latency + 45);
        }
        double ceiling(double meters,double speed,double endSpeed){
            // Fade the residual traction allowance at walking speed so the last metre remains reachable.
            double reserve=STOP_MARGIN_METERS+latency*(speed+.5*Math.min(acceleration*latency,speed));
            return Math.sqrt(endSpeed*endSpeed+2*deceleration*Math.max(0,meters-reserve));
        }
    }
    private static BrakingCurve brakingCurve(ServerLevel level,TrainControlModule cab,RailPosition p,boolean direct,BrakeObservation observed,double brakedFraction){
        double configured=cab.serviceDeceleration.get();
        var edge=p.edge();
        double fraction=Math.clamp(p.position()/edge.getLength(),0,1);
        var tangent=edge.getPosition(p.graph(),Math.min(1,fraction+.01))
                .subtract(edge.getPosition(p.graph(),Math.max(0,fraction-.01))).normalize();
        double gravity=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level).length();
        double weather=PhysicalTraction.weatherAdhesion(level,CouplingPanels.worldPoint(cab));
        double grip=cab.traction().adhesion()*gravity*weather*Math.sqrt(Math.max(0,1-tangent.y*tangent.y));
        double net=Math.min(configured,grip)*brakedFraction+Math.min(0,tangent.y*gravity);
        if(Double.isFinite(observed.capacity))net=Math.min(net,observed.capacity);
        double response=direct?.8:2.0;
        return new BrakingCurve(Math.max(Math.min(configured*brakedFraction*.5,.035),net*(direct?.72:.60)),
                response,cab.traction().maxAcceleration());
    }
    private static boolean berthAction(RailwayOperations.Action action){
        return action==RailwayOperations.Action.ORIGIN || action==RailwayOperations.Action.STOP || action==RailwayOperations.Action.TERMINATE;
    }
    private static final double STOP_MARGIN_METERS=.35;
    private static final double SIGNAL_CLEARANCE_METERS = 2;
    public static boolean owns(Module m){return m!=null&&CouplingPanels.root(m) instanceof ServerLevel level&&OWNED.getOrDefault(level,Set.of()).contains(m);}
    public static DirectCommand directCommand(TrainControlModule controller){return DIRECT.get(controller);}
    public static void clear(){OWNED.clear();DIRECT.clear();BRAKES.clear();failedEntries.clear();AutomaticCoupling.clear();com.shanhaii.omiyadashpanels.telemetry.ReadingFreshness.clear();}
    public static void tick(ServerLevel level) {
        AutomaticCoupling.refreshLeases(level);
        // The physical backend runs immediately after this method in the same
        // server tick.  Replace the previous frame atomically so it never reads
        // a delayed handle command.
        DIRECT.clear();
        var next=Collections.newSetFromMap(new IdentityHashMap<Module,Boolean>());
        var ops=RailwayOperations.get(level.getServer());
        var controllers=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream()).filter(m->m instanceof TrainControlModule).map(m->(TrainControlModule)m).toList();
        for(var controller:controllers) {
            // Physical automatic mode owns the consist even while waiting for a
            // timetable. Hold a vacated cab until a validated service supplies
            // its own direct command in this tick. Never reuse manual inputs.
            if(controller.automatic()&&controller.traction().full()
                    &&controller.status()!=TrainControlModule.ISOLATED&&!controller.isolateRequested())
                direct(controller,0,controller.driverReleased ? 1 : 0,0);
            var view=TrainControlNetwork.view(level,controller);if(view==null)continue;
            if(controller.status()!=TrainControlModule.ISOLATED && !controller.atsOutput.get().isBlank()) {
                var leadDesk = view.transmitter();
                boolean atsPowered = (leadDesk == null ? controller : leadDesk).atsEnabled();
                boolean pulse=atsPowered && !controller.internalAts() && controller.sampleAts(level);
                // ATS output follows this controller's own seat binding.
                if(controller.status()!=TrainControlModule.CONFLICT) for(var m:view.controllable())
                    if(m.getName().equals(controller.atsOutput.get())&&CouplingControls.read(m) instanceof Boolean)CouplingControls.command(m,pulse);
            }
            UUID id=((ModuleIdentity)(Object)controller).moduleId();
            var local=view.controllable().stream().toList();
            var throttle=PhysicalTraction.unique(local,PhysicalTraction::throttle,controller.autoThrottle.get());
            var reverser=PhysicalTraction.unique(local,AutomaticDriving::isReverser,controller.autoReverser.get());
            var brake=controller.autoBrake.get().isBlank() ? PhysicalTraction.unique(local,AutomaticDriving::isBrake,"")
                    : role(local,controller.autoBrake.get());
            var run=CabNavigation.matchingRun(level,controller);
            // Finish an outstanding door command before a cancelled run is replaced
            // or manual observation can advance the old stop.
            if(view.transmitter()==controller && controller.status()==TrainControlModule.TRANSMITTING){
                var body=CouplingPanels.body(controller);
                var pending=run!=null && run.doorsOpenedAt!=null && id.equals(run.controller)?run:
                        ops.runs().stream().filter(r->r.doorsOpenedAt!=null && id.equals(r.controller)
                                && body!=null && body.getUniqueId().equals(r.vehicle)).findFirst().orElse(null);
                if(pending!=null && (pending!=run || !controller.automatic() || pending.paused || controller.emergency()
                        || controller.protection.tripped() || Set.of("FAULT","EMERGENCY","CANCELLED").contains(pending.state))){
                    boolean reverse=pending.automaticDirection<0 || pending.automaticDirection==0 && reverserSign(reverser)<0;
                    var handles=local.stream().filter(m->!view.modeSelectors().contains(m)).toList();
                    boolean closed=TimetableDoors.update(level,ops,pending,controller,handles,level.getGameTime(),true,reverse);
                    if(!closed && !controller.emergency() && !controller.protection.tripped()){
                        if(controller.automatic())halt(controller,throttle,brake);
                        continue;
                    }
                }
            }
            if(controller.emergency()||controller.protection.tripped()) {
                if(controller.traction().full())direct(controller,0,1,0);
                else {
                    if(controller.traction().enabled())for(var m:local)if(isBrake(m)){next.add(m);commandBrake(m,1,true);}
                    if(throttle!=null){next.add(throttle);CouplingControls.command(throttle,0);}
                    if(brake!=null){next.add(brake);commandBrake(brake,1,true);}
                }
                if(controller.emergency()&&run!=null&&(run.controller==null||run.controller.equals(id)))state(ops,run,"EMERGENCY","紧急输入已锁定；撤销输入后需确认并恢复运行");
                if(run!=null)AutomaticCoupling.hold(level,ops,run);
                continue;
            }
            if (controller.status()==TrainControlModule.ISOLATED || controller.isolateRequested()) continue;
            boolean lead=controller.status()==TrainControlModule.TRANSMITTING&&controller.isTransmitter();
            boolean collecting=lead&&(controller.automatic()||ManualTimetable.occupied(level,controller));
            var currentBody=CouplingPanels.body(controller);
            if(lead && currentBody!=null && (run==null||run.controller==null)){
                var consist=consistBodies(level,controller,controllers);
                var bound=ops.runs().stream().filter(r->r.controller!=null&&consist.contains(r.vehicle)
                        &&(r.requiredVehicle==null||consist.contains(r.requiredVehicle))
                        &&!Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
                if(bound.size()>1)continue;
                if(bound.size()==1){
                    run=bound.getFirst();
                    // CabTurnback alone commits the new identity after both transmitters are read back.
                    if (run.operationStage.startsWith("CAB_")) {
                        if (controller.automatic()) halt(controller,throttle,brake);
                        continue;
                    }
                    if(controller.selectedRun(run.id))run.numberVehicle=controller.numberVehicle();
                    run.controller=id;run.vehicle=currentBody.getUniqueId();ManualTimetable.forget(run);ops.setDirty();
                }
            }
            if(collecting && currentBody!=null&&(run==null||run.controller==null)){
                String number=ControllerTrainIdentity.resolve(controller).number();
                if(!controller.automatic()){
                    var choices=ops.candidates(number,currentBody.getUniqueId());
                    if(run==null){
                        if(choices.isEmpty() || choices.stream().anyMatch(c->!CabNavigation.number(c.number()).equals(CabNavigation.number(number)))
                                || ops.standby(number,currentBody.getUniqueId()))continue;
                        run=ops.select(choices.getFirst());
                    }
                }else if(run==null){
                    if(controller.mixedNumbers() || ops.standby(number,currentBody.getUniqueId())){
                        if(controller.traction().full())direct(controller,0,1,0);
                        else if(tractionType(throttle))CouplingControls.command(throttle,0);
                        continue;
                    }
                    run=ops.prepareNext(number,currentBody.getUniqueId());
                }
            }
            if(run==null && currentBody!=null)run=ops.runs().stream().filter(r->id.equals(r.controller)&&currentBody.getUniqueId().equals(r.vehicle)&&"CANCELLED".equals(r.state)).max(java.util.Comparator.comparingLong(r->r.departure)).orElse(null);
            if(run==null)continue;
            if(run.controller!=null&&!run.controller.equals(id))continue;
            if(lead && controller.automatic() && currentBody!=null
                    && AutomaticCoupling.waitingPartner(level,run,currentBody.getUniqueId())){
                halt(controller,throttle,brake);
                continue;
            }
            if(run.controller==null && run.requiredVehicle!=null) {
                var body=CouplingPanels.body(controller);
                if(body==null || !run.requiredVehicle.equals(body.getUniqueId()) && !controller.selectedRun(run.id)) continue;
            }
            // Continue observing a bound body after manual takeover or cancellation so tickets can drain.
            if(id.equals(run.controller) && run.vehicle!=null) {
                var body=CouplingPanels.body(controller);
                if(body!=null){run.lastSpeed=dev.ryanhcode.sable.Sable.HELPER.getVelocity(level,body,controller.getParentPos().getCenter()).length();run.lastObserved=(long)ops.seconds();OperationalChunkTickets.observe(level,run,controller.getParentPos());}
            }
            if (run.operationStage.startsWith("CAB_")) {
                if (controller.automatic()) halt(controller,throttle,brake);
                continue;
            }
            if ((run.awaitingCab || run.placementJob!=null) && lead && currentBody!=null && !run.paused
                    && !Set.of("COMPLETE","CANCELLED","FAULT","EMERGENCY").contains(run.state)) {
                String mode=run.placement.mode();
                String waiting="";
                RailwayOperations.Issue issue=null;
                boolean wrongMode=run.awaitingCab && ("manual".equals(mode) && controller.automatic()
                        || "auto".equals(mode) && !controller.automatic());
                if (wrongMode) waiting=controller.automatic()?"本班为手动驾驶，请关闭自动驾驶并入座":"等待本务开启自动驾驶";
                else if (!controller.automatic() || "manual".equals(mode)) waiting="等待司机入座接管本班";
                else if ("auto".equals(mode)) {
                    if (!ConsistService.permitsDesk(level,run,currentBody.getUniqueId(),controller))
                        waiting=Objects.requireNonNullElse(ConsistService.unattendedDenial(level,run,currentBody.getUniqueId(),controller),
                                "本务驾驶台未许可无人值守，请司机入座");
                    else if (!run.placement.unattended()) {
                        waiting="本班未允许无人值守，请司机入座";
                        if (run.placement.generates()) {
                            waiting+="或由调度授权本次运行";
                            issue=RailwayOperations.Issue.track("无人值守","");
                        }
                    }
                }
                if (!waiting.isEmpty() && (wrongMode || !ManualTimetable.occupied(level,controller))) {
                    if (controller.automatic()) halt(controller,throttle,brake);
                    state(ops,run,"WAITING_DRIVER",waiting,issue);
                    continue;
                }
                if (run.awaitingCab) {
                    if (run.previousRun!=null) TrainControlNetwork.assignTrainNumber(controller,run.trainNumber,false);
                    if (run.controller!=null) StationRouteService.handOverCompletedRoutes(level.getServer(),run,
                            jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,controller.getParentPos()));
                    run.awaitingCab=false;
                    ops.setDirty();
                }
            }
            if(!controller.automatic()) {
                if (run.departureAirPending && lead && !RailwayOperations.stopped(run.lastSpeed)) {
                    run.departureAirPending=false;
                    ops.setDirty();
                }
                if(run.automaticDirection!=0 || run.returnDirection!=0){
                    run.automaticDirection=0;run.returnDirection=0;run.returnMoving=false;ops.setDirty();
                }
                if(lead&&run.route.published()&&!Set.of("COMPLETE","CANCELLED").contains(run.state)){
                    if(run.controller==null){
                        if(!collecting||currentBody==null)continue;
                        var candidate=run;
                        if(controllers.stream().filter(c->c.status()==TrainControlModule.TRANSMITTING
                                &&(c.automatic()||ManualTimetable.occupied(level,c))&&CabNavigation.matchingRun(level,c)==candidate).count()!=1)continue;
                        run.controller=id;run.vehicle=currentBody.getUniqueId();run.dimension=level.dimension().location().toString();ops.setDirty();
                    }
                    if(!run.operationStage.isEmpty()){run.operationStage="";run.endsSecured=false;ops.setDirty();}
                    ManualTimetable.observe(level,ops,run,controller);
                    if(controller.atsEnabled()&&controller.internalAts()&&controller.protection.cutTraction()&&!run.paused
                            &&!Set.of("COMPLETE","CANCELLED","EMERGENCY","FAULT").contains(run.state)){
                        var sample=atsSample(level,controller);
                        if(sample!=null&&SignalRuntimeAccess.provider().signalForTrain(sample)==null){
                            var problem=SignalRuntimeAccess.provider().diagnose(sample);
                            if(problem.missingSignalBypassAvailable())state(ops,run,"BLOCKED",problem.message(),
                                    new RailwayOperations.Issue("信号",problem.edge(),"",problem.section(),"","",true));
                        }
                    }
                }
                continue;
            }
            ManualTimetable.forget(run);
            // A standby or conflicting automatic controller must not move a
            // physical valve.  This was the source of the false BP fault on
            // takeover.  Full/half simulation receives a direct zero command
            // from the backend instead of falling back to stale handles.
            boolean directMode=controller.traction().full();
            if(controller.status()!=TrainControlModule.TRANSMITTING||!controller.isTransmitter()) {
                if(run.controller==null && (!controller.isTransmitter() || view.transmitter()!=null && view.transmitter()!=controller))continue;
                if(directMode)direct(controller,0,controller.driverReleased ? 1 : 0,0);else stop(throttle,brake);
                AutomaticCoupling.hold(level,ops,run);state(ops,run,"BLOCKED","总控发射权未独占");continue;
            }
            if(!directMode && (!tractionType(throttle)||!isBrake(brake)||!isReverser(reverser)||!CouplingControls.ready(throttle)||!CouplingControls.ready(brake)||!CouplingControls.ready(reverser))) {
                stop(throttle,brake);AutomaticCoupling.hold(level,ops,run);var missing=new ArrayList<String>();
                if(!tractionType(throttle)||!CouplingControls.ready(throttle))missing.add("牵引手柄");
                if(!isBrake(brake)||!CouplingControls.ready(brake))missing.add("制动手柄");
                if(!isReverser(reverser)||!CouplingControls.ready(reverser))missing.add("换向器");
                state(ops,run,"BLOCKED",String.join("、",missing)+"未就绪，请检查本驾驶位的绑定、重名和手柄或钥匙安装状态");continue;
            }
            for(var module:local)if(CouplingControls.supported(module)&&!view.modeSelectors().contains(module))next.add(module);
            var cab=PhysicalTraction.cab(controller);
            if(controller.traction().full()&&(cab==null||cab.forward==null)){direct(controller,0,1,0);state(ops,run,"BLOCKED","驾驶座位前方未校准");continue;}
            var direction=controller.traction().enabled()?cab.forward:controller.parentBlockEntity.getBlockState().getValue(AbstractPanelBlock.FACING);
            int travelSign=directMode && run.automaticDirection!=0?run.automaticDirection:reverserSign(reverser);
            if(run.returnDirection!=0)travelSign=run.returnDirection;
            if(travelSign==0)travelSign=1;
            if(travelSign<0)direction=direction.getOpposite();
            var p=RailPosition.sample(level,controller.getParentPos(),direction,controller.effectiveOffset());
            if(p==null){halt(controller,throttle,brake);AutomaticCoupling.hold(level,ops,run);state(ops,run,"BLOCKED","实际轨道定位不可用");continue;}
            if(id.equals(run.controller) && run.numberVehicle!=null && !run.numberVehicle.equals(p.vehicle())
                    && !finishingSplit(run) && !consistBodies(level,controller,controllers).contains(run.numberVehicle)){
                halt(controller,throttle,brake);
                if(!run.paused && run.operationStage.isEmpty() && run.doorsOpenedAt==null && RailwayOperations.stopped(p.speed())
                        && !Set.of("CANCELLED","EMERGENCY","FAULT").contains(run.state)
                        && physicallySeparate(level,controllers,controller,run.numberVehicle)){
                    ops.releaseDesk(run,run.numberVehicle);
                }
                continue;
            }
            boolean missingRequired=run.requiredVehicle!=null && !run.requiredVehicle.equals(p.vehicle())
                    && !consistBodies(level,controller,controllers).contains(run.requiredVehicle);
            if(missingRequired && !finishingSplit(run) || run.vehicle!=null && !run.vehicle.equals(p.vehicle())){
                halt(controller,throttle,brake);
                state(ops,run,"FAULT","运行实例的机车身份不匹配");
                continue;
            }
            if(run.controller==null){
                var candidateRun=run;
                long competing=controllers.stream().filter(c->(c.automatic()||ManualTimetable.occupied(level,c)) && c.status()==TrainControlModule.TRANSMITTING
                        && CabNavigation.matchingRun(level,c)==candidateRun).count();
                if(competing!=1){halt(controller,throttle,brake);state(ops,run,"BLOCKED","同车次存在多个自动总控，请明确车次");continue;}
                if(!run.route.published()){halt(controller,throttle,brake);state(ops,run,"BLOCKED","路径尚未发布或来自旧版本草稿",RailwayOperations.Issue.track("路径",run.route.steps().get(run.step).edgeId()));continue;}
                run.controller=id;run.vehicle=p.vehicle();run.dimension=level.dimension().location().toString();ops.setDirty();
                if(controller.selectedRun(run.id))run.numberVehicle=controller.numberVehicle();
                StationRouteService.handOverCompletedRoutes(level.getServer(),run,
                        jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,controller.getParentPos()));
            }
            if(run.vehicle==null && id.equals(run.controller)){
                run.vehicle=p.vehicle();run.dimension=level.dimension().location().toString();ops.setDirty();
            }
            run.lastSpeed=Math.abs(p.speed());run.lastObserved=(long)ops.seconds();
            OperationalChunkTickets.observe(level,run,controller.getParentPos());
            if(!run.paused && "FAULT".equals(run.state) && run.reason.startsWith("停车目标越标 ")
                    && berthAction(run.route.steps().get(run.step).action())){
                run.state="BRAKING";run.issue=null;ops.setDirty();
            }
            if(run.paused||Set.of("FAULT","EMERGENCY","COMPLETE","CANCELLED").contains(run.state)){halt(controller,throttle,brake);AutomaticCoupling.hold(level,ops,run);continue;}
            if(controller.directionInterlocked){
                halt(controller,throttle,brake);
                state(ops,run,"BRAKING","正在回零牵引并停车，等待总控确认行车方向");
                continue;
            }
            if (directMode && run.departureAirPending) {
                // Hold the bogeys independently while the steam train's actual pneumatic circuit charges.
                if (controller.traction().steam()) {
                    var trainValve=PhysicalTraction.unique(local,PhysicalTraction::automaticBrake,controller.autoBrake.get());
                    if (trainValve instanceof MultiValveModule && CouplingControls.ready(trainValve))
                        CouplingControls.command(trainValve,5);
                    var engineValve=PhysicalTraction.unique(local,m->m instanceof SingleValveModule,"");
                    if (engineValve!=null && CouplingControls.ready(engineValve)) commandBrake(engineValve,0,false);
                }
                String problem=DepartureAir.waiting(level,run);
                if (!controller.atsEnabled() || !problem.isEmpty()) {
                    DIRECT.put(controller,new DirectCommand(0,1,0,true));
                    if (!controller.atsEnabled()) state(ops,run,"BLOCKED","自动放车等待本务 ATS 开启");
                    else state(ops,run,"CHARGING",problem);
                    continue;
                }
            }
            execute(level,ops,run,controller,local,p,throttle,brake,reverser);
            var movement=directMode?directCommand(controller):null;
            if (run.departureAirPending && movement!=null && movement.request()==0 && controller.traction().steam()) {
                DIRECT.put(controller,new DirectCommand(0,1,movement.direction(),true));
            }
            // ORIGIN can complete before power is requested. Retain the check across doors, dwell and signals.
            if (run.departureAirPending && (directMode ? movement!=null && movement.request()>0 : PhysicalTraction.request(throttle)>0)) {
                if (!directMode) {
                    String problem=DepartureAir.waiting(level,run);
                    if (!problem.isEmpty()) {
                        CouplingControls.command(throttle,0);
                        state(ops,run,"CHARGING",problem);
                        continue;
                    }
                }
                run.departureAirPending=false;
                ops.setDirty();
            }
            int lightDirection=directMode?travelSign:reverserSign(reverser);
            if(movement!=null){
                if(movement.direction()!=0)lightDirection=movement.direction();
                else if(run.returnMoving && run.returnDirection!=0)lightDirection=-run.returnDirection;
            }
            TrainControlNetwork.automaticLights(view,lightDirection);
        }
        // Native traction is actuated through the local handles. Apply ATS after timetable commands.
        for(var controller:controllers)if(controller.protection.cutTraction()&&!controller.traction().full()){
            var view=TrainControlNetwork.view(level,controller);
            if(view==null)continue;
            for(var m:view.controllable()){
                if(PhysicalTraction.throttle(m)){next.add(m);CouplingControls.command(m,0);}
                if(controller.protection.tripped()&&isBrake(m)){next.add(m);commandBrake(m,1,true);}
            }
        }
        for(var old:OWNED.getOrDefault(level,Set.of()))if(!next.contains(old)&&old.parentBlockEntity!=null&&!old.parentBlockEntity.isRemoved())CouplingControls.release(old);
        OWNED.put(level,next);
    }
    private static void finishDoorStop(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,
            TrainControlModule controller,List<Module> cab,List<Module> modules,Module brake,Module reverser,
            int direction,boolean directMode) {
        if(run.reversalTarget==null && !TimetableDoors.update(level,ops,run,controller,cab,level.getGameTime(),false,direction<0))return;
        if(run.route.steps().get(run.step).passengerReversal()
                && !reverseAtStop(ops,run,controller,modules,brake,reverser,direction,directMode))return;
        run.state="DWELL";
        ops.completeAction(run.id,run.actionId(),run.step);
    }

    private static boolean reverseAtStop(RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,
            List<Module> modules,Module brake,Module reverser,int direction,boolean directMode) {
        if (CabTurnback.begin(ops,run,controller)) {
            if (directMode) direct(controller,0,1,0);
            else commandBrake(brake,1,false);
            return false;
        }
        if(run.reversalTarget==null){
            run.reversalTarget=direction<0?1:-1;
            ops.setDirty();
        }
        return selectDirection(ops,run,controller,modules,brake,reverser,run.reversalTarget,directMode);
    }

    private static boolean selectDirection(RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,
            List<Module> modules,Module brake,Module reverser,int target,boolean directMode) {
        if(directMode){
            direct(controller,0,1,target);
            run.automaticDirection=target;
            ops.setDirty();
            // A full-control desk can work without a lever. Mirror the command when fitted.
            if(reverser!=null && CouplingControls.ready(reverser))commandReverser(reverser,target);
            return true;
        }
        commandBrake(brake,1,false);
        var feedback=pressures(modules);
        if(feedback==null || feedback[1]<100){
            state(ops,run,"BRAKING","换向前等待实时 BC ≥ 100 kPa 防溜确认");
            return false;
        }
        if(!commandReverser(reverser,target) || reverserSign(reverser)!=target){
            state(ops,run,"FAULT","换向器拒绝换向");
            return false;
        }
        run.automaticDirection=target;
        ops.setDirty();
        return true;
    }

    // The cab and the published origin can be on different edges of one curved platform.
    // Follow only that berth, in either direction, to compare their directed edges.
    private static int originAlignment(RailPosition position,StationTrack berth,RailwayOperations.Step origin){
        if(RailIds.edge(position.edge()).equals(origin.edgeId())){
            if(matches(position.edge(),origin))return 1;
            return RailIds.node(position.edge().node2).equals(origin.fromNodeId())?-1:0;
        }
        if(!ManualTimetable.atPlatform(position,berth) || !berth.edgeIds().contains(origin.edgeId()))return 0;
        var allowed=new HashSet<>(berth.edgeIds());
        var reverse=TrackPath.reversed(position);
        if(reverse==null)return 0;
        record Visit(TrackEdge edge,int sign) {}
        var pending=new ArrayDeque<Visit>();
        pending.add(new Visit(position.edge(),1));
        pending.add(new Visit(reverse.edge(),-1));
        var seen=new HashSet<TrackEdge>();
        while(!pending.isEmpty()){
            var visit=pending.removeFirst();
            var edge=visit.edge();
            if(!seen.add(edge))continue;
            if(RailIds.edge(edge).equals(origin.edgeId()))return matches(edge,origin)?visit.sign():-visit.sign();
            for(var next:position.graph().getConnectionsFrom(edge.node2).values()){
                if(allowed.contains(RailIds.edge(next)) && OperationalPathfinder.canFollow(edge,next))
                    pending.addLast(new Visit(next,visit.sign()));
            }
        }
        return 0;
    }
    private static boolean physicallySeparate(ServerLevel level,List<TrainControlModule> controllers,
                                              TrainControlModule lead,UUID other){
        var owner=jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,lead.getParentPos());
        if(owner==null)return false;
        for(var desk:controllers){
            var body=CouplingPanels.body(desk);
            if(body==null || !other.equals(body.getUniqueId()))continue;
            var partner=jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,desk.getParentPos());
            return partner!=null && !owner.equals(partner);
        }
        return false;
    }

    // The trainline disconnects before the DETACH dwell ends. Finish the verified
    // operation and its co-located terminal with the same desk and reference point.
    private static boolean finishingSplit(RailwayOperations.Run run){
        if(run.numberVehicle==null)return false;
        var step=run.route.steps().get(run.step);
        if(step.action()==RailwayOperations.Action.DETACH)
            return Set.of("MU_DISCONNECT","MECHANICAL_DISCONNECT","DONE").contains(run.operationStage);
        if(run.step==0 || step.action()!=RailwayOperations.Action.TERMINATE)return false;
        var prior=run.route.steps().get(run.step-1);
        return prior.action()==RailwayOperations.Action.DETACH && step.edgeId().equals(prior.edgeId())
                && step.fromNodeId().equals(prior.fromNodeId()) && step.position()==prior.position();
    }
    private static Set<UUID> consistBodies(ServerLevel level,TrainControlModule lead,List<TrainControlModule> controllers){
        var ids=new HashSet<UUID>();
        for(var c:controllers){
            var view=TrainControlNetwork.view(level,c);var body=CouplingPanels.body(c);
            if(body!=null&&(c==lead||view!=null&&view.transmitter()==lead))ids.add(body.getUniqueId());
        }
        return ids;
    }
    private record ConsistLimits(double front, double brakedFraction) {}

    /** The timetable position already includes front_offset. Measure the remaining nose extent and
     * the share of mechanical mass which receives the direct brake command in this physics step.
     * BP-only trailers contribute inertia immediately but their pneumatic response takes time. */
    private static ConsistLimits consistLimits(ServerLevel level, TrainControlModule controller, RailPosition position, boolean direct) {
        if (!(CouplingPanels.body(controller) instanceof ServerSubLevel seed)) return new ConsistLimits(0,1);
        var edge = position.edge();
        double fraction = position.position() / edge.getLength();
        var center = edge.getPosition(position.graph(), fraction);
        var tangent = edge.getPosition(position.graph(), Math.min(1, fraction + .01))
                .subtract(edge.getPosition(position.graph(), Math.max(0, fraction - .01))).normalize();
        double front = 0, totalMass = 0, directMass = 0;
        for (var body : TrainDynamicsSampler.connectedBodies(level, seed)) {
            if (direct) {
                double mass = body.getMassTracker().getMass();
                if (Double.isFinite(mass) && mass > 0) {
                    totalMass += mass;
                    if (controller.trainlineCars.contains("body:" + body.getUniqueId())) directMass += mass;
                }
            }
            var box = body.boundingBox();
            double x = tangent.x < 0 ? box.minX() : box.maxX();
            double y = tangent.y < 0 ? box.minY() : box.maxY();
            double z = tangent.z < 0 ? box.minZ() : box.maxZ();
            double distance = tangent.dot(new net.minecraft.world.phys.Vec3(x, y, z).subtract(center));
            if (Double.isFinite(distance)) front = Math.max(front, distance);
        }
        return new ConsistLimits(front,directMass>0 ? directMass/totalMass : 1);
    }

    private static void execute(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,List<Module> modules,
                                RailPosition position,Module throttle,Module brake,Module reverser) {
        if (controller.automatic() && controller.traction().full() && RailwayOperations.stopped(position.speed())
                && position.vehicle().equals(run.vehicle)) {
            int resume=TurnbackPath.resume(run,position);
            if (resume>run.step) {
                run.step=resume;
                run.entryPath=null;
                run.distanceKnown=false;
                failedEntries.remove(run);
                BRAKES.remove(run);
                ops.setDirty();
            }
        }
        var step=run.route.steps().get(run.step);long now=(long)ops.seconds();var signals=DispatchSavedData.get(level.getServer());
        boolean directMode=controller.automatic()&&controller.traction().full();
        if (run.placementJob!=null && !run.departureAirPending && run.step==0 && run.cycle==0 && run.doorsOpenedAt==null && directMode) {
            if (!controller.atsEnabled()) {
                halt(controller,throttle,brake);
                state(ops,run,"BLOCKED","自动放车等待本务 ATS 开启");
                return;
            }
            var air=pressures(modules);
            if (air==null || air[0]<300) {
                halt(controller,throttle,brake);
                state(ops,run,"CHARGING",air==null?"等待本务 BP / BC 有效反馈":"列车管低于 300 kPa，等待充风");
                return;
            }
        }
        int driveDirection=directMode && run.automaticDirection!=0?run.automaticDirection:travelDirection(reverser);
        if(run.returnDirection!=0)driveDirection=run.returnDirection;
        var observed=BRAKES.computeIfAbsent(run,k->new BrakeObservation());
        observed.sample(level.getGameTime(),Math.abs(position.speed()));
        var platform=ManualTimetable.platform(signals,step);
        // A berthed train skips entry pathfinding. Align before doors, dwell completion
        // or route reservation, including saved runs already blocked just after ORIGIN.
        if(run.step<=1 && run.returnDirection==0 && run.reversalTarget==null && run.doorsOpenedAt==null
                && RailwayOperations.stopped(position.speed())){
            var origin=run.route.steps().getFirst();
            var berth=run.step==0?platform:ManualTimetable.platform(signals,origin);
            int alignment=originAlignment(position,berth,origin);
            boolean neutral=reverserSign(reverser)==0 && (!directMode || run.automaticDirection==0);
            if(alignment<0 || alignment>0 && neutral){
                halt(controller,throttle,brake);
                if(selectDirection(ops,run,controller,modules,brake,reverser,alignment*driveDirection,directMode)){
                    run.entryPath=null;
                    state(ops,run,"BRAKING","已按始发方向换向，重新确认进路");
                }
                return;
            }
        }
        boolean passengerStop=berthAction(step.action()) || step.passengerReversal();
        var returnRoute=passengerStop?returnPath(position,run,step,signals):null;
        if(passengerStop && run.arrived<0 && run.doorsOpenedAt==null
                && recoverStop(level,ops,run,controller,modules,position,throttle,brake,reverser,step,driveDirection,directMode,signals,returnRoute))return;
        int planningStep=run.step;
        boolean berthed=ManualTimetable.observePlatformStop(ops,run,position,platform,true);
        boolean doorStop=step.doorSide()!=RailwayOperations.DoorSide.NONE;
        var view=doorStop?TrainControlNetwork.view(level,controller):null;
        var doorCab=view==null?List.<Module>of():modules.stream().filter(m->!view.modeSelectors().contains(m)).toList();
        if(run.doorsOpenedAt!=null && !berthed && (!RailwayOperations.stopped(position.speed()) || platform!=null)){
            halt(controller,throttle,brake);
            TimetableDoors.update(level,ops,run,controller,doorCab,level.getGameTime(),true,driveDirection<0);
            return;
        }
        if(berthed){
            halt(controller,throttle,brake);
            if(doorStop)finishDoorStop(level,ops,run,controller,doorCab,modules,brake,reverser,driveDirection,directMode);
            if(step.passengerReversal())return;
            // During the booked dwell, line the departure while keeping the train stopped.
            if(run.platformObstruction || run.doorsOpenedAt!=null && run.state.equals("BLOCKED"))return;
            if(++planningStep>=run.route.steps().size())return;
        }
        // Route requests must cover the signal stopping horizon measured
        // from the leading end, even with the master desk in the last car.
        var limits=consistLimits(level,controller,position,directMode);
        var curve=brakingCurve(level,controller,position,directMode,observed,limits.brakedFraction());
        double nose=limits.front();
        double approachHorizon=curve.signalHorizon(Math.abs(position.speed()))+nose;
        List<com.simibubi.create.content.trains.graph.TrackEdge> planned;
        try {
            boolean atEndOfLeg=planningStep==run.step && returnRoute!=null && returnRoute.meters()>=0
                    && returnRoute.meters()<=.75 && !matches(position.edge(),step);
            planned=atEndOfLeg?List.of(position.edge()):plannedEdges(ops,run,position,modules,throttle,brake,reverser,controller,level.getGameTime(),planningStep);
            var train=jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,controller.getParentPos());
            OperationalChunkTickets.approach(level,run,position,planned,train);
            int operationIndex=planningStep;
            var steps=run.route.steps();
            while(operationIndex+1<steps.size() && steps.get(operationIndex).action()==RailwayOperations.Action.PASS)operationIndex++;
            var operation=steps.get(operationIndex);
            var couplingEnd=operation.action()==RailwayOperations.Action.ATTACH?VehicleEnds.resolve(level,operation.targetEndId()):null;
            var targetSample=couplingEnd==null?null:jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.sample(level,couplingEnd.port().module().getParentPos());
            ROUTES.lineAutomatic(signals,position.graph(),planned,run,level.getGameTime(),train==null?"":train,
                    approachHorizon,position.position(),
                    targetSample==null?null:targetSample.trainId(),operation);
            if(berthed)return;
        } catch (StationRouteService.RouteBlocked conflict) {
            halt(controller,throttle,brake);state(ops,run,"BLOCKED",conflict.getMessage(),conflict.issue);return;
        } catch (IllegalArgumentException unavailable) {
            halt(controller,throttle,brake);
            var issue=unavailable instanceof VehicleUnavailable ? RailwayOperations.Issue.track("车辆","") : RailwayOperations.Issue.track("路径",step.edgeId());
            state(ops,run,"BLOCKED",unavailable.getMessage(),issue);return;
        }
        var authority=controller.atsEnabled()?directedSignal(level,controller,position):null;
        var distances=orderedDistances(planned,position,run);
        Double distance=distances.isEmpty()?null:distances.getFirst();
        if(distance==null && returnRoute!=null && returnRoute.meters()>=0 && returnRoute.meters()<=.75)
            distance=-returnRoute.meters();
        boolean passedOnItinerary=false;
        if(distance==null && step.action()==RailwayOperations.Action.PASS){
            var crossed=returnPath(position,run,step,signals);
            if(crossed!=null && crossed.meters()>=0){distance=-crossed.meters();passedOnItinerary=true;}
        }
        if(distance==null){var reverse=TrackPath.reversed(position);if(reverse!=null){Double behind=TrackPath.distance(TrackPath.forward(reverse,10,signals),step.edgeId(),step.fromNodeId(),step.position(),false);if(behind!=null&&behind>=0&&behind<10)distance=-behind;}}

        if(ManualTimetable.atPlatform(position,platform) && (distance==null || distance<-.75)){
            halt(controller,throttle,brake);state(ops,run,"BRAKING","在目标股道内停车");return;
        }
        if(distance==null){halt(controller,throttle,brake);state(ops,run,"BLOCKED","目标轨道不可达，请核对路径点与实际行车方向",RailwayOperations.Issue.track("路径",step.edgeId()));return;}
        double speed=Math.abs(position.speed());
        run.distanceStep=run.step;run.distanceCycle=run.cycle;run.distanceKnown=true;run.lastSpeed=speed;run.remaining=distance;run.lastObserved=now;
        if((step.action()==RailwayOperations.Action.ATTACH||step.action()==RailwayOperations.Action.DETACH)&&(Math.abs(distance)<=3||!run.operationStage.isEmpty())) {
            if(!directMode)CouplingControls.command(throttle,0);
            if(Set.of("CHARGE","DONE").contains(run.operationStage)&&!departurePermitted(level,ops,run,controller,throttle,brake,authority)){AutomaticCoupling.hold(level,ops,run);return;}
            var result=AutomaticCoupling.tick(level,ops,run,step);
            if(result.approach()) {
                var shuntSignal = controller.atsEnabled() ? observedSignal(level,controller,authority) : null;
                if (shuntSignal != null && shuntSignal.coupling()) {
                    var target = VehicleEnds.resolve(level,step.targetEndId());
                    var sample = target == null ? null : jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.sample(level,target.port().module().getParentPos());
                    if (sample == null || !shuntSignal.couplingTarget().equals(sample.trainId())) {
                        halt(controller,throttle,brake);state(ops,run,"BLOCKED","连挂许可指定的车辆与时刻表目标不符");return;
                    }
                }
                if(!signalPermits(level,ops,run,controller,authority)){signalStop(level,ops,run,controller,throttle,brake,authority);return;}
                if(distance<-.75||!AutomaticCoupling.approachAligned(level,step,position)){halt(controller,throttle,brake);state(ops,run,"BLOCKED","调车接近方向未对准，或已越过连挂点");return;}
                if(directMode)direct(controller,speed<.15?.3/(controller.traction().maxKmh()/3.6):0,speed>.3?.3:0,run.reversalTarget==null?driveDirection:run.reversalTarget);
                else if(speed>.3)commandBrake(brake,.3,false);else {commandBrake(brake,0,false);if(charged(modules)&&speed<.15)CouplingControls.command(throttle,1);}
            }else if(!run.operationStage.equals("CHARGE")&&!run.operationStage.equals("DONE")) {
                if(directMode)direct(controller,0,1,run.reversalTarget==null?driveDirection:run.reversalTarget);else commandBrake(brake,1,false);
            }
            state(ops,run,result.state(),result.reason());
            if(result.complete()){
                if(!departurePermitted(level,ops,run,controller,throttle,brake,authority)){AutomaticCoupling.hold(level,ops,run);return;}
                if(step.action()==RailwayOperations.Action.ATTACH){
                    for(UUID endId:new UUID[]{step.vehicleEndId(),step.targetEndId()}){var end=VehicleEnds.resolve(level,endId);if(end==null){AutomaticCoupling.hold(level,ops,run);return;}releaseBrake(end.brake());}
                    if(!directMode&&!charged(modules)){state(ops,run,"CHARGING","等待连挂后实际制动缓解");return;}
                }
                run.state="WORKING";ops.completeAction(run.id,run.actionId(),run.step);
            }return;
        }
        // The one-metre tolerance must never remove the next branch from the itinerary
        // while the reference point is still on the approach to a switch.
        if(step.action()==RailwayOperations.Action.PASS && (passedOnItinerary || distance<0
                || distance<=1 && matches(position.edge(),step))) {
            if(distance < -10 && !passedOnItinerary && !matches(position.edge(),step)){halt(controller,throttle,brake);state(ops,run,"FAULT","通过点越过范围");return;}
            run.state="RUNNING";ops.completeAction(run.id,run.actionId(),run.step);return;
        }
        // When automation collects a train already berthed manually, let it start under signal
        // authority and keep that arrival until the vehicle physically clears the stop.
        boolean manualStop=run.actionId().equals(run.manualArrivalAction)&&run.arrived>=0
                &&(step.action()==RailwayOperations.Action.STOP||step.action()==RailwayOperations.Action.ORIGIN);
        if(doorStop && platform==null && Math.abs(distance)<=.75 && RailwayOperations.stopped(speed)){
            halt(controller,throttle,brake);
            if(step.trackId()!=null){state(ops,run,"BLOCKED","指定股道无法定位，等待开门");return;}
            if(run.arrived<0){run.arrived=now;ops.setDirty();}
            finishDoorStop(level,ops,run,controller,doorCab,modules,brake,reverser,driveDirection,directMode);
            return;
        }
        if(run.doorsOpenedAt!=null){
            halt(controller,throttle,brake);
            TimetableDoors.update(level,ops,run,controller,doorCab,level.getGameTime(),true,driveDirection<0);
            return;
        }
        if(!doorStop && manualStop && distance<=.75){
            if(distance<-.75&&!RailwayOperations.stopped(speed)){run.state="RUNNING";ops.completeAction(run.id,run.actionId(),run.step);return;}
            if(!run.departureDue(now)){
                halt(controller,throttle,brake);state(ops,run,"DWELL","等待发车时刻与最短停站");return;
            }
            if(!departurePermitted(level,ops,run,controller,throttle,brake,authority))return;
            if(directMode)direct(controller,Math.min(.25,step.speedLimit()/Math.max(1,controller.traction().maxKmh())),0,driveDirection);
            else{
                commandBrake(brake,0,false);
                if(!charged(modules)||!auxiliaryReady(controller)){state(ops,run,"CHARGING","等待发车缓解");return;}
                if(reverserSign(reverser)==0&&!commandReverser(reverser,1)){halt(controller,throttle,brake);state(ops,run,"BLOCKED","等待换向器就绪");return;}
                CouplingControls.command(throttle,1);
            }
            state(ops,run,"DEPARTING","等待车头实际驶离停车点");return;
        }
        boolean stopped=RailwayOperations.stopped(speed);
        // Allow for the steam train settling against its couplers after the last brake application.
        boolean approachingTerminal = directMode && controller.traction().steam()
                && step.action()==RailwayOperations.Action.TERMINATE && run.arrived<0 && speed>.01;
        if(platform==null && step.action()!=RailwayOperations.Action.PASS
                && distance>=-.75 && distance<=(approachingTerminal?.60:.75) && stopped) {
            if(!directMode)CouplingControls.command(throttle,0);
            if(run.arrived<0){run.arrived=now;ops.setDirty();}
            if(!run.departureDue(now)){if(directMode)direct(controller,0,1,run.reversalTarget==null?driveDirection:run.reversalTarget);else commandBrake(brake,1,false);state(ops,run,"DWELL","等待出发时间与最小停站时间");return;}
            if(step.action()==RailwayOperations.Action.REVERSE
                    && !reverseAtStop(ops,run,controller,modules,brake,reverser,driveDirection,directMode))return;
            if(step.action()!=RailwayOperations.Action.TERMINATE&&step.action()!=RailwayOperations.Action.REVERSE&&step.action()!=RailwayOperations.Action.LOOP) {
                if(!departurePermitted(level,ops,run,controller,throttle,brake,authority))return;
                if(!directMode) {
                    commandBrake(brake,0,false);
                    if(!charged(modules)){state(ops,run,"CHARGING","等待 BP ≥ 450 kPa 且 BC ≤ 30 kPa 的有效反馈");return;}
                    if(!auxiliaryReady(controller)){state(ops,run,"CHARGING","正在补充副风缸，等待 AUX ≥ 400 kPa 再发车");return;}
                    if(reverserSign(reverser)==0&&!commandReverser(reverser,1)){state(ops,run,"FAULT","换向器拒绝前进");return;}
                }
            }
            if(step.action()==RailwayOperations.Action.TERMINATE||step.action()==RailwayOperations.Action.LOOP) {
                if(directMode)direct(controller,0,1,run.reversalTarget==null?driveDirection:run.reversalTarget);else commandBrake(brake,1,false);
            }
            run.state="DWELL";ops.completeAction(run.id,run.actionId(),run.step);return;
        }
        if(step.action()!=RailwayOperations.Action.PASS&&distance<-.75){halt(controller,throttle,brake);state(ops,run,"FAULT","停车目标越标 "+String.format(Locale.ROOT,"%.2f m",-distance));return;}

        var signal=controller.atsEnabled()?observedSignal(level,controller,authority):null;
        if(controller.atsEnabled() && !signalPermits(ops,run,authority,signal)){signalStop(level,ops,run,controller,throttle,brake,authority);return;}
        var pressure=pressures(modules);
        if(!directMode&&pressure==null){halt(controller,throttle,brake);state(ops,run,"BLOCKED","BP / BC 实时反馈不可用");return;}
        if(!directMode&&pressure[0]<300){CouplingControls.command(throttle,0);commandBrake(brake,1,true);state(ops,run,"FAULT","制动管压力异常降低，请检查断管与紧急制动");return;}
        double limit=step.speedLimit()/3.6;
        if(run.step>0 && planned.size()>1){
            var previous=run.route.steps().get(run.step-1);
            if(previous.action()==RailwayOperations.Action.PASS && matches(planned.get(1),previous))
                limit=Math.min(limit,previous.speedLimit()/3.6);
        }
        int signalPower=signal==null?0:signal.power();
        if(signal!=null && signal.coupling())limit=Math.min(limit,SignalRuntimeAccess.TrainSignal.COUPLING_KMH/3.6);
        else if(signalPower>=4)limit=Math.min(limit,25/3.6);else if(signalPower>=3)limit=Math.min(limit,45/3.6);
        double maxBrake=controller.serviceDeceleration.get()*limits.brakedFraction();
        boolean passPoint=step.action()==RailwayOperations.Action.PASS;
        double target=passPoint?limit:Math.min(limit,curve.ceiling(distance,speed,0));
        double brakeDistance=distance, endSpeed=passPoint?limit:0;
        if (step.action()==RailwayOperations.Action.PASS) {
            for(int i=run.step+1;i<run.route.steps().size();i++){
                var future=run.route.steps().get(i);
                int offset=i-run.step;
                if(offset>=distances.size()){
                    halt(controller,throttle,brake);
                    state(ops,run,"BLOCKED","未能沿已发布经由测得下一停车点距离",RailwayOperations.Issue.track("路径",future.edgeId()));
                    return;
                }
                double remaining=distances.get(offset);
                boolean pass=future.action()==RailwayOperations.Action.PASS;
                double nextSpeed=pass ? future.speedLimit()/3.6 : 0;
                double envelope=curve.ceiling(remaining,speed,nextSpeed);
                if(envelope<target){target=envelope;brakeDistance=remaining;endSpeed=nextSpeed;}
                if(!pass) break;
            }
        }
        // Signal grades cover only two sections, which can be much shorter than
        // the stopping distance. Plan to the first denied entrance on this leg.
        var stop = authority == null || distances.isEmpty() ? null :
                SignalRuntimeAccess.provider().firstStopAhead(authority, planned, position.position(),
                        Math.min(distances.getLast(), curve.signalHorizon(speed)) + nose);
        boolean brakingForSignal = false;
        if (stop != null) {
            double available = stop.meters() - nose - SIGNAL_CLEARANCE_METERS;
            // Slack settling on a grade must not re-apply power at the edge of the stop band.
            // Re-evaluate the authority every tick so a new stop further ahead can be approached.
            boolean holding = "BLOCKED".equals(run.state) && run.issue != null
                    && "信号".equals(run.issue.group()) && !stop.section().isEmpty()
                    && stop.section().equals(run.issue.section());
            if (available <= .75 || holding && available <= 1.25) {
                halt(controller, throttle, brake);
                state(ops, run, "BLOCKED", "等待前方信号开放 · " + stop.name(),
                        new RailwayOperations.Issue("信号", stop.edge(), "", stop.section(), "", "", false));
                return;
            }
            double ceiling = curve.ceiling(available, speed, 0);
            if (ceiling < target) {
                target = ceiling;
                brakeDistance = available;
                endSpeed = 0;
                brakingForSignal = true;
            }
        }
        if (com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.ENABLED
                && directMode && controller.atsEnabled() && !controller.emergency()
                && (run.placement == null || run.placement.unattended()) && !run.ignoreMissingSignal
                && ConsistService.permitsDesk(level,run,position.vehicle(),controller)
                && run.returnDirection == 0 && run.reversalTarget == null && run.arrived < 0
                && (berthAction(run.nextOperation().action()) || run.nextOperation().action() == RailwayOperations.Action.REVERSE)
                && authority != null && signal != null && signal.permitsMovement()
                && !signal.coupling() && !brakingForSignal && !distances.isEmpty() && distances.getLast() > 48
                && (level.getGameTime() % 20 == 0 || RailwayOperations.stopped(speed))) {
            double leg = distances.getLast();
            double safeLimit = Math.min(limit,controller.traction().maxKmh()/3.6);
            for (int i=1; i<distances.size(); i++)
                safeLimit = Math.min(safeLimit,run.route.steps().get(run.step+i).speedLimit()/3.6);
            var denied = SignalRuntimeAccess.provider().firstStopAhead(authority,planned,position.position(),
                    Math.min(4096,leg)+nose);
            if (denied == null || denied.meters() > leg+nose+SIGNAL_CLEARANCE_METERS) {
                var train = jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,controller.getParentPos());
                com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.offer(level,run,position,train,distances,
                        safeLimit,controller,maxBrake);
            }
        }
        if (com.shanhaii.omiyadashpanels.operations.shadow.ShadowComparison.ENABLED
                && controller.automatic() && !controller.traction().steam()
                && berthAction(step.action()) && run.returnDirection == 0 && run.reversalTarget == null
                && authority != null && distance > 0 && limit > 0) {
            com.shanhaii.omiyadashpanels.operations.shadow.ShadowComparison.observe(
                    run, level.getGameTime(), distance, speed, limit, brakeDistance,
                    curve.acceleration(), curve.deceleration());
        }
        if(!directMode&&reverserSign(reverser)==0 && RailwayOperations.stopped(speed))commandReverser(reverser,1);
        double error=target-speed;
        int directDirection=run.reversalTarget==null?driveDirection:run.reversalTarget;
        boolean approachingBrakeCurve=endSpeed<speed && target<limit && speed>=target*.96;
        if(error<-.05 || approachingBrakeCurve){
            // The curve's local speed is an instantaneous ceiling. Brake to the endpoint
            // speed over the remaining distance, and correct an excess above the ceiling now.
            double demand=Math.max(brakingDemand(speed,endSpeed,brakeDistance,maxBrake),
                    Math.clamp(-error/(maxBrake*.5),0,1));
            observed.command(demand,speed);
            if(directMode)direct(controller,0,demand,directDirection);
            else {CouplingControls.command(throttle,0);commandServiceBrake(brake,Math.max(.15,demand),pressure);}
        } else if(error>.05){
            // Recheck the current mechanical consist on a green after a signal stop. Trailers
            // can still have service pressure even though the engine is ready to pull.
            boolean restarting = "BLOCKED".equals(run.state) && run.issue!=null && "信号".equals(run.issue.group())
                    || "CHARGING".equals(run.state);
            if (directMode && controller.traction().steam() && restarting && RailwayOperations.stopped(speed)
                    && CouplingPanels.body(controller) instanceof ServerSubLevel engine) {
                var bodies=TrainDynamicsSampler.connectedBodies(level,engine).stream()
                        .map(ServerSubLevel::getUniqueId).toList();
                String waiting=DepartureAir.waiting(level,bodies,engine.getUniqueId());
                if (!waiting.isEmpty()) {
                    DIRECT.put(controller,new DirectCommand(0,1,0,true));
                    state(ops,run,"CHARGING",waiting);
                    return;
                }
            }
            observed.command(0,speed);
            if(directMode)direct(controller,Math.clamp(target/(controller.traction().maxKmh()/3.6),0,1),0,directDirection);
            else {commandBrake(brake,0,false);if(charged(modules))CouplingControls.command(throttle,(int)Math.clamp(Math.ceil(controller.traction().enabled()?target*3.6/controller.traction().maxKmh()*maxThrottle(throttle):error),1,maxThrottle(throttle)));else CouplingControls.command(throttle,0);}
        } else {
            observed.command(0,speed);
            if(directMode)direct(controller,0,0,directDirection);else {CouplingControls.command(throttle,0);commandBrake(brake,0,false);}
        }
        String reason = brakingForSignal
                ? String.format(Locale.ROOT,"前方禁行 %s · 车头余 %.1f m · 目标 %.1f km/h",stop.name(),stop.meters()-nose,target*3.6)
                : String.format(Locale.ROOT,"目标 %.1f m · %.1f km/h",distance,target*3.6);
        state(ops,run,run.step==0 && run.arrived<0?"APPROACH_ORIGIN":"RUNNING",reason);
    }
    private static double stopSpeed(double distance,double speed,double deceleration){
        return Math.sqrt(2*deceleration*availableBrakingDistance(distance,speed));
    }
    private static double availableBrakingDistance(double distance,double speed){
        return Math.max(0,distance-STOP_MARGIN_METERS-Math.max(0,speed)*.10);
    }
    private static double brakingDemand(double speed,double target,double distance,double maxDeceleration){
        if(!(maxDeceleration>0)||!Double.isFinite(maxDeceleration)||speed<=target)return 0;
        double available=availableBrakingDistance(distance,speed);
        if(available<=1e-6)return 1;
        double required=(speed*speed-target*target)/(2*available);
        return Math.clamp(required/maxDeceleration,0,1);
    }
    /** Resolve successive markers in travel order, including later visits to the same directed edge. */
    private static List<Double> orderedDistances(List<TrackEdge> path,RailPosition position,RailwayOperations.Run run){
        var result=new ArrayList<Double>();
        int cursor=0;
        double base=-position.position(),previous=Double.NEGATIVE_INFINITY;
        for(int i=run.step;i<run.route.steps().size();i++){
            var goal=run.route.steps().get(i);
            while(cursor<path.size()){
                var edge=path.get(cursor);
                double meters=base+goal.position()*edge.getLength();
                if(matches(edge,goal) && meters>=previous-1e-6){
                    result.add(meters);previous=meters;break;
                }
                base+=edge.getLength();cursor++;
            }
            if(cursor==path.size() || goal.action()!=RailwayOperations.Action.PASS)break;
        }
        return result;
    }

    private static boolean matches(TrackEdge edge,RailwayOperations.Step point){
        return RailIds.edge(edge).equals(point.edgeId()) && RailIds.node(edge.node1).equals(point.fromNodeId());
    }

    private record ReturnPath(RailPosition reverse,List<TrackEdge> edges,double meters) {}

    private static ReturnPath returnPath(RailPosition p,RailwayOperations.Run run,RailwayOperations.Step stop,DispatchSavedData signals){
        var reverse=TrackPath.reversed(p);
        if(reverse==null)return null;
        if(matches(p.edge(),stop))return new ReturnPath(reverse,List.of(reverse.edge()),p.position()-stop.position()*p.edge().getLength());
        // A later visit to the current approach edge on a loop is not evidence of an overrun.
        var steps=run.route.steps();
        if(run.returnDirection==0 && run.step>0 && matches(p.edge(),steps.get(run.step-1)))return null;
        // Walk back along the published departure leg, regardless of current turnout settings.
        int last=run.step+1;
        while(last<steps.size() && !matches(p.edge(),steps.get(last)) && steps.get(last).action()==RailwayOperations.Action.PASS)last++;
        if(last<steps.size() && matches(p.edge(),steps.get(last))){
            var edges=new ArrayList<TrackEdge>();var edge=reverse.edge();edges.add(edge);
            double base=-reverse.position();
            for(int i=last-1;i>=run.step;i--){
                var goal=steps.get(i);
                if(RailIds.edge(edge).equals(goal.edgeId()) && RailIds.node(edge.node2).equals(goal.fromNodeId()))continue;
                var from=edge;
                edge=p.graph().getConnectionsFrom(from.node2).values().stream()
                        .filter(e->OperationalPathfinder.canFollow(from,e) && RailIds.edge(e).equals(goal.edgeId())
                                && RailIds.node(e.node2).equals(goal.fromNodeId())).findFirst().orElse(null);
                if(edge==null)return null;
                base+=from.getLength();edges.add(edge);
            }
            return new ReturnPath(reverse,edges,base+(1-stop.position())*edge.getLength());
        }
        // Beyond the last published edge, only extend a previously observed approach or return.
        boolean tracked=run.distanceKnown && run.distanceStep==run.step && run.distanceCycle==run.cycle;
        boolean terminal=stop.action()==RailwayOperations.Action.TERMINATE;
        if(!tracked && !terminal)return null;
        if(terminal && run.returnDirection==0){
            for(int i=run.step-1;i>=0;i--){
                var earlier=steps.get(i);
                if(matches(p.edge(),earlier))return null;
                if(earlier.action()!=RailwayOperations.Action.PASS)break;
            }
        }
        double movement=Math.max(3,Math.abs(p.speed())*.2+1);
        double horizon=tracked?Math.abs(run.remaining)+movement:0;
        if(terminal && !tracked)horizon=100000;
        var edges=new ArrayList<TrackEdge>();
        for(var segment:TrackPath.forward(reverse,horizon,signals).segments()){
            edges.add(segment.edge());
            if(!segment.id().equals(stop.edgeId()) || !RailIds.node(segment.edge().node2).equals(stop.fromNodeId()))continue;
            double meters=segment.distance(stop.position(),stop.fromNodeId());
            if(meters>=0 && meters<=horizon && (terminal || run.returnDirection!=0 || run.remaining+meters<=movement))
                return new ReturnPath(reverse,edges,meters);
        }
        return null;
    }

    private static boolean recoverStop(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,
            List<Module> modules,RailPosition p,Module throttle,Module brake,Module reverser,RailwayOperations.Step step,
            int driveDirection,boolean directMode,DispatchSavedData signals,ReturnPath path){
        if(run.returnDirection==0){
            if(path==null || path.meters()<=.75)return false;
            run.returnDirection=driveDirection;ops.setDirty();
        }
        if(path==null){
            halt(controller,throttle,brake);state(ops,run,"BLOCKED","回标经由无法确认，等待定位或道岔恢复");return true;
        }
        double meters=path.meters(),speed=Math.abs(p.speed());
        run.remaining=-meters;run.distanceKnown=true;run.distanceStep=run.step;run.distanceCycle=run.cycle;
        run.lastObserved=(long)ops.seconds();run.lastSpeed=speed;
        if(!run.returnMoving || meters<=.75 || p.speed()>=RailwayOperations.STOPPED_SPEED){
            halt(controller,throttle,brake);
            if(!RailwayOperations.stopped(speed)){state(ops,run,"BRAKING","越标回停，正在制动至停稳");return true;}
            int direction=meters<=.75?run.returnDirection:-run.returnDirection;
            if(!directMode && reverserSign(reverser)!=direction){
                var feedback=pressures(modules);
                if(feedback==null || feedback[1]<100 || !commandReverser(reverser,direction) || reverserSign(reverser)!=direction){
                    state(ops,run,"BRAKING","回标换向，等待停车制动及换向器确认");return true;
                }
            }
            if(meters<=.75){
                if(directMode)run.automaticDirection=run.returnDirection;
                run.returnDirection=0;run.returnMoving=false;ops.setDirty();return false;
            }
            run.returnMoving=true;ops.setDirty();
        }
        var train=jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,controller.getParentPos());
        OperationalChunkTickets.approach(level,run,path.reverse(),path.edges(),train);
        try{
            ROUTES.lineAutomatic(signals,p.graph(),path.edges(),run,level.getGameTime(),train==null?"":train,
                    meters,path.reverse().position(),null,step);
        }catch(StationRouteService.RouteBlocked conflict){
            halt(controller,throttle,brake);state(ops,run,"BLOCKED",conflict.getMessage(),conflict.issue);return true;
        }
        var authority=controller.atsEnabled()?directedSignal(level,controller,path.reverse()):null;
        if(!departurePermitted(level,ops,run,controller,throttle,brake,authority))return true;
        double decel=controller.serviceDeceleration.get()*consistLimits(level,controller,p,directMode).brakedFraction();
        double target=Math.min(Math.min(3,step.speedLimit())/3.6,stopSpeed(meters,speed,.6*decel));
        double demand=speed>target ? Math.max(.15,brakingDemand(speed,0,meters,decel)) : 0;
        if(directMode)direct(controller,speed<target-.015?target*3.6/controller.traction().maxKmh():0,demand,-run.returnDirection);
        else{
            var air=pressures(modules);
            if(air==null || air[0]<300){halt(controller,throttle,brake);state(ops,run,"BLOCKED","回标等待有效制动管压力");return true;}
            if(demand>0)commandServiceBrake(brake,demand,air);else commandBrake(brake,0,false);
            CouplingControls.command(throttle,demand==0 && speed<target-.015 && charged(modules)?1:0);
        }
        state(ops,run,"RUNNING",String.format(Locale.ROOT,"低速倒回经停标位，剩余 %.2f m",meters));return true;
    }

    // A stop may be accepted just before the edge that contains the marker.
    // Older runs could also retire a PASS early. Keep that directed connection
    // until the reference point enters it, without repeating the completed action.
    private static TrackEdge earlyPassEdge(RailwayOperations.Run run,RailPosition position){
        var steps=run.route.steps();
        if(run.step<1)return null;
        var marker=steps.get(run.step-1);
        boolean pass=marker.action()==RailwayOperations.Action.PASS;
        if(pass && (run.step<2 || !matches(position.edge(),steps.get(run.step-2))))return null;
        if(!pass && marker.action()!=RailwayOperations.Action.ORIGIN && marker.action()!=RailwayOperations.Action.STOP)return null;
        var approach=position.edge();
        double remaining=approach.getLength()-position.position();
        double tolerance=pass?1:.75;
        if(remaining>tolerance || matches(approach,marker))return null;
        for(var branch:position.graph().getConnectionsFrom(approach.node2).values()){
            if(matches(branch,marker) && OperationalPathfinder.canFollow(approach,branch)
                    && remaining+marker.position()*branch.getLength()<=tolerance+1e-6)return branch;
        }
        return null;
    }

    /** Follow the published edge sequence. Only the approach to its first point is freely planned. */
    private static List<com.simibubi.create.content.trains.graph.TrackEdge> plannedEdges(
            RailwayOperations ops,RailwayOperations.Run run,RailPosition position,List<Module> modules,Module throttle,Module brake,Module reverser,TrainControlModule controller,long tick,int planningStep) {
        var current=position.edge();
        String id=jp.omiyalab.omiyasignals.rail.RailIds.edge(current);
        String from=jp.omiyalab.omiyasignals.rail.RailIds.node(current.node1);
        List<String> ids=new ArrayList<>(), directions=new ArrayList<>();
        var step=run.route.steps().get(planningStep);
        if(planningStep==0 && !run.actionId().equals(run.manualArrivalAction) && (!id.equals(step.edgeId()) || !from.equals(step.fromNodeId()) || step.position()*current.getLength()<position.position()-.75)) {
            boolean onPath=run.entryPath!=null && run.entryPath.stream().anyMatch(w->w.edgeId().equals(id)&&w.fromNodeId().equals(from));
            if(!onPath){
                var start=new OperationalPathfinder.Point(id,from,Math.clamp(position.position()/current.getLength(),0,1));
                var end=new OperationalPathfinder.Point(step.edgeId(),step.fromNodeId(),step.position());
                var failure=failedEntries.get(run);
                if(failure!=null && failure.edge.equals(id) && failure.from.equals(from) && tick<failure.retryAt)
                    throw new IllegalArgumentException(failure.reason);
                OperationalPathfinder.Result result;
                try {
                    result=OperationalPathfinder.find(start,end,false,true,true);
                    failedEntries.remove(run);
                } catch(IllegalArgumentException e){
                    failedEntries.put(run,new EntryFailure(id,from,tick+20,e.getMessage()));
                    throw e;
                }
                if(!result.start().fromNodeId().equals(from)){
                    halt(controller,throttle,brake);
                    if(!RailwayOperations.stopped(position.speed()))
                        throw new VehicleUnavailable("驶向始发点前等待停稳并制动换向");
                    boolean directMode=controller.traction().full();
                    int currentSign=directMode && run.automaticDirection!=0?run.automaticDirection:travelDirection(reverser);
                    if(!selectDirection(ops,run,controller,modules,brake,reverser,-currentSign,directMode))
                        throw new VehicleUnavailable(run.reason);
                    throw new VehicleUnavailable("已换向，重新确认始发进路");
                }
                run.entryPath=new ArrayList<>();
                run.entryPath.add(new OperationalPathfinder.Waypoint(id,from,start.position(),0));
                run.entryPath.addAll(result.points());ops.setDirty();
            }
            boolean reached=false;
            for(var point:run.entryPath){
                reached |= point.edgeId().equals(id)&&point.fromNodeId().equals(from);
                if(reached){ids.add(point.edgeId());directions.add(point.fromNodeId());}
            }
        }
        for(int i=planningStep;i<run.route.steps().size();i++){
            var point=run.route.steps().get(i);
            ids.add(point.edgeId());directions.add(point.fromNodeId());
            if(point.action()!=RailwayOperations.Action.PASS)break;
        }
        var edges=new ArrayList<com.simibubi.create.content.trains.graph.TrackEdge>();
        edges.add(current);
        if(planningStep==run.step){
            var branch=earlyPassEdge(run,position);
            if(branch!=null){
                edges.add(branch);
                current=branch;
            }
        }
        for(int i=0;i<ids.size();i++){
            String next=ids.get(i), dir=directions.get(i);
            if(jp.omiyalab.omiyasignals.rail.RailIds.edge(current).equals(next) &&
                    jp.omiyalab.omiyasignals.rail.RailIds.node(current.node1).equals(dir))continue;
            var options=position.graph().getConnectionsFrom(current.node2).values();
            var previous=current;
            current=options.stream().filter(e->jp.omiyalab.omiyasignals.rail.RailIds.edge(e).equals(next)
                    && jp.omiyalab.omiyasignals.rail.RailIds.node(e.node1).equals(dir)
                    && OperationalPathfinder.canFollow(previous,e)).findFirst().orElse(null);
            if(current==null && i==0 && planningStep>0){
                var berth=ManualTimetable.platform(DispatchSavedData.get(controller.parentBlockEntity.getLevel().getServer()),
                        run.route.steps().get(planningStep-1));
                if(ManualTimetable.atPlatform(position,berth)){
                    var link=OperationalPathfinder.find(new OperationalPathfinder.Point(id,from,position.position()/previous.getLength()),
                            new OperationalPathfinder.Point(next,dir,step.position()),false,false,true);
                    for(var waypoint:link.points()){
                        if(waypoint.edgeId().equals(id) && waypoint.fromNodeId().equals(from))continue;
                        if(!waypoint.edgeId().equals(next) && !berth.edgeIds().contains(waypoint.edgeId()))
                            throw new IllegalArgumentException("从停车位置至时刻表经由的连接超出所选股道");
                        current=position.graph().getConnectionsFrom(edges.getLast().node2).values().stream()
                                .filter(e->jp.omiyalab.omiyasignals.rail.RailIds.edge(e).equals(waypoint.edgeId())
                                        && jp.omiyalab.omiyasignals.rail.RailIds.node(e.node1).equals(waypoint.fromNodeId()))
                                .findFirst().orElseThrow(()->new IllegalArgumentException("股道经由已变化"));
                        edges.add(current);
                    }
                    if(current!=null)continue;
                }
            }
            if(current==null){
                // A through point can be crossed between two server ticks.
                if(i==0 && step.action()==RailwayOperations.Action.PASS) break;
                throw new IllegalArgumentException("计划路径与实际轨道或行驶方向不符");
            }
            edges.add(current);
        }
        return edges;
    }
    private static final class VehicleUnavailable extends IllegalArgumentException {
        VehicleUnavailable(String reason){super(reason);}
    }
    private static Module role(List<Module> modules,String name){if(name.isBlank())return null;var matches=modules.stream().filter(m->m.getName().equals(name)).toList();return matches.size()==1?matches.getFirst():null;}
    // A stationary responder has no velocity bearing. Read permission in the
    // calibrated driving direction on the axle's graph, retaining the consist occupancy ID.
    public static jp.omiyalab.omiyasignals.compat.PhysicalSignalSample atsSample(ServerLevel level,TrainControlModule controller){
        var cab=PhysicalTraction.cab(controller);
        var facing=cab!=null&&cab.forward!=null?cab.forward:controller.parentBlockEntity.getBlockState().getValue(AbstractPanelBlock.FACING);
        var sign=PhysicalTraction.reverserSign(controller,PhysicalTraction.cabModules(controller));
        var run=controller.automatic()?CabNavigation.matchingRun(level,controller):null;
        if(run!=null && run.returnDirection!=0){
            var arrival=RailPosition.sample(level,controller.getParentPos(),run.returnDirection<0?facing.getOpposite():facing,controller.effectiveOffset());
            var reference=arrival!=null && run.returnMoving?TrackPath.reversed(arrival):arrival;
            return reference==null?null:directedSignal(level,controller,reference);
        }
        if(controller.automatic() && controller.traction().full()){
            if(run!=null && run.automaticDirection!=0)sign=run.automaticDirection;
        }
        var p=RailPosition.sample(level,controller.getParentPos(),sign!=null&&sign<0?facing.getOpposite():facing,controller.effectiveOffset());
        if(p!=null)return directedSignal(level,controller,p);
        return null;
    }
    private static jp.omiyalab.omiyasignals.compat.PhysicalSignalSample directedSignal(ServerLevel level,TrainControlModule c,RailPosition p){
        var train=jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.trainId(level,c.getParentPos());
        if(train==null)return null;
        var edge=p.edge();
        var heading=p.speed()<=-RailwayOperations.STOPPED_SPEED?edge.node1:edge.node2;
        return new jp.omiyalab.omiyasignals.compat.PhysicalSignalSample(train,level.dimension().location().toString(),
                jp.omiyalab.omiyasignals.rail.RailIds.edge(edge),jp.omiyalab.omiyasignals.rail.RailIds.node(heading),p.speed(),
                jp.omiyalab.omiyasignals.rail.RailIds.fraction(edge,p.position()));
    }
    private static SignalRuntimeAccess.TrainSignal observedSignal(ServerLevel level,TrainControlModule c,jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample){
        return sample==null?SignalRuntimeAccess.provider().sampleTrain(level,c.getParentPos()):SignalRuntimeAccess.provider().signalForTrain(sample);
    }
    private static boolean departurePermitted(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,Module throttle,Module brake,jp.omiyalab.omiyasignals.compat.PhysicalSignalSample authority){
        if(!signalPermits(level,ops,run,controller,authority)){signalStop(level,ops,run,controller,throttle,brake,authority);return false;}
        return true;
    }
    private static boolean signalPermits(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample){
        if(!controller.atsEnabled())return true;
        return signalPermits(ops,run,sample,observedSignal(level,controller,sample));
    }
    private static boolean signalPermits(RailwayOperations ops, RailwayOperations.Run run,
            jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample, SignalRuntimeAccess.TrainSignal signal){
        boolean bypass=ops.permitsMissing(run,sample,signal);
        return signal!=null?signal.permitsMovement():bypass;
    }
    private static void signalStop(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,Module throttle,Module brake,jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample){
        halt(controller,throttle,brake);
        var problem=sample==null?new SignalRuntimeAccess.SignalProblem(
                jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.unavailable(level,controller.getParentPos()),"","",true)
                :SignalRuntimeAccess.provider().diagnose(sample);
        state(ops,run,"BLOCKED",problem.message(),new RailwayOperations.Issue(problem.vehicle()?"车辆":"信号",problem.edge(),"",problem.section(),"","",problem.missingSignalBypassAvailable()));
    }
    private static boolean tractionType(Module m){return CombinedHandle.matches(m)||m instanceof ThrottleModule||m instanceof ElectricControllerModule||m instanceof MNotchControllerModule n&&n.isThrottle();}
    private static boolean isReverser(Module module){return module instanceof KeyedReverserModule||module instanceof ReverserControllerModule;}
    private static int reverserSign(Module module){
        if(module instanceof KeyedReverserModule keyed)return Integer.signum(keyed.getPosition());
        if(module instanceof ReverserControllerModule controller)return controller.getAnalog()>0?1:-1;
        return 0;
    }
    private static boolean commandReverser(Module module,int direction){
        if(module instanceof KeyedReverserModule)return CouplingControls.command(module,direction);
        if(module instanceof ReverserControllerModule)return CouplingControls.command(module,direction>0);
        return false;
    }
    public static boolean isBrake(Module m){return CombinedHandle.matches(m)||m instanceof MultiValveModule||m instanceof SingleValveModule||m instanceof MNotchControllerModule n&&!n.isThrottle();}
    private static int maxThrottle(Module m){
        if (m instanceof Instruments.Control lever && lever.combined() != null) return lever.combined().power.length;
        return m instanceof MNotchControllerModule n?n.getMaxPosition():m instanceof ElectricControllerModule?ElectricControllerModule.MAX_POSITION:ThrottleModule.MAX_POSITION;}
    private static boolean auxiliaryReady(TrainControlModule c){
        var body=CouplingPanels.body(c);
        if(!c.traction().enabled()||body==null)return true;
        for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
            if(be instanceof cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity air && air.isLocomotive()
                    && !air.isSingleValveOnly() && air.getAuxiliaryPressure()<400)return false;
        return true;
    }
    public static boolean charged(List<Module> modules) {var p=pressures(modules);return p!=null&&DepartureAir.released(p[0],p[1]);}
    public static double[] pressures(List<Module> modules) {
        for(var m:modules)if(m instanceof TrainControlModule c&&c.traction().enabled()&&CouplingPanels.body(c) instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel body){
            var p=PhysicalTraction.pressures(body);return p.valid()&&p.masters()==1?new double[]{p.bp(),p.bc()}:null;
        }
        Double bp=null,bc=null;
        for(Module m:modules)try {
            if(!(m instanceof com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore store))continue;
            for(var r:CabTelemetry.sample("",m).readings())if(r.unit().equals("kPa")&&Double.isFinite(r.value())) {
                // Channel labels for pressure instruments match their float sink channel names.
                if(!store.readings$values().containsKey(r.channel())||!com.shanhaii.omiyadashpanels.telemetry.ReadingFreshness.fresh(m,r.channel()))continue;
                if(r.channel().equals("BP"))bp=bp==null?r.value():Math.min(bp,r.value());
                if(r.channel().equals("BC"))bc=bc==null?r.value():Math.max(bc,r.value());
            }
        }catch(RuntimeException failure){return null;}
        return bp==null||bc==null?null:new double[]{bp,bc};
    }
    private static void direct(TrainControlModule controller,double request,double brakeDemand,int direction){
        DIRECT.put(controller,new DirectCommand(request,brakeDemand,direction));
    }
    private static void halt(TrainControlModule controller,Module throttle,Module brake){
        if(controller!=null&&controller.traction().full())direct(controller,0,1,0);
        else stop(throttle,brake);
    }
    private static int travelDirection(Module reverser){
        int sign=reverserSign(reverser);
        return sign==0?1:sign;
    }
    public static void releaseBrake(Module brake){if(brake==null)return;if(CouplingControls.read(brake) instanceof Boolean)CouplingControls.command(brake,false);else if(isBrake(brake))commandBrake(brake,0,false);}
    public static void stop(Module throttle,Module brake){if(throttle!=null)CouplingControls.command(throttle,0);if(brake!=null)commandBrake(brake,1,false);}
    /** Close the service loop using actual pressure; lap prevents a service valve exhausting indefinitely. */
    public static void commandServiceBrake(Module brake,double demand,double[] pressure) {
        if(pressure==null||pressure.length<2){commandBrake(brake,demand,false);return;}
        if(brake instanceof MultiValveModule) {
            double target=500-150*Math.clamp(demand,0,1);
            CouplingControls.command(brake,pressure[0]>target+8?1:pressure[0]<target-12?4:3);
        }else if(brake instanceof SingleValveModule) {
            double target=350*Math.clamp(demand,0,1);
            CouplingControls.command(brake,pressure[1]<target-10?1:pressure[1]>target+15?3:2);
        }else commandBrake(brake,demand,false);
    }
    private static void commandBrake(Module m,double demand,boolean emergency) {
        if(m==null)return;
        if (m instanceof Instruments.Control lever && lever.combined() != null) {
            CouplingControls.command(m, lever.combined().brakeCommand(demand, emergency));
            return;
        }
        int notch=m instanceof MultiValveModule?(emergency?0:demand>0?1:4):m instanceof SingleValveModule?(emergency?0:demand>0?1:3):emergency?0:demand>0?8-(int)Math.clamp(Math.ceil(demand*7),1,7):8;
        CouplingControls.command(m,notch);
    }
    static void state(RailwayOperations ops,RailwayOperations.Run run,String status,String reason){
        var diagnostic=switch(status){
            case "BLOCKED","FAULT","EMERGENCY","CHARGING","BRAKING","MANUAL" -> RailwayOperations.Issue.track("车辆","");
            default -> null;
        };
        state(ops,run,status,reason,diagnostic);
    }
    private static void state(RailwayOperations ops,RailwayOperations.Run run,String status,String reason,RailwayOperations.Issue issue){
        if(Set.of("FAULT","EMERGENCY","COMPLETE","CANCELLED").contains(run.state)&&!run.state.equals(status))return;
        if(!status.equals(run.state)||!reason.equals(run.reason)||!Objects.equals(run.issue,issue)){
            run.state=status;run.reason=reason;run.issue=issue;ops.setDirty();
        }
    }
}
