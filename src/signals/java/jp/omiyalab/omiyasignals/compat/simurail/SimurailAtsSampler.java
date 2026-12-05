package jp.omiyalab.omiyasignals.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

public final class SimurailAtsSampler implements PhysicalSignalBridge.Sampler {
    @Override public String trainId(ServerLevel level,BlockPos pos){
        var body=Sable.HELPER.getContaining(level,pos);
        if(body==null)return null;
        var responder=SimurailResponderLookup.find(body);
        if(responder==null)return null;
        var consist=SimurailConsist.of(body,responder);
        return consist.identity()==null?null:consist.id();
    }
    @Override
    public String unavailable(ServerLevel level,BlockPos pos){
        var body=Sable.HELPER.getContaining(level,pos);
        if(body==null)return "总控所在位置没有 Sable 车辆物理体";
        var responder=SimurailResponderLookup.find(body);
        if(responder==null)return "本车未识别到 ATS 应答器或可用的总控身份";
        if(SimurailConsist.of(body,responder).identity()==null)return "编组未能确定用于信号定位的车头应答器";
        return "已识别本车，但应答器和转向架均未返回有效轨段及方向";
    }
    @Override
    public PhysicalSignalSample sample(ServerLevel level, BlockPos pos) {
        SubLevel controllerBody = Sable.HELPER.getContaining(level, pos);
        if (controllerBody == null) return null;
        AtsResponderBlockEntity responder = SimurailResponderLookup.find(controllerBody);
        if (responder == null) return null;

        // The ATS-S responder is the authoritative train position.  This path
        // also works while bogey groups are temporarily unavailable during a
        // Sable/SimuRail body rebuild.
        SimurailConsist.Snapshot consist = SimurailConsist.of(controllerBody, responder);
        if (consist.identity() == null) return null;
        SimurailResponderTrackLookup.Sample responderSample =
            SimurailResponderTrackLookup.locate(Sable.HELPER.getContaining(consist.identity()), consist.identity().getBlockPos());
        if (responderSample != null) {
            return new PhysicalSignalSample(consist.id(),
                level.dimension().location().toString(), responderSample.edgeId(),
                responderSample.headingNodeId(), responderSample.speed(), RailIds.fraction(responderSample.edge(), responderSample.position()));
        }

        // Keep a conservative fallback for a freshly loaded graph whose
        // responder is between sampled edge points.  It only supplies a
        // signal sample; the WebUI identity still comes from the responder.
        controllerBody = Sable.HELPER.getContaining(consist.identity());
        pos = consist.identity().getBlockPos();
        PhysicsBogeyBlockEntity nearest = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        try {
            if (controllerBody.getPlot() != null) {
                for (var actor : controllerBody.getPlot().getBlockEntityActors()) {
                    if (!(actor instanceof PhysicsBogeyBlockEntity bogey)
                        || bogey.isRemoved() || bogey.getLevel() != level) {
                        continue;
                    }
                    double distance = bogey.getBlockPos().distSqr(pos);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        nearest = bogey;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // The physical plot can disappear between the responder lookup
            // and this conservative fallback.
        }
        if (nearest == null) return null;
        PhysicsBogeyGroup group = nearest.getGroup();
        if (group == null || group.bogeys.isEmpty()) return null;
        TrackGraph graph = group.getTrackGraph();
        double speed = group.getFirst().visualSpeed * (group.isFirstReversed() ? -1 : 1);
        TravellingPoint point = speed < 0 ? group.getTrailingPoint() : group.getLeadingPoint();
        if (graph == null || point == null || point.edge == null || point.node1 == null || point.node2 == null) return null;
        String id = consist.id();
        return new PhysicalSignalSample(id, point.node1.getLocation().getDimension().location().toString(),
            RailIds.edge(point.edge), RailIds.node(speed < 0 ? point.node1 : point.node2), speed, RailIds.fraction(point.edge, point.position));
    }

}
