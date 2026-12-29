package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

import static com.shanhaii.omiyadashpanels.consist.ConsistControls.*;

/** Only a placed train with a driving desk at both outer ends changes masters. */
public final class CabTurnback {
    private CabTurnback() {}
    private static final String STOP="CAB_STOP", RELEASE="CAB_RELEASE", ACCEPT="CAB_ACCEPT";
    private static final Set<String> STAGES=Set.of(STOP,RELEASE,ACCEPT);
    private static final Set<String> INACTIVE=Set.of("CANCELLED","COMPLETE","FAULT","EMERGENCY");

    private record End(Car car,TrainControlModule desk,Module master,Module automatic,Module ats) {
        static End of(ServerLevel level,Car car,TrainControlModule desk) {
            var master=PlacementCab.source(level,car,desk,TrainControlModule.SWITCH);
            var auto=PlacementCab.source(level,car,desk,TrainControlModule.AUTO_MODE);
            var ats=PlacementCab.source(level,car,desk,TrainControlModule.ATS_ENABLE);
            require(master!=null && auto!=null && master!=auto,car.label+" · 本务及自动开关接线无效");
            return new End(car,desk,master,auto,ats);
        }
        void switchTo(boolean enabled) {
            var changes=new CompoundTag();
            if (!enabled) PlacementCab.toggle(car,master,false,changes);
            PlacementCab.toggle(car,automatic,enabled,changes);
            if (enabled) {
                desk.driverReleased=true;
                PlacementCab.prepareLead(car,desk,changes);
                if (ats!=null && ats!=master) PlacementCab.toggle(car,ats,true,changes);
                PlacementCab.toggle(car,master,true,changes);
            }
        }
    }

    private static Car car(ServerLevel level,List<UUID> bodies,int index) {
        var container=SubLevelContainer.getContainer(level);
        var id=bodies.get(index);
        String name=(index+1)+" 车";
        require(container!=null && container.getSubLevel(id) instanceof ServerSubLevel,name+" · 等待车体加载");
        var body=(ServerSubLevel)container.getSubLevel(id);
        require(!body.isRemoved() && !body.getPlot().getLoadedChunks().isEmpty(),name+" · 等待驾驶台加载");
        return new Car(body,name,false);
    }

    /** Called at a booked reversal with the doors closed. False retains the locomotive reverser path. */
    public static boolean begin(RailwayOperations ops,Run run,TrainControlModule controller) {
        if (STAGES.contains(run.operationStage)) return true;
        var ids=run.placementBodies;
        if (ids==null || ids.isEmpty() || controller.traction().steam()
                || !(CouplingPanels.root(controller) instanceof ServerLevel level)) return false;
        int lead=ids.indexOf(run.vehicle);
        if (lead!=0 && lead!=ids.size()-1) return false;
        try {
            var target=car(level,ids,ids.size()-1-lead);
            if (target.desks().isEmpty() || ids.size()==1 && target.desks().size()<2) return false;
            require(moduleId(controller).equals(run.controller) && controller.isTransmitter()
                    && controller.automatic(),"原本务与班次不匹配");
            require(run.operationStage.isEmpty(),"其他编组作业尚未完成");
            run.operationStage=STOP;
            block(ops,run,"等待停车并撤销牵引");
        } catch (IllegalArgumentException e) {
            block(ops,run,e.getMessage());
        }
        return true;
    }

    private static void block(RailwayOperations ops,Run run,String reason) {
        String message="折返换端 · "+reason;
        if ("BLOCKED".equals(run.state) && message.equals(run.reason)) return;
        run.state="BLOCKED";
        run.reason=message;
        run.issue=RailwayOperations.Issue.track("车辆","");
        ops.setDirty();
    }

    private static TrainControlModule opposite(Car car,TrainControlModule old) {
        var seat=PhysicalTraction.cab(old);
        require(seat!=null && seat.forward!=null,"原驾驶台方向未校准");
        var peers=car.desks().stream().filter(d->d!=old && PhysicalTraction.cab(d)!=null
                && PhysicalTraction.cab(d).forward==seat.forward.getOpposite()).toList();
        require(peers.size()==1,"同车反向驾驶台不唯一或方向不符");
        return peers.getFirst();
    }

    /** Called after the physical backend, before crew sampling. Stage and run binding survive a save. */
    public static void tick(ServerLevel level) {
        var ops=RailwayOperations.get(level.getServer());
        for (var run:ops.runs()) {
            if (!STAGES.contains(run.operationStage) || !level.dimension().location().toString().equals(run.dimension)
                    || run.paused || INACTIVE.contains(run.state)) continue;
            try {
                advance(level,ops,run);
            } catch (IllegalArgumentException e) {
                block(ops,run,e.getMessage());
            }
        }
    }

