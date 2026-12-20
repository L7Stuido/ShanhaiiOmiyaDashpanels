package jp.omiyalab.omiyasignals.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import jp.omiyalab.omiyasignals.model.DispatchLogEntry;
import jp.omiyalab.omiyasignals.model.RailLine;
import jp.omiyalab.omiyasignals.model.PassengerSigns;
import jp.omiyalab.omiyasignals.model.LineLayout;
import jp.omiyalab.omiyasignals.model.SignalSection;
import jp.omiyalab.omiyasignals.model.StationApproach;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.model.StationZone;
import jp.omiyalab.omiyasignals.model.TimetableEntry;
import jp.omiyalab.omiyasignals.model.ZonePoint;
import jp.omiyalab.omiyasignals.rail.RouteInterlock;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

public class DispatchSavedData extends SavedData {
    private static final String DATA_NAME = "omiyasignals_dispatch";
    private static final int MAX_LOGS = 400;
    private transient MinecraftServer server;

    private final Set<UUID> closedSections = new LinkedHashSet<>();
    private final Map<String, String> switchRoutes = new LinkedHashMap<>();
    private final Map<String, String> trainGroups = new LinkedHashMap<>();
    private final Map<UUID, StationZone> stations = new LinkedHashMap<>();
    private final Map<UUID, ActiveStationRoute> activeStationRoutes = new LinkedHashMap<>();
    private final Set<UUID> routesNeedingGeometry = new LinkedHashSet<>();
    private final Map<UUID, RailLine> lines = new LinkedHashMap<>();
    private final Map<UUID, SignalSection> signalSections = new LinkedHashMap<>();
    private final Map<UUID, EmergencyStop> emergencyStops = new LinkedHashMap<>();
    private final Map<UUID, TimetableEntry> timetable = new LinkedHashMap<>();
    private final Deque<DispatchLogEntry> logs = new ArrayDeque<>();
    private Set<UUID> emergencyGroups = Set.of();

    public record EmergencyStop(UUID id, String dimension, double x, double y, double z, double radius, boolean active, long changedTick) {}

    public static Factory<DispatchSavedData> factory() {
        return new Factory<>(DispatchSavedData::new, DispatchSavedData::load);
    }

    public static DispatchSavedData get(MinecraftServer server) {
        var data=server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
        data.server=server;
        return data;
    }

