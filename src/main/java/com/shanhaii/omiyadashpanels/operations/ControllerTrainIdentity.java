package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.*;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.block.OmiyaBlocks;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import java.util.*;

/** Supplies the existing Signals train provider with controller identity, without placing a hidden block. */
public final class ControllerTrainIdentity {
    private static final Map<TrainControlModule,Adapter> ADAPTERS=new IdentityHashMap<>();
    private static Map<UUID,String> consistNumbers=Map.of();
    public static void clear(){ADAPTERS.clear();consistNumbers=Map.of();}
    public static boolean isPanelIdentity(AtsResponderBlockEntity r){return r instanceof Adapter;}
    /** Only physical responders feed this index. Panel adapters already resolve through this class. */
    public static void updateConsistNumbers(Map<UUID,String> numbers){consistNumbers=Map.copyOf(numbers);}
    public static Collection<AtsResponderBlockEntity> all() {
        var server=ServerLifecycleHooks.getCurrentServer();var result=new ArrayList<>(AtsResponderBlockEntity.LOADED);
        if(server==null){clear();return result;}
        Set<TrainControlModule> live=Collections.newSetFromMap(new IdentityHashMap<>());
        Set<UUID> activeResponderBodies=new HashSet<>();
        for(var r:result)if(r.active()&&!r.isRemoved()&&r.getLevel()!=null&&r.getLevel().getServer()==server){var b=dev.ryanhcode.sable.Sable.HELPER.getContaining(r);if(b!=null)activeResponderBodies.add(b.getUniqueId());}
        for(var level:server.getAllLevels())for(var panel:CouplingPanels.loaded(level))for(var m:panel.getModules().values())if(m instanceof TrainControlModule c) {
            var body=CouplingPanels.body(c);if(body==null||activeResponderBodies.contains(body.getUniqueId()))continue;
            var adapter=ADAPTERS.get(c);
            if(adapter==null||!adapter.getBlockPos().equals(c.getParentPos())){adapter=new Adapter(c);ADAPTERS.put(c,adapter);}
            live.add(c);adapter.setLevel(level);result.add(adapter);
        }
        ADAPTERS.keySet().retainAll(live);return List.copyOf(result);
    }
    public record Identity(String number,String name,String color) {}

    public static Identity resolve(TrainControlModule controller) {
        return resolve(controller, true);
    }

    /** A run previously claimed by this desk cannot by itself identify the train on the HUD. */
    public static Identity forDisplay(TrainControlModule controller) {
        return resolve(controller, false);
    }

    private static Identity resolve(TrainControlModule controller, boolean includeClaimedRuns) {
        var local=localIdentity(controller,includeClaimedRuns);
        if(!controller.noTrainNumber() && controller.trainNumber.get().isBlank()
                && controller.parentBlockEntity!=null && CouplingPanels.root(controller) instanceof net.minecraft.server.level.ServerLevel level) {
            var view=TrainControlNetwork.view(level,controller);
            if(view!=null && view.trainNumberSource()!=null && view.trainNumberSource()!=controller) {
                var lead=localIdentity(view.trainNumberSource(),includeClaimedRuns);
                return new Identity(lead.number(),local.name(),local.color());
            }
        }
        return local;
    }

    private static Identity localIdentity(TrainControlModule controller, boolean includeClaimedRuns) {
        String number=controller.trainNumber.get(), name=controller.trainName.get(), color=controller.trainColor.get();
        var body=controller.parentBlockEntity==null ? null : CouplingPanels.body(controller);
        if(body==null || !(CouplingPanels.root(controller) instanceof net.minecraft.server.level.ServerLevel level))
            return new Identity(number,name,color);
        var responders=AtsResponderBlockEntity.LOADED.stream().filter(r->r.active() && !r.isRemoved()
                && r.getLevel()!=null && dev.ryanhcode.sable.Sable.HELPER.getContaining(r)==body).toList();
        if(!controller.noTrainNumber() && number.isBlank()) {
            UUID controllerId=((ModuleIdentity)(Object)controller).moduleId();
            var ops=RailwayOperations.get(level.getServer());
            var bodyId=body.getUniqueId();
            number=unique(responders,AtsResponderBlockEntity::trainNumber);
            if(number.isBlank())number=consistNumbers.getOrDefault(bodyId,"");
            if(!number.isBlank())number=ops.serviceNumberForAts(number);
            var matches=ops.runs().stream().filter(r->!Set.of("CANCELLED","COMPLETE").contains(r.state)
                    && (bodyId.equals(r.requiredVehicle) || includeClaimedRuns && (bodyId.equals(r.vehicle)
                    || r.vehicle==null && r.requiredVehicle==null && controllerId.equals(r.controller)))).map(r->r.trainNumber).distinct().toList();
            if(number.isBlank() && matches.size()==1) number=matches.getFirst();
            if(number.isBlank() && matches.isEmpty()) number=ops.nextAssignedNumber(body.getUniqueId());
        }
        if(name.isBlank()) name=unique(responders,AtsResponderBlockEntity::trainName);
        if(name.isBlank()) name=Objects.toString(body.getName(),"");
        if(!controller.noTrainNumber() && number.isBlank()&&!name.isBlank()){
            var ops=RailwayOperations.get(level.getServer());
            if(ops.hasNumber(name,body.getUniqueId()))number=name.strip();
        }
        if(color.isBlank()) color=unique(responders,AtsResponderBlockEntity::color);
        return new Identity(number,name,color);
    }

