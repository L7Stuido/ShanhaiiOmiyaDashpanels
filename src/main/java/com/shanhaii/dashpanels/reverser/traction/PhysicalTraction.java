package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import cn.wanggong.railbrakes.api.BrakePressureSnapshot;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.compat.BlueprintReadiness;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import com.shanhaii.omiyadashpanels.instrument.CombinedHandle;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import org.joml.Vector3d;
import java.util.*;

/** Server tick owns discovery, cab authority and pressure sampling. Physics consumes immutable commands. */
public final class PhysicalTraction {
    public record Pressure(double bp,double bc,double ibc,int masters,boolean valid,String problem,List<String> devices){
        public boolean tractionReady(){return valid&&problem.isEmpty();}
        public String summary(){return problem.isEmpty()?"气压就绪 · 机车主机 "+masters+" 台":problem;}
    }
    public record BrakeUnit(BlockPos position,double bc){}
    public record BrakeApplication(double bc,boolean valid){}
    public record Handle(String role,String name,String position,boolean selected,double positionValue,double ceiling){}
    public record Status(double massT,double speedKmh,double grade,double bc,double ibc,double bp,
            double tractionKN,double brakeKN,int bogeys,int powered,String message,String forward){
        public static final Status EMPTY=new Status(0,0,0,0,0,0,0,0,0,0,"物理总控未启用","");
    }
    private static final Map<TrainControlModule,Status> STATUS=new IdentityHashMap<>();
    private PhysicalTraction(){}
    public static Status status(TrainControlModule c){return STATUS.getOrDefault(c,Status.EMPTY);}
    static void status(TrainControlModule c,Status s){STATUS.put(c,s);}