    /** Check the live placement reservation on the simulation thread, never a WebUI snapshot. */
    public boolean placementBlocks(String dimension, Collection<String> edges) {
        if (edges.isEmpty()) return false;
        if (server==null) throw new IllegalStateException("调度数据未关联服务器");
        for (var level:server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension))
                return com.shanhaii.omiyadashpanels.consist.PlacementGuard.blocksEdges(level,edges);
        }
        throw new IllegalArgumentException("无法核对放车预留，维度未加载 "+dimension);
    }

    public boolean isSectionClosed(UUID id) {
        return closedSections.contains(id);
    }

    public Set<UUID> closedSections() {
        return Set.copyOf(closedSections);
    }

    public void setSectionClosed(UUID id, boolean closed) {
        boolean changed = closed ? closedSections.add(id) : closedSections.remove(id);
        if (changed) {
            setDirty();
        }
    }

    public Map<String, String> switchRoutes() {
        return Map.copyOf(switchRoutes);
    }

    public String getSwitchRoute(String nodeId) {
        return switchRoutes.get(nodeId);
    }

    public void setSwitchRoute(String nodeId, String routeId) {
        String previous = routeId == null ? switchRoutes.remove(nodeId) : switchRoutes.put(nodeId, routeId);
        if (routeId == null ? previous != null : !routeId.equals(previous)) {
            setDirty();
        }
    }

    public int resetUnlockedSwitchRoutes() {
        return resetUnlockedSwitchRoutes(node -> false);
    }

    public int resetUnlockedSwitchRoutes(java.util.function.Predicate<String> placementLocked) {
        Set<String> lockedNodes = activeStationRoutes.values().stream()
            .flatMap(route -> route.switches().keySet().stream())
            .collect(java.util.stream.Collectors.toSet());
        int previousCount = switchRoutes.size();
        switchRoutes.keySet().removeIf(node -> !lockedNodes.contains(node) && !placementLocked.test(node));
        int resetCount = previousCount - switchRoutes.size();
        if (resetCount > 0) setDirty();
        return resetCount;
    }

    public String getTrainGroup(String trainId) {
        return trainGroups.getOrDefault(trainId, "");
    }

    public void setTrainGroup(String trainId, String group) {
        String normalized = group == null ? "" : group.trim();
        String previous = normalized.isEmpty() ? trainGroups.remove(trainId) : trainGroups.put(trainId, normalized);
        if (normalized.isEmpty() ? previous != null : !normalized.equals(previous)) {
            setDirty();
        }
    }

    public Collection<StationZone> stations() {
        return List.copyOf(stations.values());
    }

    public StationZone getStation(UUID id) {
        return stations.get(id);
    }

    public Map<UUID, ActiveStationRoute> activeStationRoutes() {
        return Map.copyOf(activeStationRoutes);
    }

    public ActiveStationRoute getActiveRoute(UUID routeId) {
        return activeStationRoutes.get(routeId);
    }

    public List<ActiveStationRoute> routesForStation(UUID stationId) {
        return activeStationRoutes.values().stream().filter(route -> route.stationId().equals(stationId)).toList();
    }

    public boolean hasLegacyRoutes() {
        return !routesNeedingGeometry.isEmpty();
    }

    public Set<UUID> routesNeedingGeometry() {
        return Set.copyOf(routesNeedingGeometry);
    }

    public void completeGeometryMigration(ActiveStationRoute route, Set<String> crossings) {
        if (!routesNeedingGeometry.remove(route.id())) return;
        replaceStationRoute(new ActiveStationRoute(route.id(), route.stationId(), route.approachId(),
                route.trackId(), route.source(), route.phase(), route.switches(), route.pathEdgeIds(),
                route.pathSections(), Set.of(), Set.of(), route.changedTick(), route.releaseAtTick(),
                route.occupyingTrainId(), crossings,route.couplingTarget(),route.headings(),route.origin(),route.terminal(),route.movement()));
    }

    public boolean isCrossingLocked(String edgeId) {
        return activeStationRoutes.values().stream().anyMatch(r -> r.crossingEdges().contains(edgeId));
    }

    public boolean isRouteSectionLocked(UUID sectionId) {
        return activeStationRoutes.values().stream().anyMatch(route ->
            route.lockedSections().contains(sectionId) || route.overlapSections().contains(sectionId));
    }

    public boolean isRouteSectionBlocked(UUID sectionId, UUID queryRoot) {
        for (ActiveStationRoute route : activeStationRoutes.values()) {
            boolean locked = route.lockedSections().contains(sectionId) || route.overlapSections().contains(sectionId);
            if (!locked) {
                continue;
            }
            if (queryRoot == null || !route.pathSections().contains(queryRoot) && !route.overlapSections().contains(queryRoot)) {
                return true;
            }
        }
        return false;
    }

    public ActiveStationRoute conflictingRoute(ActiveStationRoute candidate) {
        for (ActiveStationRoute existing : activeStationRoutes.values()) {
            if (RouteInterlock.conflicts(candidate, existing)) {
                return existing;
            }
        }
        return null;
    }

    public void applyStationRoute(ActiveStationRoute route) {
        ActiveStationRoute previous = activeStationRoutes.put(route.id(), route);
        rebuildSwitchLocks(previous, route);
        setDirty();
    }

    public boolean replaceStationRoute(ActiveStationRoute route) {
        if (!activeStationRoutes.containsKey(route.id())) {
            return false;
        }
        ActiveStationRoute previous = activeStationRoutes.put(route.id(), route);
        rebuildSwitchLocks(previous, route);
        setDirty();
        return true;
    }

    public boolean releaseStationRoute(UUID routeId) {
        routesNeedingGeometry.remove(routeId);
        ActiveStationRoute previous = activeStationRoutes.remove(routeId);
        if (previous == null) {
            return false;
        }
        rebuildSwitchLocks(previous, null);
        setDirty();
        return true;
    }

    public void releaseStationRoutes(UUID stationId) {
        List<UUID> ids = activeStationRoutes.values().stream()
            .filter(route -> route.stationId().equals(stationId))
            .map(ActiveStationRoute::id)
            .toList();
        ids.forEach(this::releaseStationRoute);
    }

    private final Map<UUID,jp.omiyalab.omiyasignals.model.YardLayout> layouts=new java.util.LinkedHashMap<>();
    public Map<UUID,jp.omiyalab.omiyasignals.model.YardLayout> layouts(){return Map.copyOf(layouts);}
    public void putLayout(UUID id,jp.omiyalab.omiyasignals.model.YardLayout next){layouts.put(id,next);setDirty();}

    public StationZone putStation(StationZone station) {
        StationZone normalized = station.normalized();
        StationZone previous = stations.put(normalized.id(), normalized);
        if (previous != null && (!previous.polygon().equals(normalized.polygon())
            || !previous.approaches().equals(normalized.approaches())
            || !previous.tracks().equals(normalized.tracks()))) {
            releaseStationRoutes(normalized.id());
        }
        setDirty();
        return normalized;
    }

    public boolean removeStation(UUID id) {
        if (stations.remove(id) == null) {
            return false;
        }
        layouts.remove(id);
        releaseStationRoutes(id);
        layouts.remove(id);
        timetable.values().removeIf(entry -> entry.stationId().equals(id));
        setDirty();
        return true;
    }

    public Collection<RailLine> lines() {
        return List.copyOf(lines.values());
    }

    public RailLine getLine(UUID id) {
        return lines.get(id);
    }

    public RailLine putLine(RailLine line) {
        lines.put(line.id(), line);
        setDirty();
        return line;
    }

    public boolean removeLine(UUID id) {
        if (lines.remove(id) == null) {
            return false;
        }
        setDirty();
        return true;
    }

    public Collection<SignalSection> signalSections() { return List.copyOf(signalSections.values()); }
    public SignalSection getSignalSection(UUID id) { return signalSections.get(id); }
    public SignalSection putSignalSection(SignalSection section) { signalSections.put(section.id(), section); setDirty(); return section; }
    public boolean removeSignalSection(UUID id) { if (signalSections.remove(id) == null) return false; setDirty(); return true; }
    public Collection<EmergencyStop> emergencyStops() { return List.copyOf(emergencyStops.values()); }
    public EmergencyStop getEmergencyStop(UUID id) { return emergencyStops.get(id); }
    public void setEmergencyStop(EmergencyStop stop) { emergencyStops.put(stop.id(), stop); setDirty(); }
    public void clearEmergencyStop(UUID id) { if (emergencyStops.remove(id) != null) setDirty(); }
    public void setEmergencyGroups(Set<UUID> groups) { emergencyGroups = Set.copyOf(groups); }
    public boolean isEmergencyGroup(UUID id) { return emergencyGroups.contains(id); }

    public Collection<TimetableEntry> timetable() {
        return List.copyOf(timetable.values());
    }

    public TimetableEntry getTimetableEntry(UUID id) {
        return timetable.get(id);
    }

    public TimetableEntry putTimetableEntry(TimetableEntry entry) {
        timetable.put(entry.id(), entry);
        setDirty();
        return entry;
    }

    public boolean removeTimetableEntry(UUID id) {
        if (timetable.remove(id) == null) {
            return false;
        }
        setDirty();
        return true;
    }

    public synchronized List<DispatchLogEntry> logs() {
        return List.copyOf(logs);
    }

    public synchronized void log(long tick, String actor, String action, String target, String detail) {
        logs.addLast(new DispatchLogEntry(tick, System.currentTimeMillis(), actor, action, target, detail));
        while (logs.size() > MAX_LOGS) {
            logs.removeFirst();
        }
        setDirty();
    }

    private void rebuildSwitchLocks(ActiveStationRoute previous, ActiveStationRoute next) {
        if (previous != null) {
            previous.switches().forEach((node, selected) -> {
                boolean stillUsed = activeStationRoutes.values().stream()
                    .anyMatch(route -> selected.equals(route.switches().get(node)));
                if (!stillUsed && selected.equals(switchRoutes.get(node))) {
                    switchRoutes.remove(node);
                }
            });
        }
        if (next != null) {
            next.switches().forEach(switchRoutes::put);
        }
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        var diagrams=new CompoundTag();
        layouts.forEach((id,layout)->diagrams.putString(id.toString(),new com.google.gson.Gson().toJson(layout)));
        root.put("YardLayouts",diagrams);
        ListTag closed = new ListTag();
        closedSections.forEach(id -> closed.add(StringTag.valueOf(id.toString())));
        root.put("ClosedSections", closed);

        ListTag switches = new ListTag();
        switchRoutes.forEach((node, route) -> {
            CompoundTag tag = new CompoundTag();
            tag.putString("Node", node);
            tag.putString("Route", route);
            switches.add(tag);
        });
        root.put("SwitchRoutes", switches);

        ListTag trainGroupTags = new ListTag();
        trainGroups.forEach((trainId, group) -> {
            CompoundTag tag = new CompoundTag();
            tag.putString("Train", trainId);
            tag.putString("Group", group);
            trainGroupTags.add(tag);
        });
        root.put("TrainGroups", trainGroupTags);

        ListTag activeRouteTags = new ListTag();
        for (ActiveStationRoute route : activeStationRoutes.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", route.id());
            tag.putUUID("Station", route.stationId());
            tag.putUUID("Approach", route.approachId());
            tag.putUUID("Track", route.trackId());
            tag.putString("Source", route.source());
            tag.putString("Movement",route.movement());
            tag.putString("Phase", route.phase());
            tag.putLong("Tick", route.changedTick());
            tag.putLong("ReleaseAt", route.releaseAtTick());
            tag.putString("Train", route.occupyingTrainId());
            ListTag switchTags = new ListTag();
            route.switches().forEach((node, selected) -> {
                CompoundTag switchTag = new CompoundTag();
                switchTag.putString("Node", node);
                switchTag.putString("Route", selected);
                switchTags.add(switchTag);
            });
            tag.put("Switches", switchTags);
            if (!routesNeedingGeometry.contains(route.id())) tag.put("CrossingEdges", strings(route.crossingEdges()));
            if(route.origin()!=null)tag.put("OriginHead",route.origin().save());
            if(route.terminal()!=null)tag.put("TerminalHead",route.terminal().save());
            tag.put("Headings",strings(route.headings()));
            tag.putString("CouplingTarget",route.couplingTarget());
            tag.put("PathEdges", strings(route.pathEdgeIds()));
            tag.put("LockedSections", uuids(route.lockedSections()));
            tag.put("PathSections", uuids(route.pathSections()));
            tag.put("OverlapSections", uuids(route.overlapSections()));
            activeRouteTags.add(tag);
        }
        root.put("ActiveStationRoutes", activeRouteTags);

        ListTag stationTags = new ListTag();
        for (StationZone station : stations.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", station.id());
            PassengerSigns.save(tag, station.passenger());
            tag.putString("Name", station.name());
            tag.putString("Color", station.color());
            tag.putString("Group", station.group());
            tag.putString("Dimension", station.dimension());
            ListTag polygonTags = new ListTag();
            for (ZonePoint point : station.polygon()) {
                CompoundTag pointTag = new CompoundTag();
                pointTag.putDouble("X", point.x());
                pointTag.putDouble("Z", point.z());
                polygonTags.add(pointTag);
            }
            tag.put("Polygon", polygonTags);
            tag.putDouble("MinX", station.minX());
            tag.putDouble("MinZ", station.minZ());
            tag.putDouble("MaxX", station.maxX());
            tag.putDouble("MaxZ", station.maxZ());
            ListTag approachTags = new ListTag();
            for (StationApproach approach : station.approaches()) {
                CompoundTag approachTag = new CompoundTag();
                approachTag.putUUID("Id", approach.id());
                approachTag.putString("Name", approach.name());
                approachTag.putString("Direction", approach.direction());
                approachTag.putString("Edge", approach.edgeId());
                approachTags.add(approachTag);
            }
            tag.put("Approaches", approachTags);
            ListTag trackTags = new ListTag();
            for (StationTrack track : station.tracks()) {
                CompoundTag trackTag = new CompoundTag();
                trackTag.putUUID("Id", track.id());
                trackTag.putString("Name", track.name());
                ListTag edgeTags = new ListTag();
                track.edgeIds().forEach(edge -> edgeTags.add(StringTag.valueOf(edge)));
                trackTag.put("Edges", edgeTags);
                if (!track.edgeIds().isEmpty()) {
                    trackTag.putString("Edge", track.edgeIds().getFirst());
                }
                trackTag.put("Endpoints", strings(track.endpointIds()));
                if (track.sectionId() != null) trackTag.putUUID("Section", track.sectionId());
                ListTag spans = new ListTag();
                for (var span : track.spans()) {
                    var s = new CompoundTag(); s.putString("Edge",span.edgeId()); s.putDouble("From",span.start()); s.putDouble("To",span.end()); spans.add(s);
                }
                trackTag.put("Spans", spans);
                trackTag.putString("Match", track.matchPattern());
                trackTags.add(trackTag);
            }
            tag.put("Tracks", trackTags);
            stationTags.add(tag);
        }
        root.put("Stations", stationTags);

        ListTag lineTags = new ListTag();
        for (RailLine line : lines.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", line.id());
            PassengerSigns.save(tag, line.passenger());
            tag.putString("Name", line.name());
            tag.putString("Color", line.color());
            tag.put("Edges", strings(line.edgeIds()));
            tag.put("Endpoints", strings(line.endpointIds()));
            if (line.layout().revision() != 0) {
                tag.put("Layout", line.layout().save());
            }
            lineTags.add(tag);
        }
        root.put("Lines", lineTags);

        ListTag sectionTags = new ListTag();
        signalSections.values().forEach(section -> {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", section.id());
            tag.putString("Name", section.name());
            tag.putString("Direction", section.direction());
            tag.putString("Group", section.group());
            tag.putString("Color", section.color());
            tag.putBoolean("Closed", section.closed());
            tag.putString("StartNode", section.startNodeId());
            tag.put("Endpoints", strings(section.endpointIds()));
            tag.putBoolean("ShortestPaths", section.shortestPaths());
            tag.putString("EndNode", section.endNodeId());
            tag.put("Edges", strings(section.edgeIds()));
            sectionTags.add(tag);
        });
        root.put("SignalSections", sectionTags);

        ListTag emergencyTags = new ListTag();
        emergencyStops.values().forEach(stop -> {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", stop.id());
            tag.putString("Dimension", stop.dimension());
            tag.putDouble("X", stop.x());
            tag.putDouble("Y", stop.y());
            tag.putDouble("Z", stop.z());
            tag.putDouble("Radius", stop.radius());
            tag.putBoolean("Active", stop.active());
            tag.putLong("Tick", stop.changedTick());
            emergencyTags.add(tag);
        });
        root.put("EmergencyStops", emergencyTags);

        ListTag timetableTags = new ListTag();
        for (TimetableEntry entry : timetable.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Id", entry.id());
            tag.putString("Train", entry.trainNumber());
            tag.putUUID("Station", entry.stationId());
            tag.putUUID("Approach", entry.approachId());
            tag.putUUID("Track", entry.trackId());
            tag.putBoolean("Enabled", entry.enabled());
            timetableTags.add(tag);
        }
        root.put("Timetable", timetableTags);

        ListTag logTags = new ListTag();
        for (DispatchLogEntry entry : logs) {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Tick", entry.tick());
            tag.putLong("Time", entry.timeMs());
            tag.putString("Actor", entry.actor());
            tag.putString("Action", entry.action());
            tag.putString("Target", entry.target());
            tag.putString("Detail", entry.detail());
            logTags.add(tag);
        }
        root.put("Logs", logTags);
        return root;
    }

    private static DispatchSavedData load(CompoundTag root, HolderLookup.Provider registries) {
        DispatchSavedData data = new DispatchSavedData();
        var diagrams=root.getCompound("YardLayouts");
        for(String id:diagrams.getAllKeys()){
            var obj=com.google.gson.JsonParser.parseString(diagrams.getString(id)).getAsJsonObject();
            data.layouts.put(UUID.fromString(id),jp.omiyalab.omiyasignals.model.YardLayout.parse(obj,obj.get("revision").getAsInt()));
        }

        for (Tag tag : root.getList("ClosedSections", Tag.TAG_STRING)) {
            try {
                data.closedSections.add(UUID.fromString(tag.getAsString()));
            } catch (IllegalArgumentException ignored) {
            }
        }

        for (Tag raw : root.getList("SwitchRoutes", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            data.switchRoutes.put(tag.getString("Node"), tag.getString("Route"));
        }

        for (Tag raw : root.getList("TrainGroups", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            String trainId = tag.getString("Train");
            String group = tag.getString("Group");
            if (!trainId.isBlank() && !group.isBlank()) {
                data.trainGroups.put(trainId, group);
            }
        }

        for (Tag raw : root.getList("ActiveStationRoutes", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            if (!tag.hasUUID("Station") || !tag.hasUUID("Approach") || !tag.hasUUID("Track")) {
                continue;
            }
            Map<String, String> switches = new LinkedHashMap<>();
            for (Tag switchRaw : tag.getList("Switches", Tag.TAG_COMPOUND)) {
                CompoundTag switchTag = (CompoundTag) switchRaw;
                switches.put(switchTag.getString("Node"), switchTag.getString("Route"));
            }
            UUID routeId = tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID();
            if (!tag.contains("CrossingEdges", Tag.TAG_LIST)) data.routesNeedingGeometry.add(routeId);
            data.activeStationRoutes.put(routeId, new ActiveStationRoute(
                routeId,
                tag.getUUID("Station"),
                tag.getUUID("Approach"),
                tag.getUUID("Track"),
                tag.getString("Source"),
                tag.contains("Phase") ? tag.getString("Phase") : ActiveStationRoute.PHASE_SET,
                switches,
                stringList(tag.getList("PathEdges", Tag.TAG_STRING)),
                uuidSet(tag.getList("PathSections", Tag.TAG_STRING)),
                uuidSet(tag.getList("LockedSections", Tag.TAG_STRING)),
                uuidSet(tag.getList("OverlapSections", Tag.TAG_STRING)),
                tag.getLong("Tick"),
                tag.getLong("ReleaseAt"),
                tag.getString("Train"), Set.copyOf(stringList(tag.getList("CrossingEdges", Tag.TAG_STRING))),
                tag.getString("CouplingTarget"), stringList(tag.getList("Headings", Tag.TAG_STRING)),jp.omiyalab.omiyasignals.model.SignalPoint.read(tag.getCompound("OriginHead")),jp.omiyalab.omiyasignals.model.SignalPoint.read(tag.getCompound("TerminalHead")),tag.getString("Movement")
            ));
        }

        for (Tag raw : root.getList("Stations", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            List<ZonePoint> polygon = new ArrayList<>();
            for (Tag pointRaw : tag.getList("Polygon", Tag.TAG_COMPOUND)) {
                CompoundTag pointTag = (CompoundTag) pointRaw;
                polygon.add(new ZonePoint(pointTag.getDouble("X"), pointTag.getDouble("Z")));
            }
            List<StationApproach> approaches = new ArrayList<>();
            for (Tag approachRaw : tag.getList("Approaches", Tag.TAG_COMPOUND)) {
                CompoundTag approachTag = (CompoundTag) approachRaw;
                approaches.add(new StationApproach(
                    approachTag.getUUID("Id"), approachTag.getString("Name"),
                    approachTag.getString("Direction"), approachTag.getString("Edge")
                ));
            }
            List<StationTrack> tracks = new ArrayList<>();
            for (Tag trackRaw : tag.getList("Tracks", Tag.TAG_COMPOUND)) {
                CompoundTag trackTag = (CompoundTag) trackRaw;
                List<String> edgeIds = stringList(trackTag.getList("Edges", Tag.TAG_STRING));
                if (edgeIds.isEmpty() && trackTag.contains("Edge")) {
                    edgeIds.add(trackTag.getString("Edge"));
                }
                var spans = new ArrayList<StationTrack.Span>();
                for (var rawSpan : trackTag.getList("Spans", Tag.TAG_COMPOUND)) {
                    var s = (CompoundTag)rawSpan; spans.add(new StationTrack.Span(s.getString("Edge"),s.getDouble("From"),s.getDouble("To")));
                }
                tracks.add(new StationTrack(
                    trackTag.getUUID("Id"), trackTag.getString("Name"),
                    edgeIds, trackTag.getString("Match"), stringList(trackTag.getList("Endpoints", Tag.TAG_STRING)),
                    trackTag.hasUUID("Section") ? trackTag.getUUID("Section") : null, spans
                ));
            }
            StationZone station = new StationZone(
                tag.getUUID("Id"), tag.getString("Name"), tag.getString("Color"),
                tag.getString("Group"),
                tag.getString("Dimension"), polygon,
                tag.getDouble("MinX"), tag.getDouble("MinZ"),
                tag.getDouble("MaxX"), tag.getDouble("MaxZ"), approaches, tracks, PassengerSigns.load(tag, PassengerSigns.Station.class)
            ).normalized();
            data.stations.put(station.id(), station);
        }

        for (Tag raw : root.getList("Lines", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            LineLayout layout = tag.contains("Layout", Tag.TAG_COMPOUND) ? LineLayout.load(tag.getCompound("Layout")) : LineLayout.EMPTY;
            RailLine line = new RailLine(tag.getUUID("Id"), tag.getString("Name"), tag.getString("Color"),
                stringList(tag.getList("Edges", Tag.TAG_STRING)), stringList(tag.getList("Endpoints", Tag.TAG_STRING)), layout, PassengerSigns.load(tag, PassengerSigns.Line.class));
            data.lines.put(line.id(), line);
        }
        for (Tag raw : root.getList("SignalSections", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            List<String> edges = stringList(tag.getList("Edges", Tag.TAG_STRING));
            if (tag.hasUUID("Id") && !edges.isEmpty()) {
                data.signalSections.put(tag.getUUID("Id"), new SignalSection(
                    tag.getUUID("Id"), tag.getString("Name"), tag.getString("Direction"),
                    tag.getString("StartNode"), tag.getString("EndNode"), edges, tag.getBoolean("Closed"),
                    stringList(tag.getList("Endpoints", Tag.TAG_STRING)), tag.getString("Group"), tag.getString("Color"), tag.getBoolean("ShortestPaths")));
            }
        }
        for (Tag raw : root.getList("EmergencyStops", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            if (tag.hasUUID("Id")) {
                data.emergencyStops.put(tag.getUUID("Id"), new EmergencyStop(
                    tag.getUUID("Id"), tag.getString("Dimension"), tag.getDouble("X"), tag.getDouble("Y"),
                    tag.getDouble("Z"), tag.getDouble("Radius"), tag.getBoolean("Active"), tag.getLong("Tick")));
            }
        }
        for (Tag raw : root.getList("Timetable", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            if (tag.hasUUID("Id") && tag.hasUUID("Station") && tag.hasUUID("Approach") && tag.hasUUID("Track")) {
                TimetableEntry entry = new TimetableEntry(
                    tag.getUUID("Id"), tag.getString("Train"), tag.getUUID("Station"),
                    tag.getUUID("Approach"), tag.getUUID("Track"), !tag.contains("Enabled") || tag.getBoolean("Enabled"));
                data.timetable.put(entry.id(), entry);
            }
        }
        for (Tag raw : root.getList("Logs", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            data.logs.addLast(new DispatchLogEntry(
                tag.getLong("Tick"), tag.getLong("Time"), tag.getString("Actor"),
                tag.getString("Action"), tag.getString("Target"), tag.getString("Detail")));
        }
        while (data.logs.size() > MAX_LOGS) {
            data.logs.removeFirst();
        }
        return data;
    }

    private static ListTag strings(Collection<String> values) {
        ListTag tags = new ListTag();
        values.forEach(value -> tags.add(StringTag.valueOf(value)));
        return tags;
    }

    private static ListTag uuids(Collection<UUID> values) {
        ListTag tags = new ListTag();
        values.forEach(value -> tags.add(StringTag.valueOf(value.toString())));
        return tags;
    }

    private static List<String> stringList(ListTag tags) {
        List<String> values = new ArrayList<>();
        for (Tag tag : tags) {
            values.add(tag.getAsString());
        }
        return values;
    }

    private static Set<UUID> uuidSet(ListTag tags) {
        Set<UUID> values = new LinkedHashSet<>();
        for (Tag tag : tags) {
            try {
                values.add(UUID.fromString(tag.getAsString()));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return values;
    }
}
