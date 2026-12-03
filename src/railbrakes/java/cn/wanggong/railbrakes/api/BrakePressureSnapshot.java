package cn.wanggong.railbrakes.api;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Server-thread snapshot. Consumers never query storage coordinates again or add IBC to BC. */
public record BrakePressureSnapshot(String blockId, BlockPos position, Role role,
        Map<String, RailDataSample> channels, String problem) {
    public enum Role {
        LOCOMOTIVE("机车主机"), STEPPED_LOCOMOTIVE("挡位自阀主机"),
        SINGLE_VALVE("小型单阀主机"), CAR("车厢制动设备");
        private final String label;
        Role(String label) { this.label = label; }
        public String label() { return label; }
        public boolean master() { return this != CAR; }
    }
    public BrakePressureSnapshot {
        position = position.immutable();
        channels = Collections.unmodifiableMap(new LinkedHashMap<>(channels));
    }
    public boolean valid() { return problem.isEmpty(); }
    public double value(String channel) { var sample = channels.get(channel); return sample == null ? 0 : sample.value(); }

    public static BrakePressureSnapshot read(AirBrakeBlockEntity node) {
        Role role = !node.isLocomotive() ? Role.CAR : node.isSingleValveOnly() ? Role.SINGLE_VALVE
                : node.isSteppedAutomatic() ? Role.STEPPED_LOCOMOTIVE : Role.LOCOMOTIVE;
        Map<String, RailDataSample> readings = new LinkedHashMap<>();
        String problem = node.isRemoved() || node.getLevel() == null ? "设备未加载" : "";
        if (problem.isEmpty()) {
            for (String channel : node.railData$sourceChannels(node.getLevel(), node.getBlockPos())) {
                // Raw getters retain invalid values for diagnostics; the legacy source API sanitizes NaN to zero.
                double value = switch (channel) {
                    case "MR" -> node.getMrPressure();
                    case "BP" -> node.getBpPressure();
                    case "BC" -> node.getBcPressure();
                    case "IBC" -> node.getIndependentPressure();
                    case "AUX" -> node.getAuxiliaryPressure();
                    default -> Double.NaN;
                };
                double maximum = node.railData$getMaximum(node.getLevel(), node.getBlockPos(), channel);
                String unit = node.railData$getUnit(node.getLevel(), node.getBlockPos(), channel);
                if (!Double.isFinite(value) || value < 0 || !Double.isFinite(maximum) || maximum <= 0
                        || value > maximum || !"kPa".equals(unit)) {
                    if (problem.isEmpty()) problem = channel + " 压力数据无效";
                } else readings.put(channel, new RailDataSample(channel, value, unit, maximum));
            }
            if (problem.isEmpty() && !readings.containsKey("BC")) problem = "缺少 BC 通道";
            if (problem.isEmpty() && role != Role.SINGLE_VALVE && !readings.containsKey("BP")) problem = "缺少 BP 通道";
        }
        return new BrakePressureSnapshot(BuiltInRegistries.BLOCK.getKey(node.getBlockState().getBlock()).toString(),
                node.getBlockPos(), role, readings, problem);
    }
}
