package com.shanhaii.couplingsmoke;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track.StraightTrackSegment;
import com.crystaelix.simurail.api.track.TrackSegment;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.CouplingEndpointReference;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlNetwork;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend;
import com.shanhaii.dashpanels.reverser.traction.TractionSettings;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;

import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;


@GameTestHolder("traction_receiver_smoke")
@PrefixGameTestTemplate(false)
public class ReceiverTractionSmoke {
    private record Vehicle(ServerSubLevel body, CabScopeSmoke.End cab, List<PhysicsBogeyBlockEntity> bogeys,
                           CouplingSocketModule rearSocket, CouplingSocketModule frontSocket) {}

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nine_vehicle_full_simulation_delivers_traction_at_zero_and_five_kmh(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var vehicles = new ArrayList<Vehicle>();
        var settings = new TractionSettings(TractionSettings.Mode.FULL, 6400, 300, 180, 160, 2.5, .24, 1);

        try {
            for (int index = 0; index < 9; index++) {
                var body = CouplingSmoke.body(helper, 2 + index * 6);
                var world = body.getPlot().getEmbeddedLevelAccessor();
                var cab = CabScopeSmoke.end(level, body, index % 2, Direction.NORTH);
                cab.controller().traction(settings);
                world.setBlock(new BlockPos(3, 1, 0), BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("railbrakes:l_air_mv")).defaultBlockState(), 3);
                var brakeMaster = world.getBlockEntity(new BlockPos(3, 1, 0));
                brakeMaster.getClass().getMethod("applyBaseState", double.class, double.class, double.class, double.class)
                        .invoke(brakeMaster, 850.0, 500.0, 0.0, 500.0);

                var bogeys = new ArrayList<PhysicsBogeyBlockEntity>();
                for (int x : new int[]{4, 5}) {
                    world.setBlock(new BlockPos(x, 0, 0), BuiltInRegistries.BLOCK
                            .get(ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState(), 3);
                    bogeys.add((PhysicsBogeyBlockEntity) world.getBlockEntity(new BlockPos(x, 0, 0)));
                }

                var rearSocket = CouplingSmoke.module(cab.panel(), ReverserModules.COUPLING_SOCKET.get(), "trainline-rear", 12);
                var frontSocket = CouplingSmoke.module(cab.panel(), ReverserModules.COUPLING_SOCKET.get(), "trainline-front", 16);
                if (!vehicles.isEmpty()) {
                    var previous = vehicles.getLast().frontSocket();
                    CouplingExtensionsSmoke.check(CouplingNetworkSavedData.connect(level,
                                    CouplingEndpointReference.of(previous), CouplingEndpointReference.of(rearSocket)),
                            "vehicle " + index + " connects to the preceding trainline");
                }
                vehicles.add(new Vehicle(body, cab, bogeys, rearSocket, frontSocket));
            }

            var source = vehicles.getFirst().cab();
            CabScopeSmoke.mode(level, helper.absolutePos(new BlockPos(1, 2, 4)), source.controller(), 15);
            TrainControlNetwork.tick(level);
            CouplingControls.command(source.reverser(), 1);
            CouplingControls.command(source.power(), 5);
            TrainControlNetwork.tick(level);

            CouplingExtensionsSmoke.check(source.controller().status() == TrainControlModule.TRANSMITTING,
                    "head vehicle becomes the only active transmitter: status=" + source.controller().status()
                            + ", switch=" + source.controller().isTransmitter() + ", cab=" + PhysicalTraction.cab(source.controller())
                            + ", view=" + TrainControlNetwork.view(level, source.controller())
                            + ", links=" + CouplingNetworkSavedData.links(level).size());
            for (int index = 1; index < vehicles.size(); index++) {
                CouplingExtensionsSmoke.check(vehicles.get(index).cab().controller().status() == TrainControlModule.RECEIVING,
                        "vehicle " + index + " enters receiving state");
            }

            PhysicalTraction.tick(level);
            for (int index = 0; index < vehicles.size(); index++) {
                var vehicle = vehicles.get(index);
                for (var bogey : vehicle.bogeys()) {
                    var command = SimurailTractionBackend.command(bogey, vehicle.body());
                    CouplingExtensionsSmoke.check(command != null && command.request() == 1 && command.direction() == 1,
                            "vehicle " + index + " receives full five-notch traction: " + command);
                }
            }

            var axleAccess = axleAccess(helper);
            for (var vehicle : vehicles) {
                for (var bogey : vehicle.bogeys()) {
                    for (boolean front : new boolean[]{true, false}) {
                        var axle = bogey.getAxle(front);
                        var impulse = applyForce(axleAccess, vehicle.body(), bogey, axle, 0);
                        CouplingExtensionsSmoke.check(impulse.z < 0,
                                "zero-speed powered axle in the nine-vehicle consist receives forward force: " + impulse);
                    }
                }
            }

            for (var vehicle : vehicles) {
                for (var bogey : vehicle.bogeys()) {
                    for (boolean front : new boolean[]{true, false}) {
                        var axle = bogey.getAxle(front);
                        var impulse = applyForce(axleAccess, vehicle.body(), bogey, axle, 5.0 / 3.6);
                        CouplingExtensionsSmoke.check(impulse.z < 0,
                                "a consist already moving at 5 km/h continues receiving forward force: " + impulse);
                    }
                }
            }

            long boundCabs = vehicles.stream().filter(vehicle -> PhysicalTraction.cab(vehicle.cab().controller()) != null).count();
            CouplingExtensionsSmoke.check(boundCabs == 9, "all nine vehicles keep their bound driving seats");
            System.out.println("NINE_VEHICLE_TRACTION_VERIFIED vehicles=9 poweredBogeys=18 boundCabs=" + boundCabs + " cases=0kmh,5kmh fiveNotches=5/5");
        } finally {
            PhysicalTraction.clear();
            var bindings = com.shanhaii.omiyadashpanels.cab.CabBindings.get(level);
            for (var vehicle : vehicles) {
                for (var cab : List.copyOf(bindings.all())) {
                    if (vehicle.body().getUniqueId().equals(cab.body)) bindings.remove(cab.seat);
                }
                dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(vehicle.body(),
                        dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            }
        }
        helper.succeed();
    }

    private record AxleAccess(Field speed, Field frame, Field trackSegment, Field queuedTractionForce,
                              Method updateTrackForces, TrackSegment track) {}

    private static AxleAccess axleAccess(GameTestHelper helper) throws Exception {
        var axleClass = PhysicsBogeyAxle.class;
        var speed = field(axleClass, "speed");
        var frame = field(axleClass, "bogeyForceFrame");
        var trackSegment = field(axleClass, "trackSegment");
        var queuedTractionForce = field(axleClass, "queuedTractionForce");
        var updateTrackForces = axleClass.getDeclaredMethod("updateTrackForces", ServerSubLevel.class, double.class);
        updateTrackForces.setAccessible(true);

        var start = new TrackNodeLocation(0, 64, 0).in(helper.getLevel());
        var end = new TrackNodeLocation(0, 64, -100).in(helper.getLevel());
        TrackSegment track = new StraightTrackSegment(start, end, 0, 0, false, false, new Vector3d(0, 1, 0), TrackMaterial.ANDESITE);
        return new AxleAccess(speed, frame, trackSegment, queuedTractionForce, updateTrackForces, track);
    }

    private static Vector3d applyForce(AxleAccess access, ServerSubLevel body, PhysicsBogeyBlockEntity bogey,
                                       PhysicsBogeyAxle axle, double speed) throws Exception {
        access.speed().setDouble(axle, speed);
        access.trackSegment().set(axle, access.track());
        var frame = (Frame3d) access.frame().get(axle);
        frame.direction.set(0, 0, -1);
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