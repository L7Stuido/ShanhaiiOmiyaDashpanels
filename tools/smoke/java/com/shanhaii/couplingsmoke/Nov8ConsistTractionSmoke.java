package com.shanhaii.couplingsmoke;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track.StraightTrackSegment;
import com.crystaelix.simurail.api.track.TrackSegment;
import com.shanhaii.dashpanels.reverser.content.CouplingEndpointReference;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlNetwork;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend;
import com.shanhaii.dashpanels.reverser.traction.TractionSettings;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("railbrakes_nov8_smoke")
@PrefixGameTestTemplate(false)
public final class Nov8ConsistTractionSmoke {
    private static final List<String> SAMPLE_ORDER = List.of(
            "189-tn-nov8.nbt", "189-mt-nov8.nbt", "189-t-nov8.nbt", "189-mt-nov8.nbt", "189-t-nov8.nbt",
            "189-mt-nov8.nbt", "189-t-nov8.nbt", "189-mt-nov8.nbt", "189-t-nov8.nbt");

    private record Vehicle(ServerSubLevel body, TrainControlModule control, moth.boxxed.panels.api.module.Module throttle,
                           moth.boxxed.panels.api.module.Module reverser, CabBindings.Cab cab,
                           List<PhysicsBogeyBlockEntity> bogeys, List<AirBrakeBlockEntity> brakes,
                           CouplingSocketModule frontSocket, CouplingSocketModule rearSocket) { }

    private record AxleAccess(Field speed, Field frame, Field trackSegment, Field queuedTractionForce,
                              Method updateTrackForces, TrackSegment track) { }

    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void nine_nov8_cars_receive_and_apply_full_simulation_traction(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        Path fixtureDirectory = Path.of(System.getProperty("railbrakes.nov8Fixtures"));
        Map<String, SableBlueprint> blueprints = new HashMap<>();
        List<Vehicle> vehicles = new ArrayList<>();
        var container = SubLevelContainer.getContainer(level);
        var bindings = CabBindings.get(level);
        try {
            int offset = 0;
            for (int index = 0; index < SAMPLE_ORDER.size(); index++) {
                String sampleName = SAMPLE_ORDER.get(index);
                SableBlueprint blueprint = blueprints.computeIfAbsent(sampleName, name -> {
                    try {
                        return loadBlueprint(fixtureDirectory.resolve(name));
                    } catch (Exception failure) {
                        throw new IllegalStateException("Could not read " + name, failure);
                    }
                });
                var origin = net.minecraft.world.phys.Vec3.atCenterOf(
                        helper.absolutePos(new BlockPos(offset, 12, 0)));
                offset += 48;
                var placement = SableBlueprintPlacer.place(level, blueprint, origin);
                check(placement.placedSubLevels() == 1, sampleName + " restores as one physical car");
                List<ServerSubLevel> bodies = placement.subLevelUuidMap().values().stream()
                        .map(container::getSubLevel)
                        .filter(ServerSubLevel.class::isInstance)
                        .map(ServerSubLevel.class::cast)
                        .toList();
                check(bodies.size() == 1, sampleName + " has one live Sable body");
                ServerSubLevel body = bodies.getFirst();

                var bodyPanels = CouplingPanels.loaded(level).stream()
                        .filter(panel -> panel.getModules().values().stream()
                                .anyMatch(module -> CouplingPanels.body(module) == body))
                        .toList();
                var controls = bodyPanels.stream().flatMap(panel -> panel.getModules().values().stream())
                        .filter(TrainControlModule.class::isInstance)
                        .map(TrainControlModule.class::cast)
                        .toList();
                check(controls.size() == 1, sampleName + " contains one total controller");
                TrainControlModule control = controls.getFirst();
                check(control.traction().full(), sampleName + " retains full-simulation traction settings");

                var localModules = bodyPanels.stream().flatMap(panel -> panel.getModules().values().stream()).toList();
                var throttle = PhysicalTraction.unique(localModules, PhysicalTraction::throttle, control.autoThrottle.get());
                var reverser = PhysicalTraction.unique(localModules,
                        module -> module instanceof com.shanhaii.dashpanels.reverser.content.KeyedReverserModule
                                || module instanceof com.shanhaii.dashpanels.reverser.content.ReverserControllerModule,
                        control.autoReverser.get());
                check(throttle != null && reverser != null, sampleName + " has powered cab controls");
                CouplingControls.command(throttle, 0);
                CouplingControls.command(reverser, 0);

                BlockPos panelLocal = control.getParentPos().subtract(body.getPlot().getCenterBlock());
                BlockPos seatLocal = panelLocal.offset(2, 2, 0);
                var embedded = body.getPlot().getEmbeddedLevelAccessor();
                if (!embedded.getBlockState(seatLocal).isAir()) seatLocal = panelLocal.offset(2, 2, 1);
                check(embedded.getBlockState(seatLocal).isAir(), sampleName + " has an unused cab seat position");
                embedded.setBlock(seatLocal, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:white_seat"))
                        .defaultBlockState(), 3);
                BlockPos seat = seatLocal.offset(body.getPlot().getCenterBlock());
                bindings.remove(seat);
                for (BlockPos cabPanel : List.of(control.getParentPos(), throttle.getParentPos(), reverser.getParentPos())
                        .stream().distinct().toList()) {
                    check(bindings.bind(level, seat, cabPanel), sampleName + " cab binds to panel " + cabPanel);
                }
                CabBindings.Cab cab = bindings.at(seat);
                check(cab != null, sampleName + " bound cab remains visible to the traction backend");
                cab.forward = Direction.NORTH;

                var bogeys = new ArrayList<PhysicsBogeyBlockEntity>();
                var brakes = new ArrayList<AirBrakeBlockEntity>();
                for (var holder : body.getPlot().getLoadedChunks()) {
                    for (var blockEntity : holder.getChunk().getBlockEntities().values()) {
                        if (blockEntity instanceof PhysicsBogeyBlockEntity bogey) bogeys.add(bogey);
                        if (blockEntity instanceof AirBrakeBlockEntity brake) {
                            brakes.add(brake);
                            brake.applyBaseState(850, 500, 0, 500);
                        }
                    }
                }
                check(bogeys.size() == 2 && bogeys.stream().noneMatch(PhysicsBogeyBlockEntity::isUnpowered),
                        sampleName + " has two powered SimuRail bogeys");
                check(!brakes.isEmpty(), sampleName + " has RailBrakes equipment");

                var front = CouplingSmoke.module(control.parentBlockEntity, ReverserModules.COUPLING_SOCKET.get(),
                        "nov8-front-" + index, 24);
                var rear = CouplingSmoke.module(control.parentBlockEntity, ReverserModules.COUPLING_SOCKET.get(),
                        "nov8-rear-" + index, 28);
                if (!vehicles.isEmpty()) {
                    var previousEnd = vehicles.getLast().rearSocket().port(0).worldPoint();
                    var currentEnd = front.port(0).worldPoint();
                    var direction = currentEnd.subtract(previousEnd);
                    if (direction.lengthSqr() < 1.0e-6) direction = new net.minecraft.world.phys.Vec3(1, 0, 0);
                    var targetEnd = previousEnd.add(direction.normalize().scale(28));
                    var correction = targetEnd.subtract(currentEnd);
                    body.logicalPose().position().add(correction.x, correction.y, correction.z);
                    body.updateLastPose();
                }
                vehicles.add(new Vehicle(body, control, throttle, reverser, cab, List.copyOf(bogeys),
                        List.copyOf(brakes), front, rear));
            }

            for (int index = 1; index < vehicles.size(); index++) {
                var rear = CouplingEndpointReference.of(vehicles.get(index - 1).rearSocket());
                var front = CouplingEndpointReference.of(vehicles.get(index).frontSocket());
                var rearPort = CouplingNetworkSavedData.resolvePort(level.getServer(), rear);
                var frontPort = CouplingNetworkSavedData.resolvePort(level.getServer(), front);
                double separation = rearPort == null || frontPort == null ? Double.NaN
                        : rearPort.worldPoint().distanceTo(frontPort.worldPoint());
                boolean connected = CouplingNetworkSavedData.connect(level, rear, front);
                CouplingExtensionsSmoke.check(connected, "189 trainline connects car " + (index - 1) + " to car " + index
                        + " rear=" + rear + " front=" + front + " resolved=" + (rearPort != null) + "/" + (frontPort != null)
                        + " open=" + (rearPort != null && rearPort.isCoverOpen()) + "/" + (frontPort != null && frontPort.isCoverOpen())
                        + " separation=" + separation);
            }

            var source = vehicles.getFirst();
            CabScopeSmoke.mode(level, helper.absolutePos(new BlockPos(1, 2, 4)), source.control(), 15);
            TrainControlNetwork.tick(level);
            check(source.control().status() == TrainControlModule.TRANSMITTING,
                    "lead TN cab takes train control before traction is applied: " + source.control().status());
            CouplingControls.command(source.reverser(), 1);
            CouplingControls.command(source.throttle(), 5);
            TrainControlNetwork.tick(level);

            int poweredBogeys = 0;
            List<String> summary = new ArrayList<>();
            for (int index = 0; index < vehicles.size(); index++) {
                var vehicle = vehicles.get(index);
                if (index > 0) check(vehicle.control().status() == TrainControlModule.RECEIVING,
                        "car " + index + " becomes a trainline receiver");
                var pressure = PhysicalTraction.pressures(vehicle.body());
                summary.add("car" + index + ":masters=" + pressure.masters() + "/pressure=" + pressure.valid()
                        + "/problem=" + pressure.problem());
                for (var bogey : vehicle.bogeys()) {
                    if (bogey.isUnpowered()) continue;
                    poweredBogeys++;
                    var command = SimurailTractionBackend.command(bogey, vehicle.body());
                    check(command != null && command.settings().full() && command.request() > .99
                                    && command.direction() == 1 && command.pressureValid(),
                            "powered car " + index + " receives the full five-notch command: " + command
                                    + " / status=" + PhysicalTraction.status(vehicle.control()).message());
                }
            }
            check(poweredBogeys == 18, "all 18 imported powered bogeys are included in the consist");

            var axleAccess = axleAccess(helper);
            int poweredAxles = 0;
            for (int index = 0; index < vehicles.size(); index++) {
                var vehicle = vehicles.get(index);
                for (var bogey : vehicle.bogeys()) {
                    if (bogey.isUnpowered()) continue;
                    var command = SimurailTractionBackend.command(bogey, vehicle.body());
                    for (boolean front : new boolean[]{true, false}) {
                        var axle = bogey.getAxle(front);
                        for (double speed : new double[]{0, 5.0 / 3.6}) {
                            var impulse = applyForce(axleAccess, vehicle.body(), bogey, axle, command, speed);
                            Vector3d direction = new Vector3d(command.forwardX(), command.forwardY(), command.forwardZ());
                            check(impulse.dot(direction) > 1.0e-8,
                                    "car " + index + " applies forward traction at " + speed * 3.6 + " km/h");
                        }
                        poweredAxles++;
                    }
                }
            }
            check(poweredAxles == 36, "all 36 powered axles apply traction at zero and 5 km/h");
            System.out.println("NOV8_NINE_CAR_TRACTION_VERIFIED cars=9 poweredBogeys=" + poweredBogeys
                    + " poweredAxles=" + poweredAxles + " cases=0kmh,5kmh " + summary);
        } finally {
            PhysicalTraction.clear();
            for (var vehicle : vehicles) {
                CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(vehicle.frontSocket()));
                bindings.remove(vehicle.cab().seat);
                if (container.getSubLevel(vehicle.body().getUniqueId()) == vehicle.body())
                    container.removeSubLevel(vehicle.body(), dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            }
        }
        helper.succeed();
    }

