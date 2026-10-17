package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Persistent source-to-module links for continuous values. */
public final class TelemetryNetworkSavedData extends SavedData {
    private static final String DATA_NAME = "shanhaii_omiya_telemetry";
    private static final String LINKS = "links";
    private static final Map<ServerLevel, Set<Long>> PENDING_ASSEMBLY_POSITIONS = new WeakHashMap<>();
    private final List<Link> links = new ArrayList<>();

    private TelemetryNetworkSavedData() {
    }

    public static Factory<TelemetryNetworkSavedData> factory() {
        return new Factory<>(TelemetryNetworkSavedData::new, TelemetryNetworkSavedData::load);
    }

    public static TelemetryNetworkSavedData get(ServerLevel level) {
        ServerLevel storageLevel = level.getServer().overworld();
        return storageLevel.getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static void connect(ServerLevel panelLevel, ResourceLocation sourceType, ServerLevel sourceLevel,
                               BlockPos sourcePos, BlockPos panelPos, String moduleName) {
        TelemetryNetworkSavedData data = get(panelLevel);
        String sourceDimension = sourceLevel.dimension().location().toString();
        String panelDimension = panelLevel.dimension().location().toString();
        data.links.removeIf(link -> link.panelDimension.equals(panelDimension)
                && link.panelPos.equals(panelPos) && link.moduleName.equals(moduleName));
        data.links.add(new Link(sourceDimension, sourcePos.immutable(), sourceType,
                panelDimension, panelPos.immutable(), moduleName));
        data.setDirty();
    }

    public static void remove(ServerLevel level, BlockPos pos) {
        TelemetryNetworkSavedData data = get(level);
        if (data.links.removeIf(link -> (link.sourceDimension.equals(level.dimension().location().toString())
                && link.sourcePos.equals(pos)) || (link.panelDimension.equals(level.dimension().location().toString())
                && link.panelPos.equals(pos)))) {
            data.setDirty();
        }
    }

    public static void tick(ServerLevel tickingLevel) {
        TelemetryNetworkSavedData data = get(tickingLevel);
        MinecraftServer server = tickingLevel.getServer();
        boolean changed = false;

        for (Iterator<Link> iterator = data.links.iterator(); iterator.hasNext();) {
            Link link = iterator.next();
            ServerLevel panelLevel = findLevel(server, link.panelDimension);
            if (panelLevel != tickingLevel) {
                continue;
            }

            BlockEntity panelEntity = SableDashpanelsAccess.findBlockEntity(panelLevel, link.panelPos);
            if (!(panelEntity instanceof AbstractPanelBlockEntity panel)) {
                iterator.remove();
                changed = true;
                continue;
            }
            Module module = panel.getModule(link.moduleName);
            if (!(module instanceof InstrumentReceiver receiver)) {
                iterator.remove();
                changed = true;
                continue;
            }

            ServerLevel sourceLevel = findLevel(server, link.sourceDimension);
            InstrumentDataSource source = InstrumentDataSources.get(link.sourceType).orElse(null);
            InstrumentDataSource.InstrumentReading reading = sourceLevel == null || source == null
                    ? InstrumentDataSource.InstrumentReading.unavailable("")
                    : source.read(sourceLevel, new InstrumentDataSource.InstrumentDataTarget(
                    link.sourceType, link.sourcePos));
            if (receiver.receiveInstrumentReading(reading) && panelLevel.getGameTime() % 2L == 0L) {
                panel.networkUpdate(panel.getOrCreate());
            }
        }

        if (changed) {
            data.setDirty();
        }
    }

    /** Prevents Sable's intermediate block-break events from deleting a link before remapping. */
    public static void markPendingAssembly(ServerLevel level, Iterable<BlockPos> positions) {
        Set<Long> pending = PENDING_ASSEMBLY_POSITIONS.computeIfAbsent(level, ignored -> new HashSet<>());
        for (BlockPos position : positions) {
            pending.add(position.asLong());
        }
    }

    public static boolean isPendingAssembly(Level level, BlockPos position) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return false;
        }
        Set<Long> pending = PENDING_ASSEMBLY_POSITIONS.get(serverLevel);
        return pending != null && pending.contains(position.asLong());
    }

    /** Called after Sable has moved a group of blocks. */
    public static void remapMovedBlock(ServerLevel originLevel, ServerLevel resultingLevel,
                                       BlockPos oldPos, SubLevelAssemblyHelper.AssemblyTransform transform) {
        TelemetryNetworkSavedData data = get(originLevel);
        clearPending(originLevel, oldPos);
        String originDimension = originLevel.dimension().location().toString();
        String resultingDimension = resultingLevel.dimension().location().toString();
        boolean changed = false;
        for (int i = 0; i < data.links.size(); i++) {
            Link link = data.links.get(i);
            String sourceDimension = link.sourceDimension;
            String panelDimension = link.panelDimension;
            BlockPos sourcePos = link.sourcePos;
            BlockPos panelPos = link.panelPos;
            boolean linkChanged = false;
            if (originDimension.equals(sourceDimension) && sourcePos.equals(oldPos)) {
                sourcePos = transform.apply(oldPos);
                sourceDimension = resultingDimension;
                linkChanged = true;
            }
            if (originDimension.equals(panelDimension) && panelPos.equals(oldPos)) {
                panelPos = transform.apply(oldPos);
                panelDimension = resultingDimension;
                linkChanged = true;
            }
            if (linkChanged) {
                data.links.set(i, new Link(sourceDimension, sourcePos, link.sourceType,
                        panelDimension, panelPos, link.moduleName));
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
        }
    }

    private static void clearPending(ServerLevel level, BlockPos position) {
        Set<Long> pending = PENDING_ASSEMBLY_POSITIONS.get(level);
        if (pending == null) {
            return;
        }
        pending.remove(position.asLong());
        if (pending.isEmpty()) {
            PENDING_ASSEMBLY_POSITIONS.remove(level);
        }
    }

    private static ServerLevel findLevel(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension)) {
                return level;
            }
        }
        return null;
    }

    private static TelemetryNetworkSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TelemetryNetworkSavedData data = new TelemetryNetworkSavedData();
        ListTag list = tag.getList(LINKS, Tag.TAG_COMPOUND);
        for (Tag element : list) {
            CompoundTag entry = (CompoundTag) element;
            if (!entry.contains("source_type") || !entry.contains("source_pos")
                    || !entry.contains("panel_pos")) {
                continue;
            }
            data.links.add(new Link(
                    entry.getString("source_dimension"),
                    BlockPos.of(entry.getLong("source_pos")),
                    ResourceLocation.parse(entry.getString("source_type")),
                    entry.getString("panel_dimension"),
                    BlockPos.of(entry.getLong("panel_pos")),
                    entry.getString("module")
            ));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Link link : links) {
            CompoundTag entry = new CompoundTag();
            entry.putString("source_dimension", link.sourceDimension);
            entry.putLong("source_pos", link.sourcePos.asLong());
            entry.putString("source_type", link.sourceType.toString());
            entry.putString("panel_dimension", link.panelDimension);
            entry.putLong("panel_pos", link.panelPos.asLong());
            entry.putString("module", link.moduleName);
            list.add(entry);
        }
        tag.put(LINKS, list);
        return tag;
    }

    private record Link(String sourceDimension, BlockPos sourcePos, ResourceLocation sourceType,
                        String panelDimension, BlockPos panelPos, String moduleName) {
    }
}
