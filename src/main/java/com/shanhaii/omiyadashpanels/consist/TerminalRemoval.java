package com.shanhaii.omiyadashpanels.consist;

import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** Retire a completed server placement. The run and the independent job journal must agree. */
final class TerminalRemoval {
    private TerminalRemoval() {}

    private static List<UUID> ids(JsonObject job,String key) {
        var result=new ArrayList<UUID>();
        for(var value:job.getAsJsonArray(key)) result.add(UUID.fromString(value.getAsString()));
        return result;
    }

    static boolean matches(Run run,JsonObject job) {
        if (job==null || run.instance==null || run.completedController==null || run.placementJob==null
                || !run.placementJob.startsWith("timetable:"+run.service+":") || run.placementParts==null
                || run.placementBodies==null || run.placementBodies.isEmpty()) return false;
        var cars=run.placementBodies;
        var parts=run.placementParts;
        var spec=job.getAsJsonObject("spec");
        return run.placementJob.equals(job.get("job").getAsString())
                && run.placementJob.equals(spec.get("job").getAsString())
                && run.placement.catalogId().equals(spec.get("id").getAsString())
                && run.placement.dimension().equals(run.dimension)
                && run.dimension.equals(job.get("dimension").getAsString())
                && run.instance.toString().equals(job.get("instance").getAsString())
                && cars.size()==spec.getAsJsonArray("cars").size() && cars.contains(run.vehicle)
                && new HashSet<>(cars).size()==cars.size() && cars.equals(ids(job,"bodies"))
                && parts.size()<=256 && new HashSet<>(parts).size()==parts.size()
                && parts.containsAll(cars) && parts.equals(ids(job,"placed"));
    }

    static String retire(ServerLevel level,ConsistLibrary library,Run run) throws Exception {
        if (!"COMPLETE".equals(run.state) || !"PENDING".equals(run.removalState)
                || run.placement==null || !run.placement.generates() || !run.placement.removeOnComplete()
                || run.successor!=null || run.controller!=null || run.previousRun!=null
                || run.placementJob==null) return "班次已移交或来源无效";
        if (RemoteFleet.owns(level,run.id)) return "等待远端列车恢复实车";
        var job=library.job(run.placementJob);
        if (!matches(run,job)) return "放车作业、实例或车体清单不一致";
        var state=job.get("state").getAsString();
        if (!state.equals("ready") && !run.id.toString().equals(ConsistControls.string(job,"retiringRun","")))
            return "作业已由其他运行处理";
        var container=SubLevelContainer.getContainer(level);
        if (container==null) return "等待物理世界加载";
        var parts=new LinkedHashMap<UUID,ServerSubLevel>();
        for (UUID id:run.placementParts) {
            var part=container.getSubLevel(id);
            if (part instanceof ServerSubLevel body && !body.isRemoved()) parts.put(id,body);
        }
        var spec=job.getAsJsonObject("spec");
        if ("removed".equals(state) && parts.isEmpty()) return null;
        if (!Set.of("ready","retiring","removed").contains(state)) return "放车作业尚未就绪";
        var ledger=ConsistControls.Ledger.get(level);
        var saved=ledger.jobs.getCompound(run.placementJob);
        if (!run.placementBodies.toString().equals(saved.getString("bodies"))
                || !spec.equals(JsonParser.parseString(saved.getString("spec"))))
            return "车辆初始化记录与作业清单不符";
        if (parts.size()!=run.placementParts.size()) {
            if (!parts.isEmpty() || !"retiring".equals(state) || !job.has("removedAll"))
                return "等待原车体完整加载，缺失或已被拆解";
        } else {
            String problem=verify(level,run,parts);
            if (problem!=null) return problem;
            job.addProperty("retiringRun",run.id.toString());
            job.addProperty("state","retiring");
            job.remove("removedAll");
            library.saveJob(run.placementJob,job);
            ledger.watch(level,run.placementBodies);
            for (var body:new ArrayList<>(parts.values()).reversed())
                if (!body.isRemoved()) container.removeSubLevel(body,SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
            for (UUID id:parts.keySet()) {
                var live=container.getSubLevel(id);
                if (live!=null && !live.isRemoved()) return "车体移除未完成，请核对现场";
            }
            job.addProperty("removedAll",true);
            library.saveJob(run.placementJob,job);
        }
        ConsistService.release(level,run.placementBodies,spec);
        var snapshots=OmiyaEvents.snapshotsFor(level.getServer());
        if (snapshots!=null) {
            var data=DispatchSavedData.get(level.getServer());
            snapshots.updateSignals(level.getServer(),data);
            jp.omiyalab.omiyasignals.rail.StationRouteService.releaseRetired(data,run.id,snapshots.physicalTrains());
            snapshots.rebuildState(level.getServer(),data);
        }
        job.addProperty("state","removed");
        job.addProperty("message","终到已移除");
        library.saveJob(run.placementJob,job);
        return null;
    }

    private static String verify(ServerLevel level,Run run,Map<UUID,ServerSubLevel> parts) {
        boolean found=false;
        for (var body:parts.values()) {
            if (!body.latestLinearVelocity.isFinite() || !body.latestAngularVelocity.isFinite()
                    || body.latestLinearVelocity.length()>.01 || body.latestAngularVelocity.length()>.005)
                return "等待全列实际停稳";
            if (PlacementWorld.occupied(level,body)) return "车内或车旁有玩家、生物或乘客，请清空后重试";
            for (var other:SubLevelHelper.getConnectedChain(body))
                if (parts.get(other.getUniqueId())!=other) return "存在外部物理联挂";
            for (var holder:body.getPlot().getLoadedChunks()) {
                for (var be:holder.getChunk().getBlockEntities().values()) {
                    if (be instanceof AutomaticCouplerBlockEntity coupler && coupler.hasCouplerPartner()
                            && !parts.containsKey(coupler.getCouplerPartnerSubLevelID())) return "车钩连接了外部车辆";
                    if (be instanceof PneumaticEndpointBlockEntity air)
                        for (var link:air.getLinks())
                            if (!parts.containsKey(link.subLevelId())) return "风管连接了外部车辆";
                }
            }
            var car=new ConsistControls.Car(body,"终到车辆",false);
            for (TrainControlModule desk:car.desks()) {
                boolean expected=run.vehicle.equals(car.id()) && run.completedController.equals(ConsistControls.moduleId(desk));
                found|=expected;
                if (!desk.currentDriver().isBlank() || desk.status()==TrainControlModule.CONFLICT
                        || desk.isTransmitter() && (!expected || !desk.driverReleased && !desk.automatic()))
                    return "驾驶席已被接管或存在其他主发";
                if (desk.isTransmitter() && desk.automatic()!=run.placement.mode().equals("auto"))
                    return "驾驶模式已切换，请核对接管状态";
            }
        }
        if (!found) return "终到本务总控与原车体不符";
        for (var link:CouplingNetworkSavedData.links(level)) {
            if (parts.containsKey(link.first().subLevelId())!=parts.containsKey(link.second().subLevelId()))
                return "重联线连接了外部车辆";
        }
        return null;
    }
}