    private static SableBlueprint loadBlueprint(Path samplePath) throws Exception {
        byte[] original = java.nio.file.Files.readAllBytes(samplePath);
        try (var input = new BufferedInputStream(new ByteArrayInputStream(original))) {
            input.mark(2);
            boolean gzip = input.read() == 0x1f && input.read() == 0x8b;
            input.reset();
            try (var data = new DataInputStream(gzip ? new GZIPInputStream(input) : input)) {
                CompoundTag nbt = NbtIo.read(data, NbtAccounter.unlimitedHeap());
                // This traction test supplies its own trainline and cab inputs. The old DBS sidecar
                // contains references that are not present in the current mod set and would keep
                // the imported body behind the safety readiness barrier.
                nbt.getCompound("global_extra_data").remove("sable_schematic_api:drivebysable/cables");
                return SableBlueprint.load(nbt);
            }
        }
    }

    private static AxleAccess axleAccess(GameTestHelper helper) throws Exception {
        var speed = field(PhysicsBogeyAxle.class, "speed");
        var frame = field(PhysicsBogeyAxle.class, "bogeyForceFrame");
        var trackSegment = field(PhysicsBogeyAxle.class, "trackSegment");
        var queuedTractionForce = field(PhysicsBogeyAxle.class, "queuedTractionForce");
        var update = PhysicsBogeyAxle.class.getDeclaredMethod("updateTrackForces", ServerSubLevel.class, double.class);
        update.setAccessible(true);
        var start = new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 64, 0).in(helper.getLevel());
        var end = new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 64, -100).in(helper.getLevel());
        TrackSegment track = new StraightTrackSegment(start, end, 0, 0, false, false, new Vector3d(0, 1, 0),
                com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        return new AxleAccess(speed, frame, trackSegment, queuedTractionForce, update, track);
    }

    private static Vector3d applyForce(AxleAccess access, ServerSubLevel body, PhysicsBogeyBlockEntity bogey,
                                      PhysicsBogeyAxle axle, SimurailTractionBackend.Command command,
                                      double speed) throws Exception {
        access.speed().setDouble(axle, speed);
        access.trackSegment().set(axle, access.track());
        var frame = (Frame3d) access.frame().get(axle);
        frame.direction.set(command.forwardX(), command.forwardY(), command.forwardZ());
        frame.vertical.set(0, 1, 0);
        frame.position.set(bogey.getBlockPos().getX() + .5, bogey.getBlockPos().getY() + .5,
                bogey.getBlockPos().getZ() + .5);
        access.updateTrackForces().invoke(axle, body, .05);
        return new Vector3d((Vector3d) access.queuedTractionForce().get(axle));
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
