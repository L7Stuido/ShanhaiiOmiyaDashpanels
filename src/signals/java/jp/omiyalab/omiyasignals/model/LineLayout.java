package jp.omiyalab.omiyasignals.model;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Offsets in unzoomed overview coordinates, relative to the automatic layout. */
public record LineLayout(int revision, Map<UUID, Offset> stations, Map<UUID, Integer> sections) {
    public static final LineLayout EMPTY = new LineLayout(0, Map.of(), Map.of());

    public LineLayout {
        if (revision < 0) throw new IllegalArgumentException("无效的布局版本");
        stations = Map.copyOf(stations);
        sections = Map.copyOf(sections);
        sections.values().forEach(LineLayout::checkCoordinate);
    }

    public record Offset(int x, int y) {
        public Offset {
            checkCoordinate(x);
            checkCoordinate(y);
        }
    }

    private static void checkCoordinate(int value) {
        if (Math.abs((long)value) > 1_000_000) throw new IllegalArgumentException("坐标超出范围");
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var stationTag = new CompoundTag();
        var sectionTag = new CompoundTag();
        stations.forEach((id, offset) -> stationTag.putIntArray(id.toString(), new int[]{offset.x(), offset.y()}));
        sections.forEach((id, y) -> sectionTag.putInt(id.toString(), y));
        tag.putInt("Revision", revision);
        tag.put("Stations", stationTag);
        tag.put("Sections", sectionTag);
        return tag;
    }

    public static LineLayout load(CompoundTag tag) {
        var stations = new HashMap<UUID, Offset>();
        var sections = new HashMap<UUID, Integer>();
        var stationTag = tag.getCompound("Stations");
        var sectionTag = tag.getCompound("Sections");
        for (String id : stationTag.getAllKeys()) {
            int[] coordinates = stationTag.getIntArray(id);
            if (coordinates.length == 2) stations.put(UUID.fromString(id), new Offset(coordinates[0], coordinates[1]));
        }
        for (String id : sectionTag.getAllKeys()) sections.put(UUID.fromString(id), sectionTag.getInt(id));
        return new LineLayout(tag.getInt("Revision"), stations, sections);
    }
}
