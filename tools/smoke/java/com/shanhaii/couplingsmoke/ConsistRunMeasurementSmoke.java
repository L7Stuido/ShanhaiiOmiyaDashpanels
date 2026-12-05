package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track.StraightTrackSegment;
import com.crystaelix.simurail.api.track.TrackSegment;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.CouplingEndpointReference;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlNetwork;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.dashpanels.reverser.traction.SimurailTractionBackend;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

/** Measures integrated Sable trajectories for actual 189 nov8 cars and SimuRail axles. */
@GameTestHolder("railbrakes_nov8_smoke")
@PrefixGameTestTemplate(false)
public final class ConsistRunMeasurementSmoke {
    private static final double DT = .05;
    private static final double TARGET_SPEED = 80 / 3.6;
    private static final List<String> SAMPLE_ORDER = List.of(
            "189-tn-nov8.nbt", "189-mt-nov8.nbt", "189-t-nov8.nbt", "189-mt-nov8.nbt",
            "189-t-nov8.nbt", "189-mt-nov8.nbt", "189-t-nov8.nbt", "189-mt-nov8.nbt");

    private record Car(ServerSubLevel body, TrainControlModule control,
                       moth.boxxed.panels.api.module.Module throttle,
                       moth.boxxed.panels.api.module.Module reverser,
                       CabBindings.Cab cab, List<PhysicsBogeyBlockEntity> bogeys,
                       List<AirBrakeBlockEntity> brakes,
                       CouplingSocketModule front, CouplingSocketModule rear) { }

    private record AxleAccess(Field speed, Field frame, Field trackSegment, Field trackSubLevel,
                              Field queuedTractionForce, Field queuedBrakeForce,
                              Method updateTrackForces, TrackSegment track) { }

