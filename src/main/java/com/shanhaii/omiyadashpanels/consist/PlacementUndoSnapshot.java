package com.shanhaii.omiyadashpanels.consist;

import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Compare live server objects, including the equipment and bindings outside ordinary block states. */
record PlacementUndoSnapshot(Map<UUID, Body> bodies, Set<CouplingNetworkSavedData.Link> jumpers,
                             Map<UUID, CompoundTag> seats) {
    private record Device(BlockEntity instance, CompoundTag data) {}
    private record Body(Map<BlockPos, BlockState> blocks, Map<BlockPos, Device> devices,
                        Set<UUID> chain, Set<?> contraptions, CompoundTag metadata) {}

    // Instruments.create constructs Receiver for these workshop templates. Controls
    // use the same iw_* keys for switch and lever positions, which must be compared.
    private static final Set<String> RECEIVER_TYPES = Set.of(
            "reverser_addon:instrument_gauge", "reverser_addon:instrument_lamp",
            "reverser_addon:instrument_rotor", "reverser_addon:instrument_digital",
            "reverser_addon:instrument_display", "reverser_addon:instrument_compound");

    String difference(PlacementUndoSnapshot now) {
        if (!bodies.keySet().equals(now.bodies.keySet())) return "本次生成的刚体清单已变化";
        if (!jumpers.equals(now.jumpers)) return "重联线连接或长度已变化";
        if (!seats.equals(now.seats)) return "驾驶席绑定或仪表布局已变化";
        for (var entry : bodies.entrySet()) {
            var original = entry.getValue();
            var current = now.bodies.get(entry.getKey());
            if (!original.chain.equals(current.chain)) return "联挂成员已变化";
            if (!original.blocks.equals(current.blocks)) return "车辆方块结构已变化";
            if (!original.contraptions.equals(current.contraptions)) return "车上机械结构已变化";
            if (!original.metadata.equals(current.metadata)) return "刚体附加数据已变化";
            if (!original.devices.keySet().equals(current.devices.keySet())) return "车内设备数量或位置已变化";
            for (var device : original.devices.entrySet()) {
                var before = device.getValue();
                var after = current.devices.get(device.getKey());
                if (before.instance != after.instance) return "车内设备被替换 · " + before.data.getString("id");
                if (before.data.equals(after.data)) continue;
                if (initialTenderBinding(entry.getKey(), before.data, after.data)) continue;
                return "设备数据已变化 · " + before.data.getString("id")
                        + " / " + changedKey(before.data, after.data, 0);
            }
        }
        return null;
    }

    // SteamDrive.tender discovers the tender after the first coupled tick. Only
    // accept an empty -> unique in-chain socket transition, never a reassignment.
    private boolean initialTenderBinding(UUID engine, CompoundTag before, CompoundTag after) {
        if (!"dashpanels:wall_panel".equals(before.getString("id"))) return false;
        var original = before.getList("modules", Tag.TAG_COMPOUND);
        var current = after.getList("modules", Tag.TAG_COMPOUND);
        if (original.size() != current.size()) return false;
        CompoundTag expected = null;
        for (int i = 0; i < original.size(); i++) {
            var module = original.getCompound(i);
            if (!"reverser_addon:train_control".equals(module.getString("type"))
                    || !module.contains("steam", Tag.TAG_COMPOUND) || module.contains("steam_partner")
                    || !current.getCompound(i).hasUUID("steam_partner")) continue;
            var tender = uniqueTender(engine);
            if (tender == null) return false;
            if (expected == null) expected = before.copy();
            expected.getList("modules", Tag.TAG_COMPOUND).getCompound(i).putUUID("steam_partner", tender);
        }
        return after.equals(expected);
    }

    UUID uniqueTender(UUID engine) {
        UUID match = null;
        for (var id : bodies.get(engine).chain) {
            if (id.equals(engine)) continue;
            for (var device : bodies.get(id).devices.values()) {
                if (!"dashpanels:wall_panel".equals(device.data.getString("id"))) continue;
                for (Tag value : device.data.getList("modules", Tag.TAG_COMPOUND)) {
                    var socket = (CompoundTag) value;
                    String type = socket.getString("type");
                    if (!type.equals("reverser_addon:coupling_socket") && !type.equals("reverser_addon:dual_coupling_socket")) continue;
                    if (!socket.contains("steam_tender", Tag.TAG_COMPOUND)) continue;
                    if (match != null) return null;
                    match = id;
                }
            }
        }
        return match;
    }

    private static String changedKey(Tag before, Tag after, int depth) {
        if (depth >= 8) return "";
        if (before instanceof CompoundTag a && after instanceof CompoundTag b) {
            var keys = new TreeSet<>(a.getAllKeys());
            keys.addAll(b.getAllKeys());
            for (String key : keys) {
                if (!Objects.equals(a.get(key), b.get(key))) {
                    String nested = changedKey(a.get(key), b.get(key), depth + 1);
                    return nested.isEmpty() ? key : key + "/" + nested;
                }
            }
        } else if (before instanceof ListTag a && after instanceof ListTag b) {
            if (a.size() != b.size()) return "数量";
            for (int i = 0; i < a.size(); i++) {
                if (!a.get(i).equals(b.get(i))) {
                    String nested = changedKey(a.get(i), b.get(i), depth + 1);
                    return nested.isEmpty() ? Integer.toString(i + 1) : (i + 1) + "/" + nested;
                }
            }
        }
        return "";
    }

    boolean changed(UUID id, BlockPos pos, BlockState state) {
        var body = bodies.get(id);
        if (body == null) return false;
        var original = body.blocks().get(pos);
        return original == null ? !state.isAir() : original != state;
    }

    static PlacementUndoSnapshot read(ServerLevel level, Map<UUID, ServerSubLevel> placed) {
        var bodies = new HashMap<UUID, Body>();
        var ids = placed.keySet();
        for (var body : placed.values()) {
            var blocks = new HashMap<BlockPos, BlockState>();
            var devices = new HashMap<BlockPos, Device>();
            for (var holder : body.getPlot().getLoadedChunks()) {
                var chunk = holder.getChunk();
                var sections = chunk.getSections();
                int baseX = chunk.getPos().getMinBlockX();
                int baseZ = chunk.getPos().getMinBlockZ();
                for (int index = 0; index < sections.length; index++) {
                    var section = sections[index];
                    if (section.hasOnlyAir()) continue;
                    int baseY = chunk.getSectionYFromSectionIndex(index) * 16;
                    for (int i = 0; i < 4096; i++) {
                        int x = i & 15, z = (i >> 4) & 15, y = i >> 8;
                        var state = section.getBlockState(x, y, z);
                        if (state.isAir()) continue;
                        var pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                        blocks.put(pos, state);
                        if (state.hasBlockEntity() && !chunk.getBlockEntities().containsKey(pos)) {
                            throw new IllegalStateException("车内方块实体尚未完整加载 " + pos);
                        }
                    }
                }
                for (var be : chunk.getBlockEntities().values()) {
                    if (be.isRemoved() || !blocks.containsKey(be.getBlockPos())) {
                        throw new IllegalStateException("车内设备与结构不一致 " + be.getBlockPos());
                    }
                    if (be instanceof PneumaticEndpointBlockEntity endpoint) {
                        for (var link : endpoint.getLinks()) {
                            if (!ids.contains(link.subLevelId())) throw new IllegalStateException("风管已连接外部设备");
                        }
                    }
                    devices.put(be.getBlockPos().immutable(), new Device(be, equipment(level, be)));
                }
            }
            if (blocks.isEmpty()) throw new IllegalStateException("车辆结构未加载");
            var chain = new HashSet<UUID>();
            for (var connected : SubLevelHelper.getConnectedChain(body)) {
                if (placed.get(connected.getUniqueId()) != connected) throw new IllegalStateException("已与其他车辆联挂");
                chain.add(connected.getUniqueId());
            }
            CompoundTag data = body.getUserDataTag();
            bodies.put(body.getUniqueId(), new Body(blocks, devices, chain,
                    Set.copyOf(body.getPlot().getContraptions()), data == null ? new CompoundTag() : data.copy()));
        }
        var jumpers = new HashSet<CouplingNetworkSavedData.Link>();
        for (var link : CouplingNetworkSavedData.links(level)) {
            boolean a = ids.contains(link.first().subLevelId());
            boolean b = ids.contains(link.second().subLevelId());
            if (a != b) throw new IllegalStateException("重联线已连接其他车辆");
            if (a) jumpers.add(link);
        }
        var seats = new HashMap<UUID, CompoundTag>();
        var cabs = CabBindings.get(level).save(new CompoundTag(), level.registryAccess());
        for (var item : cabs.getList("cabs", Tag.TAG_COMPOUND)) {
            CompoundTag cab = (CompoundTag) item;
            if (cab.hasUUID("body") && ids.contains(cab.getUUID("body"))) seats.put(cab.getUUID("id"), cab.copy());
        }
        return new PlacementUndoSnapshot(bodies, jumpers, seats);
    }

    private static CompoundTag equipment(ServerLevel level, BlockEntity be) {
        var tag = be.saveWithFullMetadata(level.registryAccess()).copy();
        // AirBrakeBlockEntity.saveAir persists pressure and audio as the train charges
        // while parked. Keep its calibration, isolating cocks, hoses and endpoint IDs.
        if (be instanceof AirBrakeBlockEntity) {
            for (String key : List.of("mr", "bp", "bc", "auxiliary", "independent", "mu_mode",
                    "compressor_running", "pneumatic_audio_state", "mv_apply_audio_active")) {
                tag.remove(key);
            }
        }
        // These animation and track-sampling fields continue to tick on parked SS43 stock.
        switch (tag.getString("id")) {
            case "simurail:physics_bogey" -> {
                tag.remove("pivot_offset");
                tag.remove("pivot_rot");
                tag.remove("visual_speed");
                // SteamWheel advances both visual phases even during suspension settling.
                tag.remove("OmiyaDriverPhase");
                tag.remove("OmiyaRollingPhase");
                for (String axle : List.of("axle_front", "axle_back")) {
                    var segment = tag.getCompound(axle).getCompound("segment");
                    segment.getCompound("start").remove("Pos");
                    segment.getCompound("end").remove("Pos");
                }
            }
            case "electroenergetics:pantograph" -> {
                // CEE interpolates these frames towards TargetExtensionState.
                tag.remove("ExtensionState");
                tag.remove("PrevExtensionState");
            }
            case "dashpanels:wall_panel" -> {
                for (Tag value : tag.getList("modules", Tag.TAG_COMPOUND)) {
                    var module = (CompoundTag) value;
                    module.remove("render_angle");
                    module.remove("last_render_angle");
                    if ("reverser_addon:train_control".equals(module.getString("type"))) {
                        // Idle boiler heat loss, combustion and auxiliary steam use.
                        var steam = module.getCompound("steam");
                        for (String key : List.of("pressure_kpa", "water_level", "fire_kg", "mass_kg", "energy_kj"))
                            steam.remove(key);
                    }
                    if (RECEIVER_TYPES.contains(module.getString("type"))) {
                        // InstrumentState.save writes up to 16 live inputs. Preserve
                        // the channel count, instrument_spec and all wiring/config.
                        for (int channel = 0; channel < 16; channel++) {
                            String key = "iw_" + channel;
                            if (module.contains(key, Tag.TAG_DOUBLE)) module.putDouble(key, 0);
                        }
                    }
                    var readings = module.getCompound("shanhaii_float_readings");
                    for (String key : readings.getAllKeys()) readings.getCompound(key).remove("value");
                }
            }
            case "armourers_workshop:skinnable" -> {
                tag.getCompound("OmiyaDoorMotion").remove("At");
                tag.getCompound("OmiyaAssemblyMounts").remove("BrakeChecked");
            }
            case "railbrakes:l_air_mv" -> tag.remove("previous_multi_valve_signal");
            case "railbrakes:air_control" -> tag.remove("input_signal");
        }
        return tag;
    }
}
