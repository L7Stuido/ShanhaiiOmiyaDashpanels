package com.shanhaii.omiyadashpanels.operations;

import cn.wanggong.railbrakes.api.BrakePressureSnapshot;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.compat.BlueprintReadiness;
import com.google.gson.JsonObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Cold departure uses the complete placement manifest, including unpowered cars without MU. */
final class DepartureAir {
    private DepartureAir() {}

    static List<UUID> bodies(JsonObject reply, int lead, UUID vehicle) {
        var ids = new ArrayList<UUID>();
        if (reply.has("bodies")) {
            for (var id : reply.getAsJsonArray("bodies")) ids.add(UUID.fromString(id.getAsString()));
        }
        if (reply.has("spec") && reply.getAsJsonObject("spec").has("cars")
                && reply.getAsJsonObject("spec").getAsJsonArray("cars").size() != ids.size())
            throw new IllegalArgumentException("放车清单与实际车体数量不符");
        if (lead < 0 || lead >= ids.size() || !vehicle.equals(ids.get(lead)) || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("放车清单缺失、车体重复或本务车位不符");
        return List.copyOf(ids);
    }

    static boolean released(double bp, double bc) {
        return Double.isFinite(bp) && bp >= 450 && bc >= 0 && bc <= 30;
    }

    static String waiting(ServerLevel level, RailwayOperations.Run run) {
        return waiting(level, run.placementBodies, run.vehicle);
    }

    static String waiting(ServerLevel level, List<UUID> cars, UUID lead) {
        if (cars == null || !cars.contains(lead)) return "缺少整列车位与本务映射";
        var container = SubLevelContainer.getContainer(level);
        String waiting = "";
        for (int i = 0; i < cars.size(); i++) {
            var id = cars.get(i);
            String label = (i + 1) + " 车 · ";
            if (container == null || !(container.getSubLevel(id) instanceof ServerSubLevel body))
                return label + "车体未加载，缺少 BP / BC 反馈";
            String pending = BlueprintReadiness.pending(id);
            if (!pending.isEmpty()) return label + pending;
            double bp = Double.POSITIVE_INFINITY, bc = 0;
            int masters = 0;
            for (var chunk : body.getPlot().getLoadedChunks()) {
                for (var be : chunk.getChunk().getBlockEntities().values()) {
                    if (!(be instanceof AirBrakeBlockEntity air) || air.isRemoved()) continue;
                    var sample = BrakePressureSnapshot.read(air);
                    if (!sample.valid()) return label + sample.problem();
                    if (air.isEmergency()) return label + "紧急制动尚未解除";
                    if (sample.role().master()) masters++;
                    if (sample.channels().containsKey("BP")) bp = Math.min(bp, sample.value("BP"));
                    bc = Math.max(bc, sample.value("BC"));
                }
            }
            if (!Double.isFinite(bp)) return label + "缺少有效 BP / BC 反馈";
            if (id.equals(lead) && masters != 1) return label + "本务制动主机缺失或不唯一";
            if (waiting.isEmpty() && !released(bp, bc))
                waiting = label + "BP " + (int) bp + " / BC " + (int) Math.ceil(bc)
                        + " kPa，等待全列 BP ≥ 450 且 BC ≤ 30 kPa";
        }
        return waiting;
    }
}