    private static void advance(ServerLevel level,RailwayOperations ops,Run run) {
        var ids=run.placementBodies;
        require(ids!=null && !ids.isEmpty() && run.route.steps().get(run.step).action()==RailwayOperations.Action.REVERSE,
                "车列或折返作业已变化");
        int lead=ids.indexOf(run.vehicle);
        require(lead==0 || lead==ids.size()-1,"原本务车位已变化");
        var origin=car(level,ids,lead);
        var target=car(level,ids,ids.size()-1-lead);
        var old=origin.desks().stream().filter(c->moduleId(c).equals(run.controller)).findFirst()
                .orElseThrow(()->new IllegalArgumentException("原驾驶台未加载"));
        boolean same=ids.size()==1;
        var incoming=same?opposite(origin,old):PlacementCab.select(level,List.of(origin,target),1,new JsonObject(),"auto");
        require(run.placement!=null && run.placement.unattended()
                && ConsistService.permitsDesk(level,run,target.id(),incoming)
                && ConsistService.permitsDesk(level,run,origin.id(),old),target.label+" · 班次或驾驶台未许可无人换端");
        require(!old.emergency() && !incoming.emergency() && !old.protection.tripped() && !incoming.protection.tripped(),
                "紧急制动或 ATS 保护有效");
        require(!incoming.isolateRequested() && !old.isolateRequested(),"驾驶台已隔离");
        var seat=PhysicalTraction.cab(incoming);
        require(seat.forward!=null,target.label+" · 座位方向未校准");
        var axis=seat.forward.getNormal();
        var away=new org.joml.Vector3d(target.body.logicalPose().position()).sub(origin.body.logicalPose().position());
        require(same || target.body.logicalPose().orientation().transform(new org.joml.Vector3d(axis.getX(),0,axis.getZ())).dot(away)>0,
                target.label+" · 驾驶台朝向车列内部");
        var physical=TrainDynamicsSampler.connectedBodies(level,origin.body);
        var actual=new HashSet<UUID>();
        for (var body:physical) {
            actual.add(body.getUniqueId());
            require(body.latestLinearVelocity.length()<.05,"等待全列停稳");
        }
        require(actual.containsAll(ids),"物理编组不完整");
        require(Math.abs(PhysicalTraction.status(old).tractionKN())<.01
                && Math.abs(PhysicalTraction.status(incoming).tractionKN())<.01,"等待牵引回零");
        for (var player:level.players()) {
            var anchor=ControlSessions.crewAnchor(player);
            if (anchor==null) continue;
            var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,anchor);
            require(body==null || !actual.contains(body.getUniqueId()),"乘务席已占用");
        }
        var expected=STOP.equals(run.operationStage)?old:ACCEPT.equals(run.operationStage)?incoming:null;
        for (var panel:CouplingPanels.loaded(level)) for (var m:panel.getModules().values()) {
            if (!(m instanceof TrainControlModule desk) || CouplingPanels.body(desk)==null
                    || !actual.contains(CouplingPanels.body(desk).getUniqueId())) continue;
            require(!com.shanhaii.omiyadashpanels.operations.ManualTimetable.occupied(level,desk),"驾驶台已被乘用");
            require(desk.status()!=TrainControlModule.CONFLICT,"多台主发冲突");
            require(!desk.isTransmitter() || desk==expected,"等待其他驾驶台撤主发");
        }
        require(ops.runs().stream().noneMatch(other->other!=run && !INACTIVE.contains(other.state)
                && target.id().equals(other.vehicle) && other.controller!=null),"新本务已被其他班次占用");
        var from=End.of(level,origin,old);
        var to=End.of(level,target,incoming);
        switch (run.operationStage) {
            case STOP -> {
                require(old.isTransmitter() && old.automatic() && old.atsEnabled(),"原本务失效");
                require(old.trainlineCars.contains("body:"+target.id()),"新本务重联不可达");
                require(old.doors!=null && old.doors.closed(),"等待全列关门确认");
                old.driverReleased=true;
                from.switchTo(false);
                run.operationStage=RELEASE;
                block(ops,run,"等待旧端退出");
            }
            case RELEASE -> {
                require(!old.isTransmitter() && !old.automatic(),"等待旧端退出");
                to.switchTo(true);
                run.operationStage=ACCEPT;
                block(ops,run,"等待新端主发、自动及 ATS 回读");
            }
            case ACCEPT -> {
                require(incoming.status()==TrainControlModule.TRANSMITTING && incoming.isTransmitter()
                        && incoming.automatic() && incoming.atsEnabled(),"等待新端主发、自动及 ATS 回读");
                require(incoming.trainlineCars.contains("body:"+origin.id()) && old.status()==(same?TrainControlModule.WAITING:TrainControlModule.RECEIVING),
                        "等待旧端接收");
                require(incoming.doors!=null && incoming.doors.closed(),"等待新本务关门确认");
                require(run.platformDoorControls==null || run.platformDoorControls.isEmpty(),"等待站台门交接");
                var departure=TrainControlNetwork.view(level,incoming);
                var arrival=TrainControlNetwork.view(level,old);
                require(departure!=null && arrival!=null,"等待两端驾驶台回读");
                // Write both local light banks in the handover tick. Normal MU mirroring follows next tick.
                if(!same) TrainControlNetwork.automaticLights(arrival,-1);
                TrainControlNetwork.automaticLights(departure,1);
                TrainControlNetwork.assignTrainNumber(incoming,run.trainNumber,false);
                var previousController=run.controller;
                int previousDirection=run.automaticDirection;
                run.vehicle=target.id();
                run.controller=moduleId(incoming);
                run.automaticDirection=1;
                run.state="DWELL";
                if (!ops.completeAction(run.id,run.actionId(),run.step)) {
                    run.vehicle=origin.id();
                    run.controller=previousController;
                    run.automaticDirection=previousDirection;
                    throw new IllegalArgumentException("折返作业未完成");
                }
                run.entryPath=null;
            }
        }
    }
}