    /** Train Lighting reads this once per gauge refresh, independently of render passes. */
    public static double instrumentSpeedKmh(TrainControlModule master) {
        return master.meters.speed();
    }
    public static void tick(ServerLevel level){
        var live=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream()).filter(m->m instanceof TrainControlModule).toList();
        STATUS.keySet().removeIf(c->CouplingPanels.root(c)==level&&!live.contains(c));
        if(ModList.get().isLoaded("simurail"))SimurailTractionBackend.tick(level);
        else for(var m:live)if(m instanceof TrainControlModule c)status(c,new Status(0,0,0,0,0,0,0,0,0,0,"未安装 SimuRail：物理驱动不可用",""));
    }
    public static void clear(){STATUS.clear();if(ModList.get().isLoaded("simurail"))SimurailTractionBackend.clear();}
    public static void forget(ServerLevel level){STATUS.keySet().removeIf(c->CouplingPanels.root(c)==level);if(ModList.get().isLoaded("simurail"))SimurailTractionBackend.forget(level);}
    public static CabBindings.Cab cab(TrainControlModule controller){
        if(!(CouplingPanels.root(controller) instanceof ServerLevel level))return null;
        var body=CouplingPanels.body(controller);if(body==null)return null;
        var candidates=CabBindings.get(level).all().stream().filter(c->body.getUniqueId().equals(c.body)
                && (c.master==null || c.master.equals(controller.getParentPos()))
                &&CabBindings.isSeat(level,c.seat)&&c.panels.stream().anyMatch(p->p.pos().equals(controller.getParentPos()))).toList();
        return candidates.size()==1?candidates.getFirst():null;
    }
    /** Cab owning the panel that contains a module, if that panel is uniquely bound. */
    public static CabBindings.Cab cabForModule(Module module) {
        if (module == null || !(CouplingPanels.root(module) instanceof ServerLevel level)) return null;
        var body = CouplingPanels.body(module);
        if (body == null) return null;
        var candidates = CabBindings.get(level).all().stream()
                .filter(c -> body.getUniqueId().equals(c.body)
                        && c.panels.stream().anyMatch(p -> p.pos().equals(module.getParentPos())))
                .toList();
        return candidates.size() == 1 ? candidates.getFirst() : null;
    }
    public static List<Module> cabModules(TrainControlModule controller,List<Module> local){
        // Unassembled workbenches retain their panel-local controls; assembled vehicles require a seat binding.
        if(CouplingPanels.body(controller)==null)return local.stream()
                .filter(m->m.parentBlockEntity==controller.parentBlockEntity).toList();
        var cab=cab(controller);if(cab==null)return List.of();
        return local.stream().filter(m->Objects.equals(CouplingPanels.vehicle(m),CouplingPanels.vehicle(controller))
                &&cab.panels.stream().anyMatch(p->p.pos().equals(m.getParentPos()))).toList();
    }
    /**
     * Controls that may be used to identify a selected receiving end. A receiver
     * does not need a player seat because its live values come from the source
     * cab. Keep the fallback panel-local so an unbound vehicle with two cabs
     * cannot accidentally merge both ends into one control scope.
     */
    public static List<Module> receiverModules(TrainControlModule controller,List<Module> local){
        if(CouplingPanels.body(controller)==null)return local.stream()
                .filter(m->m.parentBlockEntity==controller.parentBlockEntity).toList();
        var cab=cab(controller);
        if(cab!=null)return cabModules(controller,local);
        return local.stream().filter(m->m.parentBlockEntity==controller.parentBlockEntity).toList();
    }
    /** Modules visible to this total controller's bound driver's cab. */
    public static List<Module> cabModules(TrainControlModule controller){
        return cabModules(controller,localModules(controller));
    }
    public static final Comparator<TrainControlModule> CONTROLLER_ORDER = Comparator
            .comparingLong((TrainControlModule c)->c.getParentPos().asLong()).thenComparing(TrainControlModule::getName);
    /** All total controllers on the same Sable physical body, in stable panel order. */
    public static List<TrainControlModule> controllersOnBody(TrainControlModule controller){
        if(!(CouplingPanels.root(controller) instanceof ServerLevel level))return List.of(controller);
        String vehicle=CouplingPanels.vehicle(controller);
        var controllers=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream())
                .filter(m->m instanceof TrainControlModule && vehicle.equals(CouplingPanels.vehicle(m)))
                .map(m->(TrainControlModule)m).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        if(!controllers.contains(controller))controllers.add(controller);
        return controllers.stream().sorted(CONTROLLER_ORDER).toList();
    }
    public static TrainControlModule canonicalController(TrainControlModule controller){
        return canonical(controllersOnBody(controller));
    }
    private static TrainControlModule canonical(List<TrainControlModule> controllers){
        return controllers.stream().min(Comparator.comparingInt(TrainControlModule::tractionRevision).reversed()
                .thenComparing(PhysicalTraction::configured,Comparator.reverseOrder())
                .thenComparing(CONTROLLER_ORDER)).orElseThrow();
    }
    private static boolean configured(TrainControlModule controller){
        return !controller.traction().equals(TractionSettings.DEFAULT)
                || !controller.vehicleParameters().withModuleName("").equals(TrainControlModule.VehicleParameters.DEFAULT);
    }
    private static TrainControlModule.VehicleParameters shared(TrainControlModule source,
            TrainControlModule.VehicleParameters p,TrainControlModule peer) {
        if (source==peer) return p.withModuleName(peer.getName());
        var own=peer.vehicleParameters();
        return new TrainControlModule.VehicleParameters(p.trainNumber(),p.trainName(),p.driverName(),p.trainColor(),
                own.autoThrottle(),own.autoBrake(),own.autoReverser(),own.atsOutput(),own.frontOffset(),
                p.serviceDeceleration(),peer.getName(),own.inputs(),own.internalAts(),p.noTrainNumber());
    }
    /** Keep every total controller on one physical body on the same vehicle/audio profile. */
    public static void synchronizeControllers(Collection<TrainControlModule> controllers){
        Map<String,List<TrainControlModule>> groups=new LinkedHashMap<>();
        for(var controller:controllers)groups.computeIfAbsent(CouplingPanels.vehicle(controller),ignored->new ArrayList<>()).add(controller);
        for(var group:groups.values()){
            if(group.size()<2)continue;
            if(group.size()==2) {
                repairCopiedHandles(group.getFirst(),group.getLast());
                repairCopiedHandles(group.getLast(),group.getFirst());
            }
            var canonical=canonical(group);
            var settings=canonical.traction();var parameters=canonical.vehicleParameters();int revision=canonical.tractionRevision();
            if(group.stream().anyMatch(peer->!peer.traction().equals(settings)
                    ||!peer.vehicleParameters().equals(shared(canonical,parameters,peer))))revision++;
            for(var peer:group)if(!peer.traction().equals(settings)
                    ||!peer.vehicleParameters().equals(shared(canonical,parameters,peer))
                    ||peer.tractionRevision()!=revision)
                peer.sharedConfiguration(settings,shared(canonical,parameters,peer),revision);
        }
    }
    // Early dual-desk builds copied all three handles from the opposite end. Only repair
    // that exact signature, and only when both indexed seats resolve to unique handles.
    private static void repairCopiedHandles(TrainControlModule desk,TrainControlModule other) {
        if (desk.autoThrottle.get().isBlank() || desk.autoBrake.get().isBlank() || desk.autoReverser.get().isBlank()
                || !desk.autoThrottle.get().equals(other.autoThrottle.get())
                || !desk.autoBrake.get().equals(other.autoBrake.get())
                || !desk.autoReverser.get().equals(other.autoReverser.get())) return;
        var seat=cab(desk);
        var peer=cab(other);
        if(seat==null || peer==null || seat.seatIndex<=0 || peer.seatIndex<=0 || seat.seatIndex==peer.seatIndex
                || !seat.seat.equals(peer.seat) || seat.master==null || peer.master==null) return;
        var local=cabModules(desk);
        var remote=cabModules(other);
        java.util.function.Predicate<Module> direction=m->m instanceof KeyedReverserModule || m instanceof ReverserControllerModule;
        var power=unique(local,PhysicalTraction::throttle,"");
        var brake=unique(local,PhysicalTraction::automaticBrake,"");
        var lever=unique(local,direction,"");
        if (power==null || brake==null || lever==null || power.getName().equals(desk.autoThrottle.get())
                || brake.getName().equals(desk.autoBrake.get()) || lever.getName().equals(desk.autoReverser.get())
                || unique(remote,PhysicalTraction::throttle,other.autoThrottle.get())==null
                || unique(remote,PhysicalTraction::automaticBrake,other.autoBrake.get())==null
                || unique(remote,direction,other.autoReverser.get())==null) return;
        desk.autoThrottle.set(power.getName());
        desk.autoBrake.set(brake.getName());
        desk.autoReverser.set(lever.getName());
        CouplingPanels.sync(desk);
    }
    public static void saveSharedConfiguration(TrainControlModule source,TractionSettings settings,TrainControlModule.VehicleParameters parameters){
        boolean changedNumber=!source.trainNumber.get().equals(parameters.trainNumber()) || source.noTrainNumber()!=parameters.noTrainNumber();
        var peers=controllersOnBody(source);
        int revision=peers.stream().mapToInt(TrainControlModule::tractionRevision).max().orElse(0)+1;
        for(var peer:peers)peer.sharedConfiguration(settings,shared(source,parameters,peer),revision);
        if(changedNumber)TrainControlNetwork.assignTrainNumber(source,parameters.trainNumber(),parameters.noTrainNumber());
    }
    public static Integer reverserSign(TrainControlModule source, List<Module> modules) {
        if(source.traction().steam() && source.traction().full())return source.steam.direction();
        var reverser = unique(modules, m -> m instanceof KeyedReverserModule || m instanceof ReverserControllerModule,
                source.autoReverser.get());
        Object state = CouplingControls.read(reverser);
        if (state instanceof Number n) return Integer.signum(n.intValue());
        if (state instanceof Boolean b) return b ? 1 : -1;
        return null;
    }
    /** A receiver uses one driving end, preferring the cab facing the source's travel direction. */
    public static TrainControlModule receiverController(List<TrainControlModule> candidates,
                                                        Vector3d travelForward, boolean neutral){
        // A receiving vehicle may have no player seat at all. Prefer a cab when
        // one exists for heading selection, but keep panel-only controllers as
        // valid receivers so their bogeys still consume the source command.
        var ordered=candidates.stream()
                .sorted(Comparator.comparing((TrainControlModule c)->cab(c)==null?1:0)
                        .thenComparing(CONTROLLER_ORDER)).toList();
        if(ordered.isEmpty())return null;
        if(travelForward==null)return ordered.stream().filter(TrainControlModule::previouslyReceiving).findFirst().orElse(ordered.getFirst());
        if(neutral){
            var previous=ordered.stream().filter(TrainControlModule::previouslyReceiving).findFirst();
            if(previous.isPresent())return previous.get();
        }
        TrainControlModule best=ordered.getFirst();double alignment=-Double.MAX_VALUE;
        for(var candidate:ordered){
            var target=worldForward(candidate);
            double dot=target==null?-2:target.dot(travelForward);
            if(dot>alignment){alignment=dot;best=candidate;}
        }
        return best;
    }
    public static Vector3d worldForward(TrainControlModule controller){
        var cab=cab(controller);var body=CouplingPanels.body(controller);
        if (body == null) {
            var state = controller.parentBlockEntity.getBlockState();
            var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
            if (!state.hasProperty(facing)) return null;
            Direction direction = state.getValue(facing);
            return new Vector3d(direction.getStepX(), 0, direction.getStepZ());
        }
        if(cab==null||cab.forward==null)return null;
        var direction=body.logicalPose().transformNormal(new Vector3d(cab.forward.getStepX(),cab.forward.getStepY(),cab.forward.getStepZ()));
        direction.y=0;
        return direction.lengthSquared()<1e-8?null:direction.normalize();
    }
    public static boolean calibrate(ServerPlayer player,TrainControlModule c){
        var cab=cab(c);if(cab==null)return false;
        var v=player.getLookAngle();var direction=new Vector3d(v.x,v.y,v.z);
        CouplingPanels.body(c).logicalPose().transformNormalInverse(direction);
        if(direction.x*direction.x+direction.z*direction.z<.2)return false;
        cab.forward=Direction.getNearest((float)direction.x,0,(float)direction.z);
        CabBindings.get(player.serverLevel()).setDirty();return true;
    }
    public static boolean throttle(Module m){return CombinedHandle.matches(m)||m instanceof ElectricControllerModule||m instanceof ThrottleModule||m instanceof MNotchControllerModule n&&n.isThrottle();}
    public static int maxNotch(Module m){
        if (m instanceof Instruments.Control lever && lever.combined() != null) return lever.combined().power.length;
        return m instanceof ElectricControllerModule?5:m instanceof MNotchControllerModule n?n.getMaxPosition():15;}
    public static double request(Module m){
        if (m instanceof Instruments.Control lever && lever.combined() != null) return lever.getAnalog() / 15d;
        Object value=CouplingControls.read(m);return value instanceof Number n?Math.clamp(n.doubleValue()/maxNotch(m),0,1):0;}
    public static List<Module> localModules(TrainControlModule c){
        if(!(CouplingPanels.root(c) instanceof ServerLevel level))return List.of();
        return CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream())
                .filter(m->CouplingPanels.vehicle(m).equals(CouplingPanels.vehicle(c))).toList();
    }
    public static List<Handle> handles(TrainControlModule c){
        var local=cabModules(c,localModules(c));
        var throttle=unique(local,PhysicalTraction::throttle,c.autoThrottle.get());
        var brake=unique(local,PhysicalTraction::automaticBrake,c.autoBrake.get());
        var reverser=unique(local,m->m instanceof KeyedReverserModule||m instanceof ReverserControllerModule,c.autoReverser.get());
        return local.stream().filter(m->throttle(m)||automaticBrake(m)||m instanceof SingleValveModule
                        ||m instanceof KeyedReverserModule||m instanceof ReverserControllerModule)
                .sorted(Comparator.comparing(Module::getName).thenComparing(m->m.getParentPos().asLong())).limit(256)
                .map(m->new Handle(CombinedHandle.matches(m)?"联合手柄":throttle(m)?"牵引":m instanceof SingleValveModule?"单阀":m instanceof MultiValveModule?"自阀":
                        m instanceof KeyedReverserModule||m instanceof ReverserControllerModule?"换向":"挡位制动",
                    m.getName(),m.getParentPos().toShortString(),m==throttle||m==brake||m==reverser,
                    CouplingControls.read(m) instanceof Number n?n.doubleValue():0,throttle(m)?c.traction().maxKmh()*request(m):0)).toList();
    }
    public static boolean automaticBrake(Module m){return CombinedHandle.matches(m)||m instanceof MultiValveModule||m instanceof MNotchControllerModule n&&!n.isThrottle();}
    /** Query the real world biome, never the remote Sable storage plot. Snow is precipitation too. */
    public static double weatherAdhesion(ServerLevel level,net.minecraft.world.phys.Vec3 worldPosition){
        if(!level.isRaining()||!level.dimensionType().hasSkyLight())return 1;
        var pos=net.minecraft.core.BlockPos.containing(worldPosition);
        return weatherAdhesion(true,level.getBiome(pos).value().getPrecipitationAt(pos));
    }
    public static double weatherAdhesion(boolean raining,net.minecraft.world.level.biome.Biome.Precipitation precipitation){
        return raining&&precipitation!=net.minecraft.world.level.biome.Biome.Precipitation.NONE?.8:1;
    }
    public static Module unique(List<Module> modules,java.util.function.Predicate<Module> type,String name){
        var found=modules.stream().filter(type).filter(m->name.isBlank()||name.equals(m.getName())).toList();return found.size()==1?found.getFirst():null;
    }
    public static Pressure pressures(ServerSubLevel body){
        double bc=0,ibc=0,bp=Double.POSITIVE_INFINITY;int masters=0,nodes=0;boolean valid=false;
        String problem=BlueprintReadiness.pending(body.getUniqueId());var devices=new ArrayList<String>();
        for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()){
            if(!(be instanceof AirBrakeBlockEntity air)||be.isRemoved())continue;
            var sample=BrakePressureSnapshot.read(air);nodes++;if(sample.role().master())masters++;
            if(sample.channels().containsKey("BC")){bc=Math.max(bc,sample.value("BC"));valid=true;}
            if(sample.channels().containsKey("IBC"))ibc=Math.max(ibc,sample.value("IBC"));
            if(sample.channels().containsKey("BP"))bp=Math.min(bp,sample.value("BP"));
            if(!sample.valid()&&problem.isEmpty())problem=sample.blockId()+"："+sample.problem();
            var local=sample.position().subtract(body.getPlot().getCenterBlock());
            if(devices.size()<256)devices.add(sample.blockId().replace("railbrakes:","")+" · "+sample.role().label()
                    +" ["+local.toShortString()+"] · "+String.join("/",sample.channels().keySet())
                    +String.format(Locale.ROOT," · BP %.2f / BC %.2f kPa · 自阀 %d / 单阀 %d / SG %d / CP %d",sample.value("BP"),sample.value("BC"),
                        cn.wanggong.railbrakes.AirBrakeNetwork.autoCommand(air),cn.wanggong.railbrakes.AirBrakeNetwork.independentCommand(air),
                        cn.wanggong.railbrakes.AirBrakeNetwork.roleSignal(air),cn.wanggong.railbrakes.AirBrakeNetwork.compressorSignal(air))+(sample.valid()?"":" · "+sample.problem()));
        }
        if(problem.isEmpty()){
            if(nodes==0)problem="本车未找到气动制动设备";
            else if(masters==0)problem="仅检测到车厢制动设备：保留制动，牵引需机车主机";
            else if(masters>1)problem="本车有 "+masters+" 台机车制动主机：保留制动，请仅保留一台";
        }
        devices.sort(String::compareTo);
        return new Pressure(Double.isFinite(bp)?bp:0,Math.clamp(bc,0,400),Math.clamp(ibc,0,400),masters,valid,problem,List.copyOf(devices));
    }
    public static List<BrakeUnit> brakeUnits(ServerSubLevel body){
        var units=new ArrayList<BrakeUnit>();
        for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()){
            if(!(be instanceof AirBrakeBlockEntity air)||be.isRemoved())continue;
            var sample=BrakePressureSnapshot.read(air);
            if(sample.channels().containsKey("BC"))
                units.add(new BrakeUnit(sample.position(),Math.clamp(sample.value("BC"),0,400)));
        }
        return List.copyOf(units);
    }
    public static BrakeApplication brakeAt(List<BrakeUnit> units,BlockPos position,double fallback,boolean fallbackValid){
        BrakeUnit nearest=null;double nearestDistance=Double.POSITIVE_INFINITY;
        for(var unit:units){
            double distance=unit.position().distSqr(position);
            if(distance<nearestDistance){nearest=unit;nearestDistance=distance;}
        }
        return nearest==null?new BrakeApplication(fallback,fallbackValid):new BrakeApplication(nearest.bc(),true);
    }
}
