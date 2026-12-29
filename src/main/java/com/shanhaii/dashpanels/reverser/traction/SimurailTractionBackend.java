package com.shanhaii.dashpanels.reverser.traction;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class SimurailTractionBackend {
    /**
     * Physics can fall behind the logical server for a long consist.  A half
     * second command lease made the physics thread interpret a healthy live
     * trainline as zero throttle during those stalls, which was most visible
     * on receiving vehicles.  Keep the last server command briefly while the
     * body remains registered, then let the normal command-map cleanup remove
     * it when the train is unloaded or disconnected.
     */
    public static final long COMMAND_LEASE_NANOS = 2_000_000_000L;
    public record Command(ServerSubLevel body,TractionSettings settings,double request,int direction,
            double forwardX,double forwardY,double forwardZ,double bc,boolean pressureValid,int axles,int poweredAxles,
            double weather,boolean plus,double maxDeceleration,double brakeDemand,boolean direct,long stamp,double prototypeForce){
        // Match the brake application in PhysicalBogeyTractionMixin before the adhesion limit.
        double airBrake() {
            double application = direct ? brakeDemand : pressureValid ? bc / 400 : 0;
            return Double.isFinite(application) ? Math.clamp(application, 0, 1) : 0;
        }
    }
    public record Reading(double traction,double brake,double speed,double grade,
                          double resistance,boolean resistanceEstimated){
        public Reading(double traction,double brake,double speed,double grade){
            this(traction,brake,speed,grade,Double.NaN,true);
        }
    }
    public record DynamicsReadout(double traction,double resistance,double brake,boolean available,
                                  boolean resistanceAvailable,boolean resistanceEstimated){}
    private static final Map<PhysicsBogeyBlockEntity,Command> COMMANDS=new ConcurrentHashMap<>();
    private static final Map<Object,Reading> READINGS=new ConcurrentHashMap<>();
    private static final Map<UUID,Integer> DIRECTIONS=new HashMap<>();
    private static final Map<UUID,String> AXES=new HashMap<>();
    private static final Map<ServerSubLevel,ReceiverBrake> RECEIVERS = new WeakHashMap<>();

    /** Observe the previous lead before any desk publishes this tick's commands. */
    private static void checkReceivers(ServerLevel level, List<TrainControlModule> controllers) {
        var leads = new IdentityHashMap<ServerSubLevel, UUID>();
        for (var desk : controllers) {
            if (!desk.traction().full() || !(CouplingPanels.body(desk) instanceof ServerSubLevel body)) continue;
            var view = TrainControlNetwork.view(level,desk);
            if (view != null && view.transmitter() != null
                    && CouplingPanels.body(view.transmitter()) instanceof ServerSubLevel source && source != body
                    && desk.status() == TrainControlModule.RECEIVING) {
                leads.put(body,source.getUniqueId());
            }
        }
        // A cable edge can change between two cached mechanical samples. Refresh
        // both ends together so the old head cannot overwrite a detached car.
        boolean changed = false;
        for (var entry : RECEIVERS.entrySet()) {
            var body = entry.getKey();
            if (body.getLevel() == level && !Objects.equals(entry.getValue().wire(), leads.get(body))) changed = true;
        }
        if (changed) TrainDynamicsSampler.forget(level);
        for (var body : leads.keySet()) RECEIVERS.computeIfAbsent(body, key -> new ReceiverBrake());
        RECEIVERS.entrySet().removeIf(entry -> {
            var body = entry.getKey();
            if (body.getLevel() != level) return false;
            if (body.isRemoved() || body.getPlot() == null) return true;
            var guard = entry.getValue();
            var wire = leads.get(body);
            if (wire != null && wire.equals(guard.wire()) && !guard.holding()) return false;
            UUID expected = wire != null ? wire : guard.lead();
            boolean attached = TrainDynamicsSampler.connectedBodies(level,body).stream()
                    .anyMatch(car -> car.getUniqueId().equals(expected));
            boolean local = guard.holding() && controllers.stream().anyMatch(desk ->
                    CouplingPanels.body(desk) == body && com.shanhaii.omiyadashpanels.controls.ControlSessions.activeEnd(desk) != 0);
            return !guard.update(wire,attached,body.latestLinearVelocity.length(),local);
        });
    }

    private static boolean receiverBrake(ServerSubLevel body) {
        var guard = RECEIVERS.get(body);
        return guard != null && guard.holding();
    }
    public static Command command(PhysicsBogeyBlockEntity b,ServerSubLevel body){var c=COMMANDS.get(b);return c!=null&&c.body==body?c:null;}
    public static void report(Object axle,Reading r){READINGS.put(axle,r);}
    public static DynamicsReadout dynamics(ServerSubLevel body){
        double traction=0,resistance=0,brake=0;int expected=0,read=0,resistanceRead=0;boolean estimated=false;
        if(body==null||body.isRemoved()||body.getPlot()==null)return new DynamicsReadout(0,0,0,false,false,true);
        for(var actor:body.getPlot().getBlockEntityActors())if(actor instanceof PhysicsBogeyBlockEntity bogey
                &&!bogey.isRemoved()&&bogey.getOptions().enabled)
            for(boolean front:new boolean[]{true,false}){
                expected++;var sample=READINGS.get(bogey.getAxle(front));if(sample==null)continue;read++;
                if(Double.isFinite(sample.traction()))traction+=sample.traction();
                if(Double.isFinite(sample.brake()))brake+=sample.brake();
                if(Double.isFinite(sample.resistance())){resistance+=sample.resistance();resistanceRead++;estimated|=sample.resistanceEstimated();}
            }
        return new DynamicsReadout(traction,resistance,brake,expected>0&&read==expected,
                expected>0&&resistanceRead==expected,estimated);
    }
    public static void clear(){RECEIVERS.clear();COMMANDS.clear();READINGS.clear();DIRECTIONS.clear();AXES.clear();}
    public static void forget(ServerLevel level){RECEIVERS.keySet().removeIf(body -> body.getLevel()==level);COMMANDS.entrySet().removeIf(e->e.getValue().body.getLevel()==level);prune();}
    private static void prune(){var live=new HashSet<Object>();var ids=new HashSet<UUID>();for(var e:COMMANDS.entrySet()){
        live.add(e.getKey().getAxle(true));live.add(e.getKey().getAxle(false));ids.add(e.getValue().body.getUniqueId());}
        READINGS.keySet().retainAll(live);DIRECTIONS.keySet().retainAll(ids);AXES.keySet().retainAll(ids);}
    public static void tick(ServerLevel level){
        var live=new HashSet<PhysicsBogeyBlockEntity>();
        var controllers=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream())
                .filter(m->m instanceof TrainControlModule).map(m->(TrainControlModule)m).toList();
        checkReceivers(level,controllers);
        var profiles = ManualConsist.profiles(level);
        var passive = new HashSet<>(profiles.keySet());
        for(var c:controllers){
            c.directionInterlocked=false;
            if(!(CouplingPanels.body(c) instanceof ServerSubLevel body)){
                PhysicalTraction.status(c,new PhysicalTraction.Status(0,0,0,0,0,0,0,0,0,0,"请先将车辆组装为 Sable 物理体",""));
                c.meters.sample(level.getGameTime(),0);
                c.meters.publish(level,c,PhysicalTraction.Status.EMPTY,false,false,0);
                continue;
            }
            var bogeys=new ArrayList<PhysicsBogeyBlockEntity>();
            boolean compressor = false, whistle = false, hasWhistle = false;
            double mainReservoir=0, auxiliary=0;
            for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()) {
                if (be.isRemoved()) continue;
                if (be instanceof PhysicsBogeyBlockEntity b && b.getOptions().enabled) bogeys.add(b);
                if (be instanceof cn.wanggong.railbrakes.blockentity.WhistleBlockEntity horn) {
                    hasWhistle = true;
                    whistle |= horn.isActive();
                }
                if (be instanceof cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity air) {
                    compressor |= air.isCompressorRunning();
                    auxiliary=Math.max(auxiliary,air.getAuxiliaryPressure());
                    mainReservoir = Math.max(mainReservoir,air.getMrPressure());
                }
            }
            int powered=(int)bogeys.stream().filter(b->ManualConsist.motor(b,c.traction())).count();
            var pressure=PhysicalTraction.pressures(body);var brakeUnits=PhysicalTraction.brakeUnits(body);var cab=PhysicalTraction.cab(c);
            // Translational velocity avoids the cab's lever arm amplifying angular shake on curves.
            var velocity = body.latestLinearVelocity;
            double measured = velocity.length();
            if (cab != null && cab.forward != null) {
                var axis = new Vector3d(cab.forward.getStepX(),0,cab.forward.getStepZ());
                measured = velocity.dot(body.logicalPose().transformNormal(axis));
            }
            c.meters.sample(level.getGameTime(),measured * 3.6);
            if (!c.traction().full()) c.meters.publish(level,c,PhysicalTraction.Status.EMPTY,false,false,0);
            var bodyControllers=controllers.stream().filter(other->CouplingPanels.body(other)==body&&other.traction().enabled())
                    .sorted(PhysicalTraction.CONTROLLER_ORDER).toList();
            c.audio.configure(bogeys, c.traction().steam());
            if (!c.isTransmitter() || c.driverReleased) c.audio.reset();
            var view=TrainControlNetwork.view(level,c);
            boolean receivingCommand=view!=null&&view.transmitter()!=null&&view.transmitter()!=c;
            var inputController=receivingCommand?view.transmitter():c;
            boolean supplied = inputController.isTransmitter();
            if(!c.traction().enabled()){
                if (bodyControllers.isEmpty()) {
                    passive.remove(body);
                    VehicleAudio.publish(body, bogeys, inputController, !receivingCommand, supplied, whistle, 0,
                            pressure.valid() ? pressure.bc() / 400 : 0);
                }
                var forward=cab==null?null:cab.forward;
                double grade=forward==null?0:body.logicalPose().transformNormal(new Vector3d(forward.getStepX(),forward.getStepY(),forward.getStepZ())).y*1000;
                PhysicalTraction.status(c,new PhysicalTraction.Status(body.getMassTracker().getMass()/1000,Sable.HELPER.getVelocity(level,body,c.getParentPos().getCenter()).length()*3.6,grade,pressure.bc(),pressure.ibc(),pressure.bp(),0,0,bogeys.size(),powered,"无模拟 · 原生应力 / 红石制动",forward==null?"未校准":forward.getName()));continue;
            }
            var active=bodyControllers.stream().filter(other->other.status()==TrainControlModule.TRANSMITTING
                    ||other.status()==TrainControlModule.ISOLATED||other.status()==TrainControlModule.RECEIVING).toList();
            boolean conflict=active.size()>1||bodyControllers.stream().anyMatch(other->other.status()==TrainControlModule.CONFLICT);
            var authority=active.size()==1?active.getFirst():null;
            // Exactly one writer and one audio publisher per body, including idle/conflict braking.
            var writer=authority!=null?authority:bodyControllers.getFirst();
            boolean owner=writer==c;
            boolean audioPowered = supplied && authority == c && !conflict;
            double airBrake = 0;
            if(c.traction().mode()==TractionSettings.Mode.HALF){
                // Braking does not need a seat, throttle, reverser, key or powered axle.
                // Native kinetic RPM, stress and direction remain authoritative.
                double weather=PhysicalTraction.weatherAdhesion(level,CouplingPanels.worldPoint(c));
                boolean plus=SimurailPlusAdhesion.enable();
                double traction=0,brake=0;
                double maxDeceleration=c.vehicleParameters().serviceDeceleration();
                for(var b:bogeys){if(owner){
                    var localBrake=PhysicalTraction.brakeAt(brakeUnits,b.getBlockPos(),pressure.bc(),pressure.valid());
                    boolean trip=c.protection.tripped();
                    var cmd=new Command(body,c.traction(),0,0,0,0,0,localBrake.bc(),trip||localBrake.valid(),bogeys.size()*2,powered*2,weather,plus,maxDeceleration,trip?1:0,trip,System.nanoTime(),-1);
                    airBrake += cmd.airBrake();
                    live.add(b);COMMANDS.put(b,cmd);
                }for(boolean front:new boolean[]{true,false}){
                    var r=READINGS.get(b.getAxle(front));if(r!=null){traction+=r.traction();brake+=r.brake();}
                }}
                var forward=cab==null?null:cab.forward;
                double grade=forward==null?0:body.logicalPose().transformNormal(new Vector3d(forward.getStepX(),forward.getStepY(),forward.getStepZ())).y*1000;
                String message="半模拟 · 原生应力驱动 · "+(pressure.valid()?"BC 平滑制动":"无有效 BC，回退原生制动")
                        +(weather<1?" · 雨雪制动黏着 80%":"")+(plus?" · Plus 叠加":"");
                var status=new PhysicalTraction.Status(body.getMassTracker().getMass()/1000,Sable.HELPER.getVelocity(level,body,c.getParentPos().getCenter()).length()*3.6,
                        grade,pressure.bc(),pressure.ibc(),pressure.bp(),traction/1000,brake/1000,bogeys.size(),powered,message,forward==null?"原生转向架":forward.getName());
                PhysicalTraction.status(c,status);
                if (owner) {
                    com.shanhaii.omiyadashpanels.api.DriveSnapshot.publish(level,c,status);
                    double nativeRequest=bogeys.stream().anyMatch(b->!b.isUnpowered()&&Math.abs(b.getSpeed())>.001)?1:0;
                    double effort = TractionAudioModel.effort(c.traction(),status,
                            dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level).length(),weather,nativeRequest);
                    passive.remove(body);
                    VehicleAudio.publish(body, bogeys, inputController, !receivingCommand, audioPowered,
                            whistle, effort, airBrake / Math.max(1, bogeys.size()));
                    if (level.getGameTime()%4==0) TractionPackets.broadcast(level,c,status,effort,nativeRequest);
                }
                continue;
            }
            List<moth.boxxed.panels.api.module.Module> local=view==null?List.of():view.controllable().stream().toList();
            var direct=AutomaticDriving.directCommand(inputController);
            boolean directMode=inputController.automatic()&&c.traction().full()&&direct!=null;
            List<moth.boxxed.panels.api.module.Module> inputModules=receivingCommand?view.source():local;
            var inputCab=PhysicalTraction.cab(inputController);
            var throttle=PhysicalTraction.unique(inputModules,PhysicalTraction::throttle,inputController.autoThrottle.get());
            var reverser=PhysicalTraction.unique(inputModules,
                    m->m instanceof KeyedReverserModule||m instanceof ReverserControllerModule,inputController.autoReverser.get());
            double request=directMode?direct.request():throttle==null?0:PhysicalTraction.request(throttle);
            Integer reverserDirection=PhysicalTraction.reverserSign(inputController,inputModules);
            int direction=directMode?direct.direction():(reverserDirection==null?0:reverserDirection);
            var forward=commandForward(inputCab,inputController,body,receivingCommand);
            double speed=Sable.HELPER.getVelocity(level,body,c.getParentPos().getCenter()).length();
            boolean steam=c.traction().steam() && !receivingCommand;
            if (steam && owner) {
                c.steam.tick(level,c,body,local,measured,PhysicalTraction.weatherAdhesion(level,CouplingPanels.worldPoint(c)),
                        !conflict && authority==c && c.isTransmitter(),directMode,direction,request,pressure,mainReservoir,auxiliary);
                whistle |= c.steam.reading("STEAM_WHISTLE") > 0 && !hasWhistle;
                if (!directMode) {
                    request=c.automatic()?0:c.steam.request();
                    direction=c.steam.direction();
                }
            }
            if (owner) c.checkHandover();
            boolean useProfiles = !inputController.automatic() || directMode;
            // With two transmitting cabs no desk is allowed to pull. Keep a single
            // automatic brake writer until the duplicate transmitter is released.
            TrainControlModule brakeDesk = conflict && profiles.containsKey(body)
                    ? controllers.stream().filter(other -> other.status() == TrainControlModule.CONFLICT
                            && other.automatic() && other.traction().full()
                            && other.trainlineCars.contains(CouplingPanels.vehicle(c))
                            && profiles.containsKey(CouplingPanels.body(other)))
                        .min(PhysicalTraction.CONTROLLER_ORDER).orElse(null) : null;
            if (brakeDesk != null) owner = brakeDesk == c;
            boolean holdConflict = brakeDesk == c;
            var consist = holdConflict || useProfiles && !receivingCommand && owner && authority == c && !conflict
                    ? ManualConsist.sample(level,c,body,profiles) : null;
            if (consist != null) powered = consist.motors;
            String error="运行就绪";
            boolean poweredReceiverWithCarBrakes=receivingCommand&&powered>0&&pressure.valid()
                    &&pressure.masters()==0&&pressure.problem().startsWith("仅检测到车厢制动设备");
            if(conflict)error="总控冲突：牵引已切断";
            else if(authority!=c)error=authority==null?"等待本车驾驶席接管":"本驾驶席待命";
            else if(inputCab==null)error=receivingCommand?"本务驾驶台未绑定座椅":"总控与驾驶台须唯一绑定同一座椅";
            else if(forward==null)error=receivingCommand?"本务驾驶台方向未校准":"请校准驾驶座位前方";
            else if(!steam&&!directMode&&(throttle==null||reverser==null||reverserDirection==null))error="同驾驶位牵引或换向器缺失 / 不唯一";
            else if(!steam&&!directMode&&(!CouplingControls.ready(throttle)||!CouplingControls.ready(reverser)))error="操作钥匙未就位";
            else if(!directMode&&!pressure.tractionReady()&&!poweredReceiverWithCarBrakes)error=pressure.problem()+"：切牵引";
            else if(c.emergency())error="紧急输入锁定：切牵引";
            else if(consist != null && !consist.complete)error="编组车辆参数缺失或不一致";
            else if(consist != null && consist.emergency)error="紧急制动中";
            else if(powered==0)error="未找到启用的动力转向架";
            String axis=inputCab==null||inputCab.forward==null?"":inputCab.id+":"+inputCab.forward;
            int accepted=DIRECTIONS.getOrDefault(body.getUniqueId(),0);
            boolean changed=direction!=accepted||!axis.equals(AXES.get(body.getUniqueId()));
            if(owner&&error.equals("运行就绪")&&changed&&direction!=0&&!directMode){
                if(!inputController.automatic()||com.shanhaii.omiyadashpanels.operations.RailwayOperations.stopped(speed)&&request==0){DIRECTIONS.put(body.getUniqueId(),direction);AXES.put(body.getUniqueId(),axis);}
                else {
                    c.directionInterlocked=true;
                }
            }
            if(!error.equals("运行就绪")||direction==0||forward==null)request=0;
            double brakeDemand=directMode?direct.brakeDemand():0;
            boolean separated = receiverBrake(body);
            if (separated) error = "重联失联 · 制动保持";
            // A direct frame is rebuilt every tick by Signals. Once it goes
            // away, only a new driver session can restore manual authority.
            boolean manualHold = !directMode && (inputController.driverReleased || c.confirmDirection);
            if (separated || holdConflict || manualHold || steam && c.steam.unattended()) {
                request = 0;
                direction = 0;
                brakeDemand = 1;
                directMode = true;
            }
            if(inputController.protection.cutTraction()||c.protection.cutTraction()){
                request=0;error=c.protection.description();
            }
            boolean emergency = inputController.protection.tripped() || c.protection.tripped()
                    || inputController.emergency() || c.emergency() || directMode && consist != null && consist.emergency;
            if(emergency){
                request=0;brakeDemand=1;directMode=true;
            }
            var f=forward==null?new Vector3d():forward;
            var world=body.logicalPose().transformNormal(new Vector3d(f));
            double signedSpeed=f.lengthSquared()==0?speed:Sable.HELPER.getVelocity(level,body,c.getParentPos().getCenter()).dot(new net.minecraft.world.phys.Vec3(world.x,world.y,world.z));
            double traction=0,brake=0,grade=world.y*1000;
            double weather=PhysicalTraction.weatherAdhesion(level,CouplingPanels.worldPoint(c));
            boolean plus=SimurailPlusAdhesion.enable();
            double maxDeceleration=inputController.vehicleParameters().serviceDeceleration();
            if (consist != null) {
                var status = driveConsist(c,consist,request,direction,measured,inputCab,weather,plus,pressure,
                        brakeDemand,directMode,emergency,grade,error,live,body,whistle,audioPowered);
                for (var car : consist.cars) passive.remove(car.body());
                PhysicalTraction.status(c,status);
            if (owner) com.shanhaii.omiyadashpanels.api.DriveSnapshot.publish(level,c,status);
                c.meters.publish(level,c,status,!conflict,compressor,request);
                double effort = TractionAudioModel.effort(c.traction(), status,
                        dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level).length(),
                        weather, request);
                if (level.getGameTime()%4 == 0) TractionPackets.broadcast(level,c,status,
                        effort, request);
                continue;
            }
            // A configured receiver is driven exactly once by the mechanically connected source.
            if (receivingCommand && useProfiles && profiles.containsKey(body)
                    && CouplingPanels.body(inputController) instanceof ServerSubLevel sourceBody
                    && profiles.containsKey(sourceBody)) owner = false;
            for(var b:bogeys){if(owner){
                var localBrake=PhysicalTraction.brakeAt(brakeUnits,b.getBlockPos(),pressure.bc(),pressure.valid());
                double force=steam&&!directMode ? c.steam.effort()*1000 : -1;
                var cmd=new Command(body,c.traction(),ManualConsist.motor(b,c.traction())?request:0,direction,f.x,f.y,f.z,localBrake.bc(),localBrake.valid(),bogeys.size()*2,powered*2,weather,plus,maxDeceleration,brakeDemand,directMode,System.nanoTime(),force);
                airBrake += cmd.airBrake();
                live.add(b);COMMANDS.put(b,cmd);
            }for(boolean front:new boolean[]{true,false}){
                var r=READINGS.get(b.getAxle(front));if(r!=null){traction+=r.traction();brake+=r.brake();}}}
            error+=(weather<1?" · 雨雪黏着 80%":" · 干燥")+(plus?" · Plus 叠加":"");
            var status=new PhysicalTraction.Status(body.getMassTracker().getMass()/1000,signedSpeed*3.6,grade,pressure.bc(),pressure.ibc(),pressure.bp(),traction/1000,brake/1000,bogeys.size(),powered,error,
                    inputCab==null?"未校准":inputCab.forward==null?"联控方向":inputCab.forward.getName());
            PhysicalTraction.status(c,status);
            if (owner) com.shanhaii.omiyadashpanels.api.DriveSnapshot.publish(level,c,status);
            c.meters.publish(level,c,status,authority==c&&!conflict,compressor,request);
            if (owner) {
                double effort = TractionAudioModel.effort(c.traction(), status,
                        dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level).length(),
                        weather, request);
                passive.remove(body);
                VehicleAudio.publish(body, bogeys, inputController, !receivingCommand,
                        audioPowered && !separated, whistle, effort, airBrake / Math.max(1, bogeys.size()));
                if (level.getGameTime() % 4 == 0) TractionPackets.broadcast(level, c, status, effort, request);
            }
        }
        for (var body : passive) {
            if ((level.getGameTime() & 3) == (body.getUniqueId().hashCode() & 3)) VehicleAudio.publishPassive(body);
        }
        COMMANDS.entrySet().removeIf(e->e.getValue().body.getLevel()==level&&!live.contains(e.getKey()));prune();
    }

    private static PhysicalTraction.Status driveConsist(TrainControlModule desk, ManualConsist train,
            double request, int direction, double speed, com.shanhaii.omiyadashpanels.cab.CabBindings.Cab cab,
            double weather, boolean plus, PhysicalTraction.Pressure pressure, double brakeDemand, boolean direct,
            boolean emergency,
            double grade, String error, Set<PhysicsBogeyBlockEntity> live, ServerSubLevel lead,
            boolean whistle, boolean authorized) {
        var settings = desk.traction();
        double acceleration = direct
                ? automaticAcceleration(train, settings, request, speed * direction)
                : CarPerformance.acceleration(train.tonnes, train.power, train.force,
                        settings.maxAcceleration(), settings.maxKmh(), request, speed * direction);
        if (desk.locomotive && !settings.steam() && !direct) {
            double force = Math.min(train.force, train.power / Math.max(1, Math.abs(speed)));
            double taper = Math.clamp((settings.maxKmh()-Math.abs(speed)*3.6)/2, 0, 1);
            acceleration = train.tonnes > 0 ? taper * request * Math.min(settings.maxAcceleration(),force/train.tonnes) : 0;
        }
        if(settings.steam() && !direct){
            double limit = Math.min(train.force,Math.min(desk.steam.effort(),train.power/Math.max(1,Math.abs(speed))));
            acceleration = request>0 && Math.abs(speed)*3.6<settings.maxKmh() && train.tonnes>0
                    ? Math.min(settings.maxAcceleration(),limit/train.tonnes) : 0;
        }
        double delivered = 0, brake = 0;
        int bogeyCount = 0;
        long stamp = System.nanoTime();
        double service = desk.vehicleParameters().serviceDeceleration();
        double gravity = dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(lead.getLevel()).length();
        var steamCommand = settings.steam() && desk.automatic() ? AutomaticDriving.directCommand(desk) : null;
        // While charging on a grade the BP-only trailers release before the engine can pull.
        // Keep their parking brake on the bogeys, independent of the measured BP and BC.
        boolean parking = steamCommand != null && direct && steamCommand.request() == 0
                && steamCommand.brakeDemand() == 1 && (steamCommand.charging() || steamCommand.direction() == 0)
                && com.shanhaii.omiyadashpanels.operations.RailwayOperations.stopped(speed);
        for (var car : train.cars) {
            var body = car.body();
            var axis = commandForward(cab,desk,body,true);
            if (axis == null) axis = new Vector3d();
            var units = PhysicalTraction.brakeUnits(body);
            double limit = car.profile().deceleration(service, car.emergency() || emergency);
            // Convert prototype acceleration to an impulse on the actual Sable masses, distributed
            // only to the enabled motor bogeys. A disconnected trailer still follows its own BC.
            double force = car.motors() == 0 || train.force <= 0 ? 0
                    : acceleration * train.mass * car.profile().forceKN() / train.force;
            boolean separated = receiverBrake(body);
            boolean controlled = separated || emergency || direct && desk.trainlineCars.contains("body:" + body.getUniqueId());
            boolean holdTrailer = parking && !controlled && !car.brakes().isEmpty();
            if (settings.steam() && desk.automatic() && controlled) {
                // The parking hold still acts on the bogeys. Its equivalent gauge values would pin a
                // charging train at BP 350 / BC 400 and hide the actual train pipe from the dispatcher.
                if (steamCommand != null && steamCommand.charging() && !emergency && !separated) {
                    for (var node : car.brakes()) node.releaseSteamBrake();
                } else {
                    for (var node : car.brakes()) node.steamAutomaticBrake(body.getLevel().getGameTime(), brakeDemand);
                }
            }
            bogeyCount += car.bogeys().size();
            double carTraction = 0, airBrake = 0;
            for (var bogey : car.bogeys()) {
                var local = PhysicalTraction.brakeAt(units,bogey.getBlockPos(),0,false);
                boolean motor = !separated && car.motors() > 0 && ManualConsist.motor(bogey, settings);
                var cmd = new Command(body,settings,motor ? request : 0,direction,axis.x,axis.y,axis.z,
                        local.bc(),local.valid(),car.bogeys().size()*2,car.motors()*2,weather,plus,limit * ManualConsist.INERTIA,
                        separated || holdTrailer ? 1 : controlled ? brakeDemand : 0,controlled || holdTrailer,stamp,
                        motor ? force * ManualConsist.INERTIA : 0);
                live.add(bogey);
                COMMANDS.put(bogey,cmd);
                airBrake += cmd.airBrake();
                for (int axle = 0; axle < 2; axle++) {
                    var reading = READINGS.get(bogey.getAxle(axle == 0));
                    if (reading == null) continue;
                    delivered += reading.traction();
                    if (motor) carTraction += reading.traction();
                    brake += reading.brake() * car.profile().tonnes() / (car.mass() * ManualConsist.INERTIA);
                }
            }
            boolean local = body == lead;
            boolean running = authorized && !separated && (local || car.motors() > 0);
            // Compare each powered car's own axle readings with its rating in the same Sable units.
            double effort = 0;
            if (running && request > 0 && force > 0) {
                double available = Math.min(car.profile().forceKN(), car.profile().powerKW() / Math.max(1, Math.abs(speed)));
                double rated = available * train.mass * ManualConsist.INERTIA / train.tonnes;
                double adhesion = car.mass() * gravity * weather * settings.adhesion() * car.motors() / car.bogeys().size();
                effort = TractionAudioModel.relativeEffort(carTraction, Math.min(adhesion, rated));
            }
            VehicleAudio.publish(body, car.bogeys(), desk, local, running, local && whistle, effort,
                    airBrake / Math.max(1, car.bogeys().size()));
        }
        double traction = train.mass > 0 ? delivered * train.tonnes / (train.mass * ManualConsist.INERTIA) : 0;
        return new PhysicalTraction.Status(train.tonnes,speed*3.6,grade,pressure.bc(),pressure.ibc(),pressure.bp(),
                traction,brake,bogeyCount,train.motors,error,cab == null || cab.forward == null ? "未校准" : cab.forward.getName());
    }

    // AutomaticDriving sends a continuous target speed fraction, independent of the manual notches.
    /** Match the powered cars and total inertia used by physical automatic driving. */
    public record RemotePower(double start, double powerPerTonne) {}

    public static RemotePower remotePower(ServerLevel level, TrainControlModule desk, ServerSubLevel lead) {
        var train = ManualConsist.sample(level,desk,lead,ManualConsist.profiles(level));
        if (train == null || !train.complete || train.emergency || train.tonnes <= 0
                || train.force <= 0 || train.power <= 0) return null;
        return new RemotePower(Math.min(desk.traction().maxAcceleration(),train.force/train.tonnes),
                train.power/train.tonnes);
    }

    private static double automaticAcceleration(ManualConsist train, TractionSettings settings,
                                                 double request, double speed) {
        if (request <= 0 || train.tonnes <= 0) return 0;
        double target = request * settings.maxKmh() / 3.6;
        double available = Math.min(train.force, train.power / Math.max(1, Math.abs(speed)));
        return Math.min(available / train.tonnes,
                settings.maxAcceleration() * Math.clamp(target - speed, 0, 1));
    }

    private static Vector3d commandForward(com.shanhaii.omiyadashpanels.cab.CabBindings.Cab cab,
                                           TrainControlModule inputController,ServerSubLevel targetBody,boolean receiving){
        if(cab==null||cab.forward==null)return null;
        var forward=new Vector3d(cab.forward.getStepX(),cab.forward.getStepY(),cab.forward.getStepZ());
        if(receiving){
            var sourceBody=CouplingPanels.body(inputController);
            if(sourceBody==null)return null;
            sourceBody.logicalPose().transformNormal(forward);
            targetBody.logicalPose().transformNormalInverse(forward);
        }
        return forward.lengthSquared()<1e-8?null:forward.normalize();
    }
}
