package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.*;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Each phase confirms real device state. Replaying a saved phase never recreates an existing link. */
public final class AutomaticCoupling {
    private static final Map<net.minecraft.server.level.ServerLevel,Set<moth.boxxed.panels.api.module.Module>> LEASES=new WeakHashMap<>();
    private static boolean isolated(VehicleEnds.End end) {
        return end.modules().stream().anyMatch(m -> m instanceof TrainControlModule c && c.isolateRequested());
    }
    public static boolean owns(moth.boxxed.panels.api.module.Module m){return m!=null && CouplingPanels.root(m) instanceof ServerLevel level && LEASES.getOrDefault(level,Set.of()).contains(m);}
    public static void clear(){LEASES.clear();}
    /** A scheduled target must stay secured while its partner is still fitting the trainline. */
    static boolean waitingPartner(ServerLevel level,RailwayOperations.Run run,UUID body){
        if(run.controller!=null || run.step!=0 || run.cycle!=0)return false;
        for(var step:run.route.steps()){
            if(step.action()!=RailwayOperations.Action.ATTACH && step.action()!=RailwayOperations.Action.DETACH)continue;
            if(step.action()!=RailwayOperations.Action.DETACH)return false;
            var partner=VehicleEnds.resolve(level,step.targetEndId());
            return partner!=null && body.equals(partner.body());
        }
        return false;
    }
    /** Reconcile before the first ATS sample of the new consist, even before the MU cable is fitted. */
    public static void refreshRouteOwners(ServerLevel level){
        var ops=RailwayOperations.get(level.getServer());
        for(var run:ops.runs()){
            if(run.controller==null || !level.dimension().location().toString().equals(run.dimension)
                    || run.state.equals("COMPLETE") || run.state.equals("CANCELLED"))continue;
            var step=run.route.steps().get(run.step);
            boolean attach=step.action()==RailwayOperations.Action.ATTACH;
            if(!attach && step.action()!=RailwayOperations.Action.DETACH)continue;
            var a=VehicleEnds.resolve(level,step.vehicleEndId());
            var b=VehicleEnds.resolve(level,step.targetEndId());
            var mechanical=MechanicalCoupling.get();
            if(a==null || b==null || mechanical==null || a.body()==null || !a.body().equals(run.vehicle)
                    || b.body()==null || a.body().equals(b.body()))continue;
            try{
                if(mechanical.occupied(a,b))continue;
                boolean paired=mechanical.secured(a,b);
                String lead=PhysicalSignalBridge.trainId(level,a.port().module().getParentPos());
                String target=PhysicalSignalBridge.trainId(level,b.port().module().getParentPos());
                if(lead==null || target==null)continue;
                if(run.couplingOwner==null){
                    if(paired==attach || paired!=lead.equals(target))continue;
                    run.couplingOwner=lead;
                    run.couplingPartner=target;
                    ops.setDirty();
                }else if(paired==attach && lead.equals(target)==attach && !lead.equals(run.couplingOwner)
                        && (attach || !mechanical.paired(a,b) && !linked(a,b))){
                    StationRouteService.rebindCoupling(level.getServer(),run,lead,attach);
                    run.couplingOwner=lead;
                    run.couplingPartner=target;
                    ops.setDirty();
                }
            }catch(IllegalArgumentException unavailable){
                // The normal operation check reports missing equipment without moving any route.
            }
        }
    }
    public static void refreshLeases(ServerLevel level){
        var locked=Collections.newSetFromMap(new IdentityHashMap<moth.boxxed.panels.api.module.Module,Boolean>());
        var ops=RailwayOperations.get(level.getServer());
        for(var run:ops.runs())if(!run.operationStage.isEmpty()&&!run.state.equals("COMPLETE")){
            var step=run.route.steps().get(run.step);
            if(!reserved(ops,run,step))continue;
            if(run.paused||Set.of("FAULT","EMERGENCY","MANUAL","BLOCKED").contains(run.state)) {
                boolean safe=hold(level,ops,run);
                if(safe&&run.state.equals("CANCELLED")){run.operationStage="";ops.setDirty();continue;}
            }
            for(UUID id:new UUID[]{step.vehicleEndId(),step.targetEndId()}){var end=VehicleEnds.resolve(level,id);if(end!=null&&!isolated(end)&&end.brake()!=null)locked.add(end.brake());}
        }
        LEASES.put(level,locked);
    }
    /** Only a run that acquired both ends may actuate them, including during pause/cancel. */
    public static boolean hold(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run){
        var step=run.route.steps().get(run.step);if(!reserved(ops,run,step))return false;
        var a=VehicleEnds.resolve(level,step.vehicleEndId());var b=VehicleEnds.resolve(level,step.targetEndId());
        if(a==null||b==null||isolated(a)||isolated(b)||!Objects.equals(a.body(),run.vehicle)){secured(ops,run,false);return false;}
        boolean ah=a.held(),bh=b.held(),safe=ah&&bh&&a.stationary()&&b.stationary();secured(ops,run,safe);return safe;
    }
    private static void secured(RailwayOperations ops,RailwayOperations.Run run,boolean value){if(run.endsSecured!=value){run.endsSecured=value;ops.setDirty();}}
    private static boolean reserved(RailwayOperations ops,RailwayOperations.Run run,RailwayOperations.Step step){
        return !run.operationStage.isEmpty()&&step.vehicleEndId()!=null&&step.targetEndId()!=null
                &&!busy(ops,run,step.vehicleEndId())&&!busy(ops,run,step.targetEndId());
    }
    public static boolean approachAligned(ServerLevel level,RailwayOperations.Step step,RailPosition position){
        var a=VehicleEnds.resolve(level,step.vehicleEndId());var b=VehicleEnds.resolve(level,step.targetEndId());var mechanical=MechanicalCoupling.get();
        if(a==null||b==null||mechanical==null)return false;
        var edge=position.edge();double t=Math.clamp(position.position()/Math.max(.001,edge.getLength()),0,1);
        var direction=edge.getPosition(position.graph(),Math.min(1,t+.01)).subtract(edge.getPosition(position.graph(),Math.max(0,t-.01))).normalize();
        return mechanical.approachDirection(a,b).dot(direction)>.7;
    }
    public record Result(boolean complete,boolean approach,String state,String reason){}
    public static Result tick(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,RailwayOperations.Step step) {
        var result=evaluate(level,ops,run,step);
        if(!result.approach()&&!result.complete()&&!result.state().equals("CHARGING")){
            hold(level,ops,run);
        }
        return result;
    }
    private static Result evaluate(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,RailwayOperations.Step step) {
        try {
            var a=VehicleEnds.resolve(level,step.vehicleEndId());var b=VehicleEnds.resolve(level,step.targetEndId());
            if(a==null||b==null)return waitFor("等待两侧车辆端部加载");
            if(isolated(a)||isolated(b))return waitFor("等待本节车退出隔离");
            if(a.body()==null||b.body()==null||a.body().equals(b.body()))return fault("车辆端部必须属于不同物理体");
            if(!a.body().equals(run.vehicle))return fault("本务机车端部与运行实例不一致");
            if(busy(ops,run,a.id())||busy(ops,run,b.id()))return waitFor("车辆端部被其他运行实例占用");
            var mechanical=MechanicalCoupling.get();if(mechanical==null)return fault("SimuRail 机械连解挂接口不可用");
            if(mechanical.occupied(a,b)||PneumaticAutomation.occupied(a,b)||foreign(a,b)||foreign(b,a))return fault("端部已被其他机械、电气或气路连接占用");
            if(a.port().holder()!=null||b.port().holder()!=null)return waitFor("插头正被玩家手持");
            boolean attach=step.action()==RailwayOperations.Action.ATTACH;
            if(!attach && run.operationStage.isEmpty() && !mechanical.secured(a,b))
                return fault("解挂前未确认指定两端的机械连接");
            if(run.operationStage.isEmpty())phase(ops,run,attach?"APPROACH":"SECURE");
            refreshLeases(level);
            if(run.operationStage.equals("APPROACH")) {
                if(!b.held()||!b.stationary())return waitFor("等待目标车辆防溜制动 BC ≥ 100 kPa 并停稳");
                if(!mechanical.bothElectric(a,b)&&!linked(a,b)&&!hasResource(a,b,"reverser_addon:coupling_cable"))return waitFor("物料箱缺少重联线");
                if(!hasResource(a,b,"railbrakes:brake_pipe")&&!PneumaticAutomation.paired(a,b))return waitFor("物料箱缺少 BP 软管（制动管物品）");
                mechanical.prepare(a,b);
                if(!mechanical.paired(a,b)) {
                    double distance=mechanical.distance(a,b);
                    if(distance>4)return waitFor("车钩相距超过 4 m，检查低速接近路径点");
                    if(distance>.14)return new Result(false,true,"SHUNTING","低速接近目标车钩："+String.format(Locale.ROOT,"%.2f m",distance));
                    return waitFor("等待 SimuRail 校验车钩类型、对向及机械连接");
                }
                if(!mechanical.secured(a,b))return waitFor("等待 SimuRail 建立实际机械物理约束");
                phase(ops,run,"SECURE");
            }
            if(run.operationStage.equals("SECURE")) {
                if(!a.held()||!b.held()||!a.stationary()||!b.stationary())return waitFor("等待两侧防溜制动与停稳确认");
                if(attach&&!mechanical.secured(a,b))return fault("机械连接已丢失");
                if(run.arrived<0){run.arrived=(long)ops.seconds();ops.setDirty();}
                phase(ops,run,attach?"MU_CONNECT":"COCKS_CLOSE");
            }
            if(run.operationStage.equals("MU_CONNECT")) {
                if(!mechanical.secured(a,b))return fault("连接重联前机械约束已丢失");
                if(mechanical.bothElectric(a,b)){
                    if(!mechanical.conducting(a,b))return waitFor("等待两端电联钩触点导通");
                }else {
                    a.port().module().openAutomatically();b.port().module().openAutomatically();
                    if(!linked(a,b)){
                        var resource=take(a,b,"reverser_addon:coupling_cable");if(resource==null)return waitFor("物料箱缺少重联线");
                        if(!CouplingNetworkSavedData.connect(level,a.port().reference(),b.port().reference())){resource.restore();return waitFor("重联线连接被拒绝");}
                    }
                }
                phase(ops,run,"COCKS_CLOSE");
            }
            if(run.operationStage.equals("COCKS_CLOSE")) {
                if(!PneumaticAutomation.valve(a,false)||!PneumaticAutomation.valve(b,false))return waitFor("等待两侧塞门关闭");
                phase(ops,run,attach?"HOSE_CONNECT":"HOSE_DISCONNECT");
            }
            if(run.operationStage.equals("HOSE_CONNECT")) {
                if(!mechanical.secured(a,b)||!muConnected(mechanical,a,b))return fault("连接阶段的机械或重联链已中断");
                if(!PneumaticAutomation.paired(a,b)) {
                    var resource=take(a,b,"railbrakes:brake_pipe");if(resource==null)return waitFor("物料箱缺少 BP 软管");
                    try{PneumaticAutomation.connect(a,b);}catch(Exception failure){resource.restore();throw failure;}
                }
                phase(ops,run,"COCKS_OPEN");
            }
            if(run.operationStage.equals("COCKS_OPEN")) {
                if(!PneumaticAutomation.paired(a,b))return fault("开塞门前风管连接已丢失");
                if(!PneumaticAutomation.valve(a,true)||!PneumaticAutomation.valve(b,true))return waitFor("等待两侧塞门开启");
                phase(ops,run,"CHARGE");
            }
            if(run.operationStage.equals("CHARGE")) {
                if(!mechanical.secured(a,b)||!muConnected(mechanical,a,b)||!PneumaticAutomation.paired(a,b)){a.held();b.held();return fault("充风期间连接链中断，已重新施加两侧防溜制动");}
                if(!receiversReady(a,b)){a.held();b.held();return waitFor("等待总控发射唯一且接收端控制链有效，保持两侧防溜");}
                if(!departureDue(ops,run,step))return new Result(false,false,"DWELL","连挂完成，保持制动等待出发时间与最小停留时间");
                AutomaticDriving.releaseBrake(a.brake());AutomaticDriving.releaseBrake(b.brake());
                secured(ops,run,false);
                if(!charged(a)||!charged(b))return new Result(false,false,"CHARGING","等待两侧 BP ≥ 450 kPa、BC ≤ 30 kPa");
                phase(ops,run,"DONE");
            }
            if(run.operationStage.equals("HOSE_DISCONNECT")) {
                PneumaticAutomation.disconnect(a,b);if(PneumaticAutomation.paired(a,b))return waitFor("等待风管断开");phase(ops,run,"MU_DISCONNECT");
            }
            if(run.operationStage.equals("MU_DISCONNECT")) {
                if(linked(a,b))CouplingNetworkSavedData.disconnect(level,a.port().reference());
                if(linked(a,b))return waitFor("等待重联线断开");phase(ops,run,"MECHANICAL_DISCONNECT");
            }
            if(run.operationStage.equals("MECHANICAL_DISCONNECT")) {
                if(!a.held()||!b.held()||!a.stationary()||!b.stationary())return waitFor("机械解挂前重新确认两侧防溜");
                mechanical.detach(a,b);if(mechanical.paired(a,b)||mechanical.conducting(a,b))return waitFor("等待机械车钩解挂及触点断开");phase(ops,run,"DONE");
                refreshRouteOwners(level);
            }
            if(run.operationStage.equals("DONE")&&!departureDue(ops,run,step))return new Result(false,false,"DWELL","作业完成，保持制动等待出发时间与最小停留时间");
            return new Result(run.operationStage.equals("DONE"),false,"WORKING",run.operationStage);
        } catch(ReflectiveOperationException|LinkageError unavailable){return fault("RailBrakes/SimuRail 接口版本不兼容："+unavailable.getClass().getSimpleName());}
          catch(IllegalArgumentException|IllegalStateException invalid){return fault(invalid.getMessage());}
    }
    /** Physical observations only; the driver operates the couplers, hoses, and cocks. */
    static boolean manualWorkComplete(ServerLevel level,RailwayOperations.Run run,RailwayOperations.Step step){
        var a=VehicleEnds.resolve(level,step.vehicleEndId());var b=VehicleEnds.resolve(level,step.targetEndId());
        var m=MechanicalCoupling.get();
        if(a==null||b==null||m==null||!Objects.equals(a.body(),run.vehicle)||!a.stationary()||!b.stationary())return false;
        try{
            if(m.occupied(a,b)||foreign(a,b)||foreign(b,a)||PneumaticAutomation.occupied(a,b))return false;
            if(step.action()==RailwayOperations.Action.ATTACH)
                return m.secured(a,b)&&muConnected(m,a,b)&&PneumaticAutomation.paired(a,b)
                        &&PneumaticAutomation.open(a)&&PneumaticAutomation.open(b)&&charged(a)&&charged(b);
            if(m.paired(a,b)&&!run.manualPairSeen){run.manualPairSeen=true;RailwayOperations.get(level.getServer()).setDirty();}
            return run.manualPairSeen&&!m.paired(a,b)&&!m.conducting(a,b)&&!linked(a,b)&&!PneumaticAutomation.paired(a,b)
                    &&!PneumaticAutomation.open(a)&&!PneumaticAutomation.open(b);
        }catch(ReflectiveOperationException|IllegalStateException|IllegalArgumentException ex){return false;}
    }
    private static boolean departureDue(RailwayOperations ops,RailwayOperations.Run run,RailwayOperations.Step step){return run.departureDue((long)ops.seconds());}
    private static boolean busy(RailwayOperations ops,RailwayOperations.Run self,UUID end){return ops.runs().stream().filter(r->r!=self&&!r.state.equals("COMPLETE")&&!r.operationStage.isEmpty()&&(self.operationStage.isEmpty()||r.id.compareTo(self.id)<0)).anyMatch(r->{var s=r.route.steps().get(r.step);return end.equals(s.vehicleEndId())||end.equals(s.targetEndId());});}
    private static void phase(RailwayOperations ops,RailwayOperations.Run run,String next){run.operationStage=next;ops.setDirty();}
    private static Result waitFor(String reason){return new Result(false,false,"WORKING",reason);}
    private static Result fault(String reason){return new Result(false,false,"FAULT",reason);}
    private static boolean muConnected(MechanicalCoupling mechanical,VehicleEnds.End a,VehicleEnds.End b){
        return mechanical.conducting(a,b) || linked(a,b) && a.port().module().isCoverOpen() && b.port().module().isCoverOpen();
    }
    private static boolean linked(VehicleEnds.End a,VehicleEnds.End b){return a.port().linkedEndpoint()!=null&&a.port().linkedEndpoint().sameSocket(b.port().reference())&&b.port().linkedEndpoint()!=null&&b.port().linkedEndpoint().sameSocket(a.port().reference());}
    private static boolean foreign(VehicleEnds.End a,VehicleEnds.End b){return a.port().linkedEndpoint()!=null&&!a.port().linkedEndpoint().sameSocket(b.port().reference());}
    private static boolean charged(VehicleEnds.End end){var bp=end.pressure("BP");var bc=end.pressure("BC");return bp!=null&&bc!=null&&bp>=450&&bc<=30;}
    private static boolean receiversReady(VehicleEnds.End a,VehicleEnds.End b){var ca=a.modules().stream().filter(m->m instanceof TrainControlModule).map(m->(TrainControlModule)m).toList();var cb=b.modules().stream().filter(m->m instanceof TrainControlModule).map(m->(TrainControlModule)m).toList();return ca.stream().filter(c->c.status()==TrainControlModule.TRANSMITTING).count()==1&&cb.stream().filter(c->c.status()==TrainControlModule.RECEIVING).count()==1;}
    private record Taken(Container inventory,int slot,ItemStack item){void restore(){var current=inventory.getItem(slot);if(current.isEmpty())inventory.setItem(slot,item);else if(ItemStack.isSameItemSameComponents(current,item))current.grow(item.getCount());else throw new IllegalStateException("物料箱在同一服务端操作中发生变化");inventory.setChanged();}}
    private static boolean hasResource(VehicleEnds.End a,VehicleEnds.End b,String id){return find(a,b,id)!=null;}
    private static Taken find(VehicleEnds.End a,VehicleEnds.End b,String id){for(var e:List.of(a,b)){var inv=e.inventory();if(inv==null)continue;for(int i=0;i<inv.getContainerSize();i++){var stack=inv.getItem(i);if(!stack.isEmpty()&&BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(ResourceLocation.parse(id)))return new Taken(inv,i,stack.copyWithCount(1));}}return null;}
    private static Taken take(VehicleEnds.End a,VehicleEnds.End b,String id){var found=find(a,b,id);if(found==null)return null;found.inventory.removeItem(found.slot,1);found.inventory.setChanged();return found;}
}
