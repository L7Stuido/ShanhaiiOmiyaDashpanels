package com.shanhaii.couplingsmoke;

import com.google.gson.JsonArray;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.TractionSettings;
import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.Create;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.SignalSection;
import jp.omiyalab.omiyasignals.model.StationZone;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.*;

/** Real traction and a scheduled service with an obstruction shorter than the braking distance. */
@GameTestHolder("signal_stop_trial")
@PrefixGameTestTemplate(false)
public class SignalStopTrial extends ThreeStationTrial {
    private record Obstruction(SignalSection section, double entry) {}
    private final List<Obstruction> blocks = new ArrayList<>();
    private int released, held;
    private boolean closed;
    private double peak, brakeAt;

    @GameTest(template="empty", timeoutTicks=4800)
    public static void stop_before_closed_block(GameTestHelper h) {
        var trial = new SignalStopTrial();
        trial.level = h.getLevel();
        trial.build();
        for (int x = -1; x <= 1; x++) trial.level.setBlockAndUpdate(trial.pos(x, 1, 139), Blocks.AIR.defaultBlockState());
        for (int z = 10; z <= 27; z++) trial.level.setChunkForced(0, z, true);
        var track = trial.level.getBlockState(trial.pos(0, 0, 100));
        for (int z = 141; z <= 420; z++) {
            trial.level.setBlockAndUpdate(trial.pos(0, -1, z), Blocks.STONE.defaultBlockState());
            trial.level.setBlockAndUpdate(trial.pos(0, 0, z), track);
        }
        h.runAfterDelay(45, () -> {
            trial.publish();
            h.assertTrue(trial.blocks.size() == 2, "both test intervals exist");
            trial.assemble();
            trial.cab.serviceDeceleration.set(.5);
            PhysicalTraction.saveSharedConfiguration(trial.cab, new TractionSettings(true, 400, 75, 80, 100, 1, .24, 5),
                    trial.cab.vehicleParameters());
            trial.signalChannel(trial.cab.getParentPos().north(4), TrainControlModule.ATS_ENABLE);
            h.runAfterDelay(45, () -> {
                trial.enableAutomatic();
                trial.monitor(h);
            });
        });
    }

    @Override void publish() {
        var data = DispatchSavedData.get(level.getServer());
        for (var graph : Create.RAILWAYS.trackNetworks.values()) for (var loc : graph.getNodes()) {
            for (var edge : graph.getConnectionsFrom(graph.locateNode(loc)).values()) {
                var a = edge.getPosition(graph, 0);
                var b = edge.getPosition(graph, 1);
                if (b.z <= a.z || Math.abs(a.x - X - .5) > .1) continue;
                var from = RailIds.node(edge.node1);
                var to = RailIds.node(edge.node2);
                var id = RailIds.edge(edge);
                var section = new SignalSection(UUID.randomUUID(), "S" + (int)a.z, "up", from, to, List.of(id), false);
                if (a.z <= 84 && b.z > 84) blocks.add(new Obstruction(section, a.z));
                if (a.z <= 308 && b.z > 308) {
                    String middle = id + "#500000000";
                    data.putSignalSection(new SignalSection(UUID.randomUUID(), "approach", "up", from, middle,
                            List.of(id), false, List.of(from, middle)));
                    section = new SignalSection(UUID.randomUUID(), "half", "up", middle, to,
                            List.of(id), false, List.of(middle, to));
                    blocks.add(new Obstruction(section, (a.z + b.z) / 2));
                }
                data.putSignalSection(section);
            }
        }
        blocks.sort(Comparator.comparingDouble(Obstruction::entry));
        for (int z : List.of(16, 400)) {
            String name = "Station " + z;
            var id = UUID.randomUUID();
            stations.put(name, id);
            data.putStation(new StationZone(id, name, "#558899", "", "minecraft:overworld",
                    List.of(), X - 3, z - 7, X + 4, z + 7, List.of(), List.of()));
        }
        var steps = new JsonArray();
        var start = point(16, 1);
        steps.add(step("ORIGIN", "Station 16", start));
        var points = OperationalPathfinder.find(start, point(400, 1), false, false, true).points();
        for (var p : points) {
            boolean last = p == points.getLast();
            steps.add(step(last ? "TERMINATE" : "PASS", last ? "Station 400" : "",
                    new OperationalPathfinder.Point(p.edgeId(), p.fromNodeId(), p.position())));
        }
        for (var row : steps) row.getAsJsonObject().addProperty("speedLimit", 60);
        publishSteps("Signal stop", steps, 1);
    }

    private void close(SignalSection s) {
        DispatchSavedData.get(level.getServer()).putSignalSection(new SignalSection(s.id(), s.name(), s.direction(),
                s.startNodeId(), s.endNodeId(), s.edgeIds(), true, s.endpointIds()));
        closed = true;
    }

    @Override void monitor(GameTestHelper h) {
        if (run == null) run = RailwayOperations.get(level.getServer()).runs().stream()
                .filter(r -> r.trainNumber.equals(number)).findFirst().orElse(null);
        if (run != null && run.controller != null) {
            var p = RailPosition.sample(level, cab.getParentPos(), Direction.SOUTH, 0);
            h.assertTrue(p != null && cab.atsEnabled(), "active ATS and bogey position");
            double z = p.edge().getPosition(p.graph(), p.position() / p.edge().getLength()).z;
            double kmh = Math.abs(p.speed()) * 3.6;
            if (level.getGameTime() % 100 == 0)
                System.out.println("SIGNAL_TRIAL z=" + z + " speed=" + kmh + " " + run.state + " " + run.reason);
            if (released < blocks.size()) {
                var target = blocks.get(released);
                if (!closed && z > (released == 0 ? 20 : 100)) close(target.section);
                if (closed) {
                    double remaining = target.entry - train.boundingBox().maxZ();
                    h.assertTrue(remaining > 0, "passed closed section at " + z + " speed=" + kmh);
                    peak = Math.max(peak, kmh);
                    // A direct command is transient within the level tick. Measure the
                    // first sustained loss of actual speed on this flat track instead.
                    if (brakeAt == 0 && kmh > 5 && peak - kmh > .2) brakeAt = remaining;
                    boolean stopped = run.state.equals("BLOCKED") && run.issue != null && kmh < .05
                            && target.section.id().toString().equals(run.issue.section());
                    held = stopped ? held + 1 : 0;
                    if (held == 40) {
                        h.assertTrue(remaining <= 4 && peak > 10 && brakeAt > 16,
                                "early deceleration to boundary: gap=" + remaining + " peak=" + peak + " slowdown=" + brakeAt);
                        System.out.println("SIGNAL_HOLD_OK entry=" + target.entry + " gap=" + remaining +
                                " peakKmh=" + peak + " slowdownMeters=" + brakeAt + " heldTicks=" + held);
                        DispatchSavedData.get(level.getServer()).putSignalSection(target.section);
                        released++;
                        held = 0;
                        peak = brakeAt = 0;
                        closed = false;
                    }
                }
            }
        }
        if (run != null && run.state.equals("COMPLETE")) {
            h.assertTrue(released == 2, "service resumed after both releases");
            System.out.println("SIGNAL_RESUME_OK");
            h.succeed();
            return;
        }
        h.runAfterDelay(1, () -> monitor(h));
    }
}
