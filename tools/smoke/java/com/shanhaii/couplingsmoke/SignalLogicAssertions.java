package com.shanhaii.couplingsmoke;

import jp.omiyalab.omiyasignals.rail.*;

import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import jp.omiyalab.omiyasignals.model.SignalSection;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Run with ./gradlew signalLogicTest; does not start a Minecraft world. */
public final class SignalLogicAssertions {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        propagation();
        direction();
        branchedIntervalPaths();
        geometry();
        emergencyOverlay();
        occupancyExclusion();
        routeInterlock();
        trainNumbers();
        dispatchLog();
        System.out.println("Signal logic: " + assertions + " assertions passed.");
    }

    private static void propagation() {
        Map<String, String> chain = Map.of("A", "B", "B", "C", "C", "D", "D", "E");
        equal(9, SignalPropagation.power("A", Set.of("A")::contains, chain::get), "A9 immediate occupancy");
        equal(6, SignalPropagation.power("A", Set.of("B")::contains, chain::get), "B6 second-block occupancy");
        equal(3, SignalPropagation.power("A", Set.of("C")::contains, chain::get), "C3 third-block occupancy");
        equal(0, SignalPropagation.power("A", Set.of()::contains, chain::get), "D0 clear chain");
        expectPowers("occupancy moves", chain, Set.of("B"), Map.of("A", 6, "B", 9, "C", 0, "D", 0));
        equal(0, SignalPropagation.power("A", Set.of("D")::contains, chain::get), "fourth block is beyond propagation distance");
        equal(0, SignalPropagation.power("A", Set.of("E")::contains, chain::get), "four clear blocks permit green");
        expectPowers("nearest obstruction wins", chain, Set.of("A", "C"), Map.of("A", 9, "B", 6, "C", 9, "D", 0));
        expectPowers("fully clear", chain, Set.of(), Map.of("A", 0, "B", 0, "C", 0, "D", 0));
        expectPowers("reversed direction", Map.of("A", "B", "B", "C", "C", "D"), Set.of("A"),
            Map.of("A", 9, "B", 0, "C", 0, "D", 0));
        expectPowers("ambiguity is a blocked sentinel", Map.of("D", "C", "C", "B", "B", "unknown"), Set.of("unknown"),
            Map.of("unknown", 9, "B", 6, "C", 3, "D", 0));
        expectPowers("clear ring", Map.of("A", "B", "B", "A"), Set.of(), Map.of("A", 9, "B", 9));
        expectPowers("occupied ring", Map.of("A", "B", "B", "A"), Set.of("B"), Map.of("A", 6, "B", 9));
        equal(0, SignalPropagation.<String>power(null, ignored -> { throw new AssertionError("Null must terminate"); }, ignored -> null),
            "empty chain");
    }

    private static void expectPowers(String label, Map<String, String> next, Set<String> blocked, Map<String, Integer> expected) {
        expected.forEach((section, power) -> equal(power, SignalPropagation.power(section, blocked::contains, next::get), label + " " + section));
    }

    private static void direction() {
        var up = new SignalSection(UUID.randomUUID(), "Up", "up", "west", "east", List.of("a", "b", "c"), false);
        var down = new SignalSection(UUID.randomUUID(), "Down", "down", "west", "east", up.edgeIds(), false);
        equal("west", up.entryNodeId(), "up entry");
        equal("east", up.exitNodeId(), "up exit");
        equal(List.of("a", "b", "c"), up.directedEdges(), "up edges");
        equal("east", down.entryNodeId(), "down entry");
        equal("west", down.exitNodeId(), "down exit");
        equal(List.of("c", "b", "a"), down.directedEdges(), "down edges");
        equal(List.of("a", "b", "c"), up.edgeIds(), "direction does not mutate stored edges");
    }

    private static void branchedIntervalPaths() {
        List<SignalPathGraph.Arc<String>> arcs = List.of(
            new SignalPathGraph.Arc<>("stem", "start", "junction", "stem"),
            new SignalPathGraph.Arc<>("main-a", "junction", "end", "main-a"),
            new SignalPathGraph.Arc<>("branch-a", "junction", "branch", "branch-a"),
            new SignalPathGraph.Arc<>("branch-b", "branch", "end", "branch-b"),
            new SignalPathGraph.Arc<>("dead-end", "junction", "buffer", "dead-end")
        );
        var routeTracks = SignalPathGraph.onRoutes("start", "end", arcs, (from, to) -> true)
            .stream().map(SignalPathGraph.Arc::edgeId).collect(java.util.stream.Collectors.toSet());
        equal(Set.of("stem", "main-a", "branch-a", "branch-b"), routeTracks,
            "interval includes both branches that reach the end and excludes a dead end");

        List<SignalPathGraph.Arc<String>> capped = new java.util.ArrayList<>();
        for (int i = 0; i < 257; i++) capped.add(new SignalPathGraph.Arc<>("track-" + i, "start", "end", ""));
        boolean rejected = false;
        try { SignalPathGraph.onRoutes("start", "end", capped, (from, to) -> true); }
        catch (IllegalArgumentException expected) { rejected = expected.getMessage().contains("256"); }
        check(rejected, "interval rejects more than 256 tracks");
    }

    private static void geometry() {
        var origin = new Vec3(0, 0, 0);
        near(0, SignalSectionService.segmentDistanceSquared(origin, new Vec3(-200, 0, 0), new Vec3(200, 0, 0)),
            "track crosses radius while both endpoints are outside");
        near(10000, SignalSectionService.segmentDistanceSquared(origin, new Vec3(-20, 100, 0), new Vec3(20, 100, 0)),
            "100m vertical boundary");
        near(10000, SignalSectionService.segmentDistanceSquared(origin, new Vec3(-20, 60, 80), new Vec3(20, 60, 80)),
            "three-dimensional 60/80/100 boundary");
        check(SignalSectionService.segmentDistanceSquared(origin, new Vec3(-20, 100.01, 0), new Vec3(20, 100.01, 0)) > 10000,
            "track over 100m vertically is outside");
        near(25, SignalSectionService.segmentDistanceSquared(origin, new Vec3(3, 4, 0), new Vec3(3, 4, 0)), "degenerate segment");
        near(25, SignalSectionService.segmentDistanceSquared(origin, new Vec3(3, 4, 0), new Vec3(6, 8, 0)), "nearest endpoint");
        near(0, SignalSectionService.segmentDistanceSquared(new Vec3(10, 10, 10), new Vec3(0, 0, 0), new Vec3(20, 20, 20)),
            "diagonal segment");
    }

    private static void emergencyOverlay() throws Exception {
        var fixture = new Fixture();
        UUID firstOnly = fixture.section("first", -90, 0, "minecraft:overworld", false);
        UUID overlap = fixture.section("overlap", 75, 0, "minecraft:overworld", false);
        UUID secondOnly = fixture.section("second", 230, 0, "minecraft:overworld", false);
        UUID boundary = fixture.section("boundary", 0, 100, "minecraft:overworld", false);
        UUID high = fixture.section("high", 0, 100.01, "minecraft:overworld", false);
        UUID otherDimension = fixture.section("nether", 0, 0, "minecraft:the_nether", false);
        UUID alreadyClosed = fixture.section("closed", 0, 0, "minecraft:overworld", true);
        UUID occupied = fixture.section("occupied", 0, 0, "minecraft:overworld", false);
        fixture.occupants.put(occupied, Set.of("train"));
        fixture.update();
        Map<UUID, Integer> baseline = new HashMap<>();
        fixture.sections.keySet().forEach(id -> baseline.put(id, fixture.service.power(id)));
        UUID stopA = UUID.randomUUID(), stopB = UUID.randomUUID();
        fixture.stop(stopA, 0, true);
        fixture.update();
        fixture.emergency(firstOnly, true, "first button covers its tracks");
        fixture.emergency(overlap, true, "first button covers overlap");
        fixture.emergency(secondOnly, false, "first button excludes distant tracks");
        fixture.emergency(boundary, true, "radius includes exactly 100m");
        fixture.emergency(high, false, "radius excludes over 100m vertically");
        fixture.emergency(otherDimension, false, "button cannot cross dimensions");
        check(fixture.data.isEmergencyGroup(overlap), "native group follows emergency overlay");
        fixture.stop(stopB, 150, true);
        fixture.update();
        fixture.emergency(secondOnly, true, "second button adds its coverage");
        fixture.data.clearEmergencyStop(stopA);
        fixture.update();
        fixture.emergency(firstOnly, false, "releasing first button clears its exclusive coverage");
        fixture.emergency(overlap, true, "second button keeps overlapping tracks red");
        fixture.emergency(secondOnly, true, "second button remains active");
        check(!fixture.data.isEmergencyGroup(firstOnly), "released native group is restored");
        check(fixture.data.isEmergencyGroup(overlap), "overlapping native group remains stopped");
        fixture.data.clearEmergencyStop(stopB);
        fixture.update();
        for (var entry : baseline.entrySet()) equal(entry.getValue(), fixture.service.power(entry.getKey()), "original state restored " + entry.getKey());
        equal(9, fixture.service.power(alreadyClosed), "manual section closure survives reset");
        equal(9, fixture.service.power(occupied), "real occupancy survives reset");
        check(fixture.data.emergencyStops().isEmpty(), "all buttons reset");
        check(!fixture.data.isEmergencyGroup(overlap), "native emergency overlay clears");
        fixture.stop(stopA, 0, false);
        fixture.update();
        fixture.emergency(firstOnly, false, "inactive button is ignored");
        fixture.stop(stopA, 0, true);
        fixture.data.setSectionClosed(firstOnly, true);
        fixture.update();
        fixture.data.clearEmergencyStop(stopA);
        fixture.update();
        equal(9, fixture.service.power(firstOnly), "native closure changed during emergency survives reset");
        check(fixture.data.isSectionClosed(firstOnly), "emergency never modifies manual native closure");
    }

    private static void occupancyExclusion() throws Exception {
        var fixture = new Fixture();
        UUID section = fixture.section("self", 0, 0, "minecraft:overworld", false);
        fixture.occupants.put(section, Set.of("self"));
        equal(9, fixture.service.power(section), "wayside signal includes the occupying train");
        equal(0, fixture.powerExcluding(section, "self"), "ATS excludes its own train");
        fixture.occupants.put(section, Set.of("self", "other"));
        equal(9, fixture.powerExcluding(section, "self"), "ATS still sees other trains");
        fixture.occupants.put(section, Set.of("self"));
        fixture.stop(UUID.randomUUID(), 0, true);
        fixture.update();
        equal(9, fixture.powerExcluding(section, "self"), "self exclusion cannot override emergency");
    }

    private static void routeInterlock() {
        UUID station = UUID.randomUUID();
        UUID otherStation = UUID.randomUUID();
        UUID approachA = UUID.randomUUID();
        UUID approachB = UUID.randomUUID();
        UUID trackA = UUID.randomUUID();
        UUID trackB = UUID.randomUUID();
        UUID path = UUID.randomUUID();
        UUID overlap = UUID.randomUUID();
        UUID conflict = UUID.randomUUID();
        var inbound = route(UUID.randomUUID(), station, approachA, trackA, List.of("e1", "e2"), Set.of(path), Set.of(conflict), Set.of(overlap));
        var outbound = route(UUID.randomUUID(), station, approachB, trackB, List.of("e3", "e4"), Set.of(UUID.randomUUID()), Set.of(), Set.of());
        check(!RouteInterlock.conflicts(inbound, outbound), "independent inbound and outbound routes may coexist");
        var sameTrack = route(UUID.randomUUID(), station, approachB, trackA, List.of("e9"), Set.of(), Set.of(), Set.of());
        check(!RouteInterlock.conflicts(inbound, sameTrack), "separate track geometry can share a platform label");
        var crossing = route(UUID.randomUUID(), otherStation, UUID.randomUUID(), UUID.randomUUID(), List.of("e2"), Set.of(path), Set.of(), Set.of());
        check(RouteInterlock.conflicts(inbound, crossing), "shared path edges are hostile");
        var overlapHit = route(UUID.randomUUID(), otherStation, UUID.randomUUID(), UUID.randomUUID(), List.of("x"), Set.of(overlap), Set.of(), Set.of());
        check(!RouteInterlock.conflicts(inbound, overlapHit), "a coarse signal group alone does not conflict");
        equal(ActiveStationRoute.PHASE_OCCUPIED, RouteInterlock.nextPhase(true, true), "occupancy wins over approach");
        equal(ActiveStationRoute.PHASE_APPROACH, RouteInterlock.nextPhase(true, false), "approach lock");
        check(RouteInterlock.immediateReleaseAllowed(ActiveStationRoute.PHASE_SET), "idle routes release immediately");
        check(!RouteInterlock.immediateReleaseAllowed(ActiveStationRoute.PHASE_APPROACH), "approach lock delays cancel");
        List<UUID> ordered = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        Set<UUID> remaining = RouteInterlock.sectionalUnlock(ordered, Set.of(ordered.get(1)), Set.of(overlap));
        check(!remaining.contains(ordered.get(0)), "cleared rear section unlocks");
        check(remaining.contains(ordered.get(1)), "occupied section stays locked");
        check(remaining.contains(ordered.get(2)), "sections ahead stay locked");
        check(remaining.contains(overlap), "overlap remains until the route clears");
    }

    private static void trainNumbers() {
        String first = TrainNumbers.allocate(List.of());
        check(first.matches("\\d{4}"), "allocated numbers are four digits");
        String second = TrainNumbers.allocate(List.of(first));
        check(!first.equals(second), "allocation avoids used numbers");
        check(TrainNumbers.matches("1234", "G1234"), "timetable numbers match substrings");
        check(TrainNumbers.matches("12*", "1234"), "wildcard matching");
        check(TrainNumbers.colorFor("1234").startsWith("#"), "consist color is hex");
    }

    private static void dispatchLog() {
        var data = new DispatchSavedData();
        data.log(10, "调度台", "route.open", "id-1", "中央站 上行 → 1道");
        data.log(11, "系统", "route.phase", "id-1", "锁闭 → 接近锁闭");
        equal(2, data.logs().size(), "logs are retained");
        equal("route.open", data.logs().getFirst().action(), "first log action");
        equal("中央站 上行 → 1道", data.logs().getFirst().detail(), "log detail is stored");
        for (int index = 0; index < 500; index++) {
            data.log(index, "调度台", "section.close", "s" + index, "flood");
        }
        check(data.logs().size() <= 400, "log ring buffer is capped");
        check(data.logs().getLast().target().equals("s499"), "newest log is kept");
    }

    private static ActiveStationRoute route(
        UUID id, UUID station, UUID approach, UUID track,
        List<String> edges, Set<UUID> path, Set<UUID> locked, Set<UUID> overlap
    ) {
        return new ActiveStationRoute(
            id, station, approach, track, "manual", ActiveStationRoute.PHASE_SET,
            Map.of(), edges, path, locked, overlap, 0, 0, ""
        );
    }

    // Inject sampled tracks directly so the actual emergency/occupancy code can
    // be checked without bootstrapping a server or constructing Create graphs.
    private static final class Fixture {
        final SignalSectionService service = new SignalSectionService();
        final DispatchSavedData data = new DispatchSavedData();
        final Map<UUID, SignalSection> sections = field("sections");
        final Map<String, Object> edges = field("edges");
        final Map<UUID, List<Object>> paths = field("paths");
        final Map<UUID, Set<String>> occupants = field("occupants");
        final Set<UUID> emergencySections = field("emergencySections");

        Fixture() throws Exception {
            Field saved = SignalSectionService.class.getDeclaredField("data");
            saved.setAccessible(true);
            saved.set(service, data);
        }

        @SuppressWarnings("unchecked")
        private <T> T field(String name) {
            try {
                Field field = SignalSectionService.class.getDeclaredField(name);
                field.setAccessible(true);
                return (T) field.get(service);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        }

        UUID section(String name, double x, double y, String dimension, boolean closed) throws Exception {
            UUID id = UUID.randomUUID();
            var edgeConstructor = Class.forName(SignalSectionService.class.getName() + "$Edge").getDeclaredConstructors()[0];
            edgeConstructor.setAccessible(true);
            Object edge = edgeConstructor.newInstance(name, name + "-a", name + "-b", null, null, dimension,
                List.of(new Vec3(x - 1, y, 0), new Vec3(x + 1, y, 0)), Set.of(id));
            edges.put(name, edge);
            var stepConstructor = Class.forName(SignalSectionService.class.getName() + "$Step").getDeclaredConstructors()[0];
            stepConstructor.setAccessible(true);
            paths.put(id, List.of(stepConstructor.newInstance(edge, name + "-a", name + "-b")));
            sections.put(id, new SignalSection(id, name, "up", name + "-a", name + "-b", List.of(name), closed));
            return id;
        }

        void stop(UUID id, double x, boolean active) {
            data.setEmergencyStop(new DispatchSavedData.EmergencyStop(id, "minecraft:overworld", x, 0, 0, 100, active, 0));
        }

        void update() throws Exception {
            emergencySections.clear();
            Method update = SignalSectionService.class.getDeclaredMethod("updateEmergencies");
            update.setAccessible(true);
            update.invoke(service);
        }

        int powerExcluding(UUID id, String train) throws Exception {
            Method method = SignalSectionService.class.getDeclaredMethod("power", UUID.class, String.class);
            method.setAccessible(true);
            return (int) method.invoke(service, id, train);
        }

        void emergency(UUID id, boolean expected, String message) {
            equal(expected, emergencySections.contains(id), message);
        }
    }

    private static void equal(Object expected, Object actual, String message) {
        assertions++;
        if (!expected.equals(actual)) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }

    private static void near(double expected, double actual, String message) {
        check(Math.abs(expected - actual) < 1e-8, message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
}