    /** Read-only snapshot for unclaimed services. Never acquire a cab from the WebUI. */
    public static com.google.gson.JsonObject pendingMatches(net.minecraft.server.MinecraftServer server){
        var result=new com.google.gson.JsonObject();
        var ops=RailwayOperations.get(server);
        var runs=ops.runs();
        var pending=runs.stream().filter(r->!r.pendingPlacement && r.controller==null && !r.paused
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        if(pending.isEmpty())return result;
        record Cab(UUID vehicle,String number,String reported,TrainControlModule control){}
        var cabs=new ArrayList<Cab>();
        for(var level:server.getAllLevels())for(var panel:CouplingPanels.loaded(level))
            for(var module:panel.getModules().values())if(module instanceof TrainControlModule c){
                var body=CouplingPanels.body(c);
                if(body!=null){
                    UUID vehicle=body.getUniqueId();
                    String reported=ops.serviceNumberForAts(consistNumbers.getOrDefault(vehicle,""));
                    cabs.add(new Cab(vehicle,CabNavigation.number(resolve(c).number()),reported,c));
                }
            }
        for(var r:pending){
            var current=ops.currentRun(r.trainNumber);
            if(current!=null && current!=r){
                result.addProperty(r.id.toString(),"排队中，等待 "+current.trainNumber+" · "+current.route.name()+" 完成后接班");
                continue;
            }
            String number=CabNavigation.number(r.trainNumber);
            var matching=cabs.stream().filter(c->number.equals(c.number())).toList();
            var eligible=matching.stream().filter(c->r.requiredVehicle==null||r.requiredVehicle.equals(c.vehicle())).toList();
            var free=eligible.stream().filter(c->runs.stream().noneMatch(other->c.vehicle().equals(other.vehicle)
                    && other.controller!=null && !Set.of("COMPLETE","CANCELLED").contains(other.state))).toList();
            String why;
            if(matching.isEmpty()){
                var reported=cabs.stream().filter(c->number.equals(c.reported()) && !c.control().trainNumber.get().isBlank())
                        .map(Cab::number).distinct().sorted().toList();
                why=reported.isEmpty()?"当前已加载车辆中没有识别为 "+r.trainNumber+" 的总控。请在车辆参数页核对车次及车辆是否已加载。"
                        :"编组应答器报告 "+r.trainNumber+"，车上总控手填车次为 "+String.join("、",reported)+"。请核对车辆参数。";
            }
            else if(eligible.isEmpty())why="已识别同号车辆，但与班次限定的本务车辆不符。";
            else if(free.isEmpty()){
                var other=runs.stream().filter(o->o.controller!=null&&!Set.of("COMPLETE","CANCELLED").contains(o.state)
                        && eligible.stream().anyMatch(c->c.vehicle().equals(o.vehicle))).findFirst();
                why="同号车辆仍绑定班次 "+other.map(o->o.trainNumber).orElse("")+"，请先在运行监视核对该班次。";
            }else if(free.stream().noneMatch(c->c.control().automatic()||ManualTimetable.occupied((net.minecraft.server.level.ServerLevel)CouplingPanels.root(c.control()),c.control())))why="等待司机入座手动按表行驶，或启用自动驾驶。";
            else if(free.stream().noneMatch(c->c.control().status()==TrainControlModule.TRANSMITTING))
                why="已识别同号车辆，等待本务驾驶端取得唯一发射权。请检查本务开关、隔离和总控冲突。";
            else why="已识别同号车辆，等待唯一班次和总控完成接管。";
            result.addProperty(r.id.toString(),why);
        }
        return result;
    }

    private static String unique(List<AtsResponderBlockEntity> responders,
            java.util.function.Function<AtsResponderBlockEntity,String> read) {
        var values=responders.stream().map(read).filter(v->v!=null && !v.isBlank()).distinct().limit(2).toList();
        return values.size()==1?values.getFirst():"";
    }

    private static final class Adapter extends AtsResponderBlockEntity {
        private final TrainControlModule controller;
        Adapter(TrainControlModule c){super(c.getParentPos(),OmiyaBlocks.ATS_RESPONDER.get().defaultBlockState());controller=c;}
        @Override public String trainName(){return resolve(controller).name();}
        @Override public String driverName(){return controller.currentDriver();}
        @Override public String trainNumber(){return resolve(controller).number();}
        @Override public String color(){return resolve(controller).color();}
        @Override public boolean active(){return controller.status()==TrainControlModule.TRANSMITTING;}
        @Override public void assignTrainNumber(String number){String value=CabNavigation.number(number);TrainControlNetwork.assignTrainNumber(controller,value,value.isEmpty());}
        @Override public void assignColor(String color){controller.trainColor.set(normalizeColor(color));CouplingPanels.sync(controller);}
        @Override public void setSettings(String train,String driver,boolean enabled,String number,String color){
            controller.trainName.set(normalizeName(train));controller.driverName.set(normalizeName(driver));assignTrainNumber(number);assignColor(color);
        }
    }
}
