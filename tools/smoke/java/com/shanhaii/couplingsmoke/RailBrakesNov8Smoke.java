package com.shanhaii.couplingsmoke;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("railbrakes_nov8_smoke")
@PrefixGameTestTemplate(false)
public final class RailBrakesNov8Smoke {
    private static final List<String> SAMPLE_NAMES = List.of("189-mt-nov8.nbt", "189-t-nov8.nbt", "189-tn-nov8.nbt");

    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void loads_189_nov8_schematics_on_dedicated_server(GameTestHelper helper) throws Exception {
        Path sampleDirectory = Path.of(System.getProperty("railbrakes.nov8Fixtures"));
        List<ServerSubLevel> placedBodies = new ArrayList<>();
        try {
            int offset = 0;
            for (String sampleName : SAMPLE_NAMES) {
                Path samplePath = sampleDirectory.resolve(sampleName);
                byte[] original = Files.readAllBytes(samplePath);
                CompoundTag nbt;
                try (var input = new BufferedInputStream(new ByteArrayInputStream(original))) {
                    input.mark(2);
                    boolean gzip = input.read() == 0x1f && input.read() == 0x8b;
                    input.reset();
                    try (var data = new DataInputStream(gzip ? new GZIPInputStream(input) : input)) {
                        nbt = NbtIo.read(data, NbtAccounter.unlimitedHeap());
                    }
                }

                SableBlueprint blueprint = SableBlueprint.load(nbt);
                long expectedBogeys = blueprint.subLevels().stream().flatMap(subLevel -> subLevel.blockEntities().stream())
                        .filter(tag -> tag.getString("id").equals("simurail:physics_bogey")).count();
                long expectedBrakeHosts = blueprint.subLevels().stream().flatMap(subLevel -> subLevel.blockEntities().stream())
                        .filter(tag -> tag.getString("id").startsWith("railbrakes:")
                                && (tag.getString("id").contains("l_air") || tag.getString("id").contains("c_air")))
                        .count();
                check(expectedBogeys > 0, sampleName + " contains SimuRail physics bogeys");
                Vec3 origin = Vec3.atCenterOf(helper.absolutePos(new BlockPos(offset, 12, 0)));
                offset += 96;
                var placement = SableBlueprintPlacer.place(helper.getLevel(), blueprint, origin);
                check(placement.placedSubLevels() == blueprint.subLevels().size(), sampleName + " places every Sable body");

                var container = SubLevelContainer.getContainer(helper.getLevel());
                List<ServerSubLevel> bodies = placement.subLevelUuidMap().values().stream()
                        .map(id -> container.getSubLevel(id))
                        .filter(ServerSubLevel.class::isInstance)
                        .map(ServerSubLevel.class::cast)
                        .toList();
                placedBodies.addAll(bodies);

                List<BlockEntity> blockEntities = bodies.stream()
                        .flatMap(body -> body.getPlot().getLoadedChunks().stream())
                        .flatMap(holder -> holder.getChunk().getBlockEntities().values().stream())
                        .filter(blockEntity -> !blockEntity.isRemoved())
                        .toList();
                List<PhysicsBogeyBlockEntity> bogeys = blockEntities.stream()
                        .filter(PhysicsBogeyBlockEntity.class::isInstance)
                        .map(PhysicsBogeyBlockEntity.class::cast)
                        .toList();
                List<AutomaticCouplerBlockEntity> couplers = blockEntities.stream()
                        .filter(AutomaticCouplerBlockEntity.class::isInstance)
                        .map(AutomaticCouplerBlockEntity.class::cast)
                        .toList();
                List<AirBrakeBlockEntity> brakeHosts = blockEntities.stream()
                        .filter(AirBrakeBlockEntity.class::isInstance)
                        .map(AirBrakeBlockEntity.class::cast)
                        .toList();
                long poweredBogeys = bogeys.stream().filter(bogey -> !bogey.isUnpowered()).count();
                check(bogeys.size() == expectedBogeys, sampleName + " restores all blueprint bogeys");
                check(brakeHosts.size() == expectedBrakeHosts, sampleName + " restores all brake main units");

                List<TrainControlModule> controls = com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(helper.getLevel())
                        .stream().flatMap(panel -> panel.getModules().values().stream())
                        .filter(TrainControlModule.class::isInstance)
                        .map(TrainControlModule.class::cast)
                        .filter(control -> bodies.contains(com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(control)))
                        .toList();
                System.out.println("189_NOV8_SAMPLE_LOADED name=" + sampleName
                        + " bodies=" + bodies.size()
                        + " bogeys=" + bogeys.size()
                        + " poweredBogeys=" + poweredBogeys
                        + " brakeHosts=" + brakeHosts.size()
                        + " couplers=" + couplers.size()
                        + " sockets=" + com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(helper.getLevel())
                                .stream().flatMap(panel -> panel.getModules().values().stream())
                                .filter(module -> module instanceof com.shanhaii.dashpanels.reverser.content.CouplingSocketModule
                                        && bodies.contains(com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(module))).count()
                        + " trainControls=" + controls.size()
                        + " expectedBrakeHosts=" + expectedBrakeHosts);
                for (AutomaticCouplerBlockEntity coupler : couplers) {
                    System.out.println("189_NOV8_COUPLER name=" + sampleName + " local=" + coupler.getBlockPos()
                            + " facing=" + coupler.getFacing() + " partner=" + coupler.getCouplerPartner());
                }
                check(Files.readAllBytes(samplePath).length == original.length, sampleName + " sample remains unchanged");
            }

            PhysicalTraction.tick(helper.getLevel());
            int commandCount = 0;
            for (ServerSubLevel body : placedBodies) {
                for (var holder : body.getPlot().getLoadedChunks()) {
                    for (BlockEntity blockEntity : holder.getChunk().getBlockEntities().values()) {
                        if (blockEntity instanceof PhysicsBogeyBlockEntity bogey
                                && com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend.command(bogey, body) != null) {
                            commandCount++;
                        }
                    }
                }
            }
            boolean allPoweredBogeysCommanded = true;
            var commandSummaries = new ArrayList<String>();
            for (ServerSubLevel body : placedBodies) {
                var controls = com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(helper.getLevel())
                        .stream().flatMap(panel -> panel.getModules().values().stream())
                        .filter(TrainControlModule.class::isInstance)
                        .map(TrainControlModule.class::cast)
                        .filter(control -> com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(control) == body)
                        .toList();
                for (var holder : body.getPlot().getLoadedChunks()) {
                    for (BlockEntity blockEntity : holder.getChunk().getBlockEntities().values()) {
                        if (!(blockEntity instanceof PhysicsBogeyBlockEntity bogey) || bogey.isUnpowered()) continue;
                        var command = com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend.command(bogey, body);
                        if (command == null) {
                            allPoweredBogeysCommanded = false;
                            commandSummaries.add("missing:" + body.getUniqueId() + ":" + bogey.getBlockPos());
                        } else {
                            commandSummaries.add("request=" + command.request() + "/direction=" + command.direction()
                                    + "/mode=" + command.settings().mode() + "/axles=" + command.poweredAxles()
                                    + "/pressure=" + command.pressureValid());
                        }
                    }
                }
                for (TrainControlModule control : controls) {
                    var status = PhysicalTraction.status(control);
                    System.out.println("189_NOV8_TRACTION_STATUS body=" + body.getUniqueId()
                            + " status=" + status.message() + " request=" + status.tractionKN()
                            + " speedKmh=" + status.speedKmh());
                }
            }
            check(allPoweredBogeysCommanded, "every powered bogey in each imported 189 sample receives a SimuRail backend command");
            System.out.println("189_NOV8_TRACTION_SCAN bodies=" + placedBodies.size() + " bogeysWithCommands="
                    + commandCount + " poweredBogeyCommands=" + commandSummaries);
        } finally {
            var container = SubLevelContainer.getContainer(helper.getLevel());
            for (ServerSubLevel body : placedBodies) {
                if (container.getSubLevel(body.getUniqueId()) == body) {
                    container.removeSubLevel(body, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
                }
            }
        }
        helper.succeed();
    }
}