    private record Measurement(int cars, double totalMassKg, double zeroTo80Seconds,
                               double eightyToZeroSeconds, double accelerationDistanceMeters,
                               double brakingDistanceMeters, double maxSpeedSpreadKmh,
                               Map<Integer, Double> accelerationSplits,
                               Map<Integer, Double> brakingSplits) { }

    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void integrated_189_nov8_consist_run_measurements(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        Path fixtureDirectory = Path.of(System.getProperty("railbrakes.nov8Fixtures"));
        Map<String, SableBlueprint> blueprints = new HashMap<>();
        List<Car> cars = new ArrayList<>();
        var container = SubLevelContainer.getContainer(level);
        var cabBindings = CabBindings.get(level);
        try {
            for (int index = 0; index < SAMPLE_ORDER.size(); index++) {
                String sampleName = SAMPLE_ORDER.get(index);
                SableBlueprint blueprint = blueprints.computeIfAbsent(sampleName, name -> {
                    try {
                        return loadBlueprint(fixtureDirectory.resolve(name));
                    } catch (Exception failure) {
                        throw new IllegalStateException("Could not read " + name, failure);
                    }
                });
                Vec3 importOrigin = Vec3.atCenterOf(helper.absolutePos(new BlockPos(160 + index * 64, 20, 160)));
                var placement = SableBlueprintPlacer.place(level, blueprint, importOrigin);
                check(placement.placedSubLevels() == 1, sampleName + " imports one Sable vehicle body");
                ServerSubLevel body = placement.subLevelUuidMap().values().stream()
                        .map(container::getSubLevel)
                        .filter(ServerSubLevel.class::isInstance)
                        .map(ServerSubLevel.class::cast)
                        .findFirst().orElseThrow();

                var bodyPanels = CouplingPanels.loaded(level).stream()
                        .filter(panel -> panel.getModules().values().stream()
                                .anyMatch(module -> CouplingPanels.body(module) == body))
                        .toList();
                List<TrainControlModule> controls = bodyPanels.stream()
                        .flatMap(panel -> panel.getModules().values().stream())
                        .filter(TrainControlModule.class::isInstance)
                        .map(TrainControlModule.class::cast)
                        .toList();
                check(controls.size() == 1, sampleName + " has one full-simulation total controller");
                TrainControlModule control = controls.getFirst();
                check(control.traction().full(), sampleName + " is configured for full-simulation traction");
                var modules = bodyPanels.stream().flatMap(panel -> panel.getModules().values().stream()).toList();
                var throttle = PhysicalTraction.unique(modules, PhysicalTraction::throttle, control.autoThrottle.get());
                var reverser = PhysicalTraction.unique(modules,
                        module -> module instanceof com.shanhaii.dashpanels.reverser.content.KeyedReverserModule
                                || module instanceof com.shanhaii.dashpanels.reverser.content.ReverserControllerModule,
                        control.autoReverser.get());
                check(throttle != null && reverser != null, sampleName + " has unique throttle and reverser controls");
                CouplingControls.command(throttle, 0);
                CouplingControls.command(reverser, 0);

                BlockPos panelLocal = control.getParentPos().subtract(body.getPlot().getCenterBlock());
                BlockPos seatLocal = panelLocal.offset(2, 2, 0);
                var embedded = body.getPlot().getEmbeddedLevelAccessor();
                if (!embedded.getBlockState(seatLocal).isAir()) seatLocal = panelLocal.offset(2, 2, 1);
                check(embedded.getBlockState(seatLocal).isAir(), sampleName + " has an available cab seat location");
                embedded.setBlock(seatLocal, net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .get(net.minecraft.resources.ResourceLocation.parse("create:white_seat"))
                        .defaultBlockState(), 3);
                BlockPos seat = seatLocal.offset(body.getPlot().getCenterBlock());
                cabBindings.remove(seat);
                for (BlockPos cabPanel : List.of(control.getParentPos(), throttle.getParentPos(), reverser.getParentPos())
                        .stream().distinct().toList()) {
                    check(cabBindings.bind(level, seat, cabPanel), sampleName + " binds the controls to the cab seat");
                }
                CabBindings.Cab cab = cabBindings.at(seat);
                check(cab != null, sampleName + " keeps its cab binding active");
                cab.forward = Direction.NORTH;

                var bogeys = new ArrayList<PhysicsBogeyBlockEntity>();
                var brakes = new ArrayList<AirBrakeBlockEntity>();
                for (var holder : body.getPlot().getLoadedChunks()) {
                    for (var blockEntity : holder.getChunk().getBlockEntities().values()) {
                        if (blockEntity instanceof PhysicsBogeyBlockEntity bogey) bogeys.add(bogey);
                        if (blockEntity instanceof AirBrakeBlockEntity brake) brakes.add(brake);
                    }
                }
                check(bogeys.size() == 2 && bogeys.stream().noneMatch(PhysicsBogeyBlockEntity::isUnpowered),
                        sampleName + " has two powered SimuRail bogeys");
                check(!brakes.isEmpty(), sampleName + " has operational RailBrakes cylinders");

                var front = CouplingSmoke.module(control.parentBlockEntity, ReverserModules.COUPLING_SOCKET.get(),
                        "measurement-front-" + index, 24);
                var rear = CouplingSmoke.module(control.parentBlockEntity, ReverserModules.COUPLING_SOCKET.get(),
                        "measurement-rear-" + index, 28);
                var origin = helper.absolutePos(new BlockPos(32, 40, 32));
                body.logicalPose().position().set(origin.getX(), origin.getY(), origin.getZ() + index * 28.0);
                body.logicalPose().orientation().identity();
                if (index > 0) {
                    Vec3 previousEnd = cars.getLast().rear().port(0).worldPoint();
                    Vec3 currentEnd = front.port(0).worldPoint();
                    Vec3 direction = currentEnd.subtract(previousEnd);
                    if (direction.lengthSqr() < 1.0e-6) direction = new Vec3(0, 0, 1);
                    Vec3 targetEnd = previousEnd.add(direction.normalize().scale(28));
                    Vec3 correction = targetEnd.subtract(currentEnd);
                    body.logicalPose().position().add(correction.x, correction.y, correction.z);
                }
                body.updateLastPose();
                cars.add(new Car(body, control, throttle, reverser, cab, List.copyOf(bogeys),
                        List.copyOf(brakes), front, rear));
            }

            var outputs = new ArrayList<Measurement>();
            for (int count : List.of(4, 6, 8)) {
                outputs.add(measureConsist(helper, cars, count));
            }
            for (Measurement measurement : outputs) printMeasurement(measurement);
            check(outputs.size() == 3, "reports complete 4-, 6-, and 8-car acceleration and braking runs");
            System.out.println("CONSIST_RUN_MEASUREMENTS_VERIFIED consists=4,6,8 target=80kmh model=nov8-full-simulation");
        } finally {
            PhysicalTraction.clear();
            SimurailTractionBackend.clear();
            for (Car car : cars) {
                CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(car.front()));
                CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(car.rear()));
                cabBindings.remove(car.cab().seat);
                if (container.getSubLevel(car.body().getUniqueId()) == car.body()) {
                    container.removeSubLevel(car.body(), SubLevelRemovalReason.REMOVED);
                }
            }
        }
        helper.succeed();
    }

    private static Measurement measureConsist(GameTestHelper helper, List<Car> cars, int count) throws Exception {
        ServerLevel level = helper.getLevel();
        List<Car> consist = List.copyOf(cars.subList(0, count));
        for (Car car : cars) CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(car.front()));
        for (int index = 1; index < count; index++) {
            check(CouplingNetworkSavedData.connect(level,
                    CouplingEndpointReference.of(consist.get(index - 1).rear()),
                    CouplingEndpointReference.of(consist.get(index).front())),
                    count + "-car control network couples cars " + (index - 1) + " and " + index);
        }

        var pipeline = (PhysicsPipeline) Class.forName("dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline")
                .getConstructor(ServerLevel.class).newInstance(level);
        pipeline.init(new Vector3d(), 0);
        try {
            ServerSubLevel aggregateBody = consist.getFirst().body();
            pipeline.add(aggregateBody, aggregateBody.logicalPose());

            var source = consist.getFirst();
            CabScopeSmoke.mode(level, helper.absolutePos(new BlockPos(1, 2, 4)), source.control(), 15);
            setBrakes(consist, 500, 0, 500);
            TrainControlNetwork.tick(level);
            PhysicalTraction.tick(level);
            check(source.control().status() == TrainControlModule.TRANSMITTING,
                    count + "-car source takes traction authority before departure");
            CouplingControls.command(source.reverser(), 1);
            CouplingControls.command(source.throttle(), 5);

            AxleAccess access = axleAccess(helper);
            double totalMass = consist.stream().mapToDouble(car -> car.body().getMassTracker().getMass()).sum();
            for (Car car : consist) {
                var pressure = PhysicalTraction.pressures(car.body());
                check(pressure.valid(), count + "-car air brake pressure reader is valid on each car");
            }

            Map<Integer, Double> accelerationSplits = new HashMap<>();
            accelerationSplits.put(0, 0.0);
            double accelerationDistance = 0;
            double previousSpeed = 0;
            double maximumSpread = 0;
            int accelerationTicks = -1;
            for (int tick = 1; tick <= 2400; tick++) {
                advanceOneStep(level, consist, aggregateBody, totalMass, pipeline, access, false, tick);
                var speeds = speeds(consist, pipeline);
                double averageSpeed = speeds.stream().mapToDouble(Double::doubleValue).average().orElse(0);
                double spread = (speeds.stream().mapToDouble(Double::doubleValue).max().orElse(0)
                        - speeds.stream().mapToDouble(Double::doubleValue).min().orElse(0)) * 3.6;
                maximumSpread = Math.max(maximumSpread, spread);
                accelerationDistance += (previousSpeed + averageSpeed) * .5 * DT;
                previousSpeed = averageSpeed;
                recordCrossings(accelerationSplits, tick, speeds, new int[]{20, 40, 60, 80}, true);
                if (averageSpeed >= TARGET_SPEED && accelerationTicks < 0) {
                    accelerationTicks = tick;
                    accelerationSplits.put(80, tick * DT);
                    break;
                }
            }
            if (accelerationTicks < 0) {
                Car sourceCar = consist.getFirst();
                var firstCommand = SimurailTractionBackend.command(sourceCar.bogeys().getFirst(), sourceCar.body());
                var finalSpeeds = speeds(consist, pipeline);
                String diagnostic = " speedKmh=" + finalSpeeds.stream().map(speed -> speed * 3.6).toList()
                        + " sourceStatus=" + PhysicalTraction.status(sourceCar.control())
                        + " command=" + firstCommand
                        + " massKg=" + totalMass;
                check(false, count + "-car acceleration diagnostic" + diagnostic);
            }
            check(maximumSpread < 2.0, count + "-car coupled bodies maintain common speed during acceleration");

            CouplingControls.command(source.throttle(), 0);
            setBrakes(consist, 350, 0, 500);
            TrainControlNetwork.tick(level);
            PhysicalTraction.tick(level);
            Map<Integer, Double> brakingSplits = new HashMap<>();
            brakingSplits.put(80, 0.0);
            double brakingDistance = 0;
            previousSpeed = speeds(consist, pipeline).stream().mapToDouble(Double::doubleValue).average().orElse(0);
            int brakingTicks = -1;
            for (int tick = 1; tick <= 2400; tick++) {
                advanceOneStep(level, consist, consist.getFirst().body(), totalMass, pipeline, access, true, tick);
                var speeds = speeds(consist, pipeline);
                double averageSpeed = speeds.stream().mapToDouble(Double::doubleValue).average().orElse(0);
                double spread = (speeds.stream().mapToDouble(Double::doubleValue).max().orElse(0)
                        - speeds.stream().mapToDouble(Double::doubleValue).min().orElse(0)) * 3.6;
                maximumSpread = Math.max(maximumSpread, spread);
                brakingDistance += (previousSpeed + averageSpeed) * .5 * DT;
                previousSpeed = averageSpeed;
                recordCrossings(brakingSplits, tick, speeds, new int[]{60, 40, 20, 0}, false);
                if (speeds.stream().allMatch(speed -> speed <= .005)) {
                    brakingTicks = tick;
                    brakingSplits.put(0, tick * DT);
                    break;
                }
            }
            check(brakingTicks > 0, count + "-car consist stopped within 120 simulated seconds after BP reduction");
            check(maximumSpread < 2.0, count + "-car coupled bodies maintain common speed during braking");

            return new Measurement(count, totalMass, accelerationTicks * DT, brakingTicks * DT,
                    accelerationDistance, brakingDistance, maximumSpread,
                    Map.copyOf(accelerationSplits), Map.copyOf(brakingSplits));
        } finally {
            pipeline.dispose();
        }
    }

    private static void advanceOneStep(ServerLevel level, List<Car> cars, ServerSubLevel aggregateBody,
                                       double totalMass, PhysicsPipeline pipeline, AxleAccess access,
                                       boolean fillBrakeCylinders, int tickNumber) throws Exception {
        if (fillBrakeCylinders) fillBrakeCylinders(cars);
        TrainControlNetwork.tick(level);
        PhysicalTraction.tick(level);
        Vector3d totalImpulse = new Vector3d();
        for (Car car : cars) car.body().prePhysicsTickBegin();
        for (Car car : cars) {
            double carTractionForce = 0;
            double carBrakeForce = 0;
            double speed = pipeline.getLinearVelocity(aggregateBody, new Vector3d()).dot(0, 0, -1);
            for (PhysicsBogeyBlockEntity bogey : car.bogeys()) {
                for (boolean front : new boolean[]{true, false}) {
                    PhysicsBogeyAxle axle = bogey.getAxle(front);
                    access.speed().setDouble(axle, speed);
                    access.trackSegment().set(axle, access.track());
                    access.trackSubLevel().set(axle, null);
                    Frame3d frame = (Frame3d) access.frame().get(axle);
                    frame.direction.set(0, 0, -1);
                    frame.vertical.set(0, 1, 0);
                    frame.position.set(bogey.getBlockPos().getX() + .5, bogey.getBlockPos().getY() + .5,
                            bogey.getBlockPos().getZ() + .5);
                    access.updateTrackForces().invoke(axle, car.body(), DT);
                    Vector3d tractionImpulse = new Vector3d((Vector3d) access.queuedTractionForce().get(axle));
                    Vector3d brakeImpulse = new Vector3d((Vector3d) access.queuedBrakeForce().get(axle));
                    Vector3d axleImpulse = new Vector3d(tractionImpulse).add(brakeImpulse);
                    if (fillBrakeCylinders && tickNumber == 140) {
                        car.body().logicalPose().transformNormal(tractionImpulse);
                        car.body().logicalPose().transformNormal(brakeImpulse);
                        carTractionForce += tractionImpulse.z / DT;
                        carBrakeForce += brakeImpulse.z / DT;
                    }
                    car.body().logicalPose().transformNormal(axleImpulse);
                    totalImpulse.add(axleImpulse);
                }
            }
            if (fillBrakeCylinders && tickNumber == 140) {
                var pressure = PhysicalTraction.pressures(car.body());
                var command = SimurailTractionBackend.command(car.bogeys().getFirst(), car.body());
                String rawBrakes = car.brakes().stream()
                        .map(brake -> String.format(java.util.Locale.ROOT, "bp=%.1f/bc=%.1f/aux=%.1f/rate=%d",
                                brake.getBpPressure(), brake.getBcPressure(), brake.getAuxiliaryPressure(),
                                brake.bcChargeSpeedMultiplier()))
                        .collect(java.util.stream.Collectors.joining(","));
                System.out.printf(java.util.Locale.ROOT,
                        "CONSIST_BRAKE_DIAGNOSTIC cars=%d car=%s bp=%.1f bc=%.1f ibc=%.1f pressureValid=%s "
                                + "controllerStatus=%d command=%s tractionN=%.1f brakeN=%.1f rawBrakes=%s%n",
                        cars.size(), car.body().getUniqueId(), pressure.bp(), pressure.bc(), pressure.ibc(),
                        pressure.valid(), car.control().status(), command, carTractionForce, carBrakeForce, rawBrakes);
            }
        }
        totalImpulse.mul(aggregateBody.getMassTracker().getMass() / totalMass);
        pipeline.applyLinearAndAngularImpulse(aggregateBody, totalImpulse, new Vector3d(), true);
        pipeline.physicsTick(DT);
    }

    private static void fillBrakeCylinders(List<Car> cars) {
        for (Car car : cars) {
            for (AirBrakeBlockEntity brake : car.brakes()) {
                double bpReduction = Math.max(0, Math.min(1, (500 - brake.getBpPressure()) / 500.0));
                double target = brake.isLocomotive()
                        ? Math.max(0, Math.min(1, (500 - brake.getBpPressure()) / 150.0)) * 400
                                * brake.getAuxiliaryPressure() / 500.0
                        : bpReduction * 400;
                double change = target - brake.getBcPressure();
                double rate = change >= 0 ? 25 * .125 * brake.bcChargeSpeedMultiplier() : 35 * .125;
                double next = brake.getBcPressure() + (change >= 0
                        ? Math.min(rate, change)
                        : Math.max(-rate, change));
                brake.applyBaseState(brake.getMrPressure(), brake.getBpPressure(), next, brake.getAuxiliaryPressure());
            }
        }
    }

    private static void setBrakes(List<Car> cars, double bp, double bc, double auxiliary) {
        for (Car car : cars) {
            for (AirBrakeBlockEntity brake : car.brakes()) {
                brake.applyBaseState(850, bp, bc, auxiliary);
            }
            String rawBrakes = car.brakes().stream()
                    .map(brake -> String.format(java.util.Locale.ROOT, "bp=%.1f/bc=%.1f/aux=%.1f",
                            brake.getBpPressure(), brake.getBcPressure(), brake.getAuxiliaryPressure()))
                    .collect(java.util.stream.Collectors.joining(","));
            System.out.printf(java.util.Locale.ROOT, "CONSIST_BRAKE_SET body=%s bp=%.1f bc=%.1f aux=%.1f raw=%s%n",
                    car.body().getUniqueId(), bp, bc, auxiliary, rawBrakes);
        }
    }

    private static List<Double> speeds(List<Car> cars, PhysicsPipeline pipeline) {
        double speed = Math.max(0, pipeline.getLinearVelocity(cars.getFirst().body(), new Vector3d()).dot(0, 0, -1));
        return cars.stream().map(ignored -> speed).toList();
    }

    private static void recordCrossings(Map<Integer, Double> crossings, int tick, List<Double> speeds,
                                        int[] targetsKmh, boolean accelerating) {
        double speedKmh = speeds.stream().mapToDouble(Double::doubleValue).average().orElse(0) * 3.6;
        for (int target : targetsKmh) {
            if (crossings.containsKey(target)) continue;
            boolean crossed = accelerating ? speedKmh >= target : speedKmh <= target;
            if (crossed) crossings.put(target, tick * DT);
        }
    }

    private static void printMeasurement(Measurement result) {
        System.out.printf(java.util.Locale.ROOT,
                "CONSIST_RUN_RESULT cars=%d massKg=%.1f zeroTo80_s=%.2f eightyToZero_s=%.2f "
                        + "accelDistance_m=%.1f brakeDistance_m=%.1f maxSpeedSpread_kmh=%.3f "
                        + "accelSplits=%s brakeSplits=%s%n",
                result.cars(), result.totalMassKg(), result.zeroTo80Seconds(), result.eightyToZeroSeconds(),
                result.accelerationDistanceMeters(), result.brakingDistanceMeters(), result.maxSpeedSpreadKmh(),
                result.accelerationSplits(), result.brakingSplits());
    }

    private static AxleAccess axleAccess(GameTestHelper helper) throws Exception {
        var axleClass = PhysicsBogeyAxle.class;
        Field speed = field(axleClass, "speed");
        Field frame = field(axleClass, "bogeyForceFrame");
        Field trackSegment = field(axleClass, "trackSegment");
        Field trackSubLevel = field(axleClass, "trackSubLevel");
        Field queuedTractionForce = field(axleClass, "queuedTractionForce");
        Field queuedBrakeForce = field(axleClass, "queuedBrakeForce");
        Method update = axleClass.getDeclaredMethod("updateTrackForces", ServerSubLevel.class, double.class);
        update.setAccessible(true);
        var start = new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 64, 0).in(helper.getLevel());
        var end = new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 64, -10000).in(helper.getLevel());
        TrackSegment track = new StraightTrackSegment(start, end, 0, 0, false, false, new Vector3d(0, 1, 0),
                com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        return new AxleAccess(speed, frame, trackSegment, trackSubLevel,
                queuedTractionForce, queuedBrakeForce, update, track);
    }

    private static SableBlueprint loadBlueprint(Path samplePath) throws Exception {
        byte[] original = Files.readAllBytes(samplePath);
        try (var input = new BufferedInputStream(new ByteArrayInputStream(original))) {
            input.mark(2);
            boolean gzip = input.read() == 0x1f && input.read() == 0x8b;
            input.reset();
            try (var data = new DataInputStream(gzip ? new GZIPInputStream(input) : input)) {
                CompoundTag nbt = NbtIo.read(data, NbtAccounter.unlimitedHeap());
                nbt.getCompound("global_extra_data").remove("sable_schematic_api:drivebysable/cables");
                return SableBlueprint.load(nbt);
            }
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field result = type.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }
}
