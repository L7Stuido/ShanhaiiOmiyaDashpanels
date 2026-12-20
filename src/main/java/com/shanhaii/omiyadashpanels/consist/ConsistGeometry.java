package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.survival.BlueprintPlacementPlan;
import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Coordinates are in metres. Positive RailX mileage points out of car 1. */
public final class ConsistGeometry {
    private static final double RAIL_HEIGHT = 13.0 / 16;
    private static final double JOINT_INSET = 7.0 / 16;
    private static final double TOLERANCE = 0.0001;
    private static final String OFFSET = "simurail_brake_weakener_coupler_offset_";

    private ConsistGeometry() {}

    private record Hook(Vector3d joint, Direction facing, double reach) {
        Vector3d face() {
            return new Vector3d(joint).fma(reach, axis(facing));
        }
    }

    private record End(Vector3d bogey, Hook hook, double overhang) {}

    private record Car(SableBlueprint.SubLevelData body, End front, End rear, double span,
                       List<Vector3d> bogeys) {
        Car flipped() {
            return new Car(body, rear, front, span, bogeys.reversed());
        }
    }

    public static JsonObject describe(SableBlueprint blueprint) {
        Car car = measure(blueprint);
        JsonObject result = new JsonObject();
        result.addProperty("length", car.front.overhang + car.span + car.rear.overhang);
        result.addProperty("frontOverhang", car.front.overhang);
        result.addProperty("rearOverhang", car.rear.overhang);
        result.addProperty("bogeySpan", car.span);
        result.addProperty("bogeyCount", car.bogeys.size());
        result.addProperty("frontFacing", car.front.hook.facing.getName());
        result.add("desks", desks(car));
        return result;
    }

    // SimurailPositionProvider projects the centre of the panel block, then
    // advances by the controller offset in the direction of travel.
    private static JsonArray desks(Car car) {
        JsonArray result = new JsonArray();
        Vector3d forward = axis(car.front.hook.facing);
        for (var block : car.body.blocks()) {
            if (!block.hasBlockEntityData()) continue;
            var tag = car.body.blockEntities().get(block.blockEntityDataId());
            var modules = tag.getList("modules", Tag.TAG_COMPOUND);
            for (int i = 0; i < modules.size(); i++) {
                var module = modules.getCompound(i);
                if (!"reverser_addon:train_control".equals(module.getString("type"))) continue;
                var pos = block.localPos();
                var center = new Vector3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
                double distance = car.front.overhang + new Vector3d(car.front.bogey).sub(center).dot(forward);
                double offset = module.contains("vehicle_parameters", Tag.TAG_COMPOUND)
                        ? module.getCompound("vehicle_parameters").getDouble("front_offset")
                        : module.getCompound("config").getCompound("front_offset").getDouble("value");
                var desk = new JsonObject();
                desk.addProperty("fromFront", distance);
                desk.addProperty("offset", Double.isFinite(offset) ? offset : 0);
                double rear = module.getDouble("rear_offset");
                if (module.contains("rear_offset", Tag.TAG_ANY_NUMERIC) && Double.isFinite(rear))
                    desk.addProperty("rearOffset", rear);
                desk.addProperty("name", module.getString("name"));
                desk.addProperty("steam", module.contains("steam", Tag.TAG_COMPOUND));
                result.add(desk);
            }
        }
        return result;
    }

    private static Vector3d axis(Direction direction) {
        return new Vector3d(direction.getStepX(), 0, direction.getStepZ());
    }

    private static double value(CompoundTag tag, String key, double fallback) {
        if (!tag.contains(key)) return fallback;
        if (!tag.contains(key, Tag.TAG_ANY_NUMERIC) || !Double.isFinite(tag.getDouble(key))) {
            throw new IllegalArgumentException("车钩参数无效 " + key);
        }
        return tag.getDouble(key);
    }

    private static Hook hook(SableBlueprint.SubLevelData body, SableBlueprint.BlockData block,
                             Vector3d center, Direction facing) {
        CompoundTag data = new CompoundTag();
        if (block.hasBlockEntityData()) {
            int index = block.blockEntityDataId();
            if (index < 0 || index >= body.blockEntities().size()) {
                throw new IllegalArgumentException("车钩方块实体索引无效");
            }
            data = body.blockEntities().get(index);
        }
        double reach = value(data, "coupler_length", 15.0 / 16);
        if (reach < JOINT_INSET || reach > 31.0 / 16) throw new IllegalArgumentException("车钩长度超出范围");
        Vector3d pivot = center.add(value(data, OFFSET + "x", 0), value(data, OFFSET + "y", 0),
                value(data, OFFSET + "z", 0)).fma(-JOINT_INSET, axis(facing));
        return new Hook(pivot, facing, reach);
    }

    private static End end(Vector3d bogey, List<Hook> hooks, Direction facing) {
        Vector3d outward = axis(facing);
        Hook hook = hooks.stream().filter(h -> h.facing == facing)
                .max(Comparator.comparingDouble(h -> h.face().dot(outward)))
                .orElseThrow(() -> new IllegalArgumentException("缺少朝外的车钩 " + facing.getName()));
        double distance = hook.face().sub(bogey).dot(outward);
        if (!Double.isFinite(distance) || distance < 0) throw new IllegalArgumentException("车钩面位于转向架内侧");
        return new End(bogey, hook, distance);
    }

    private static Car measure(SableBlueprint blueprint) {
        if (blueprint == null || blueprint.isEmpty()) throw new IllegalArgumentException("车辆蓝图为空");
        List<Vector3d> bogeys = new ArrayList<>();
        List<Hook> hooks = new ArrayList<>();
        SableBlueprint.SubLevelData chassis = null;
        for (var body : blueprint.subLevels()) {
            for (var block : body.blocks()) {
                int id = block.paletteId();
                if (id < 0 || id >= body.blockPalette().size() || !body.isPaletteAvailable(id)) {
                    throw new IllegalArgumentException("车辆存在无法解析的方块，调色板编号 " + id);
                }
                var state = body.blockPalette().get(id);
                var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                if (!key.getNamespace().equals("simurail")) continue;
                boolean bogey = key.getPath().equals("physics_bogey");
                if (!bogey && !key.getPath().equals("automatic_coupler")) continue;
                if (chassis != null && chassis != body) throw new IllegalArgumentException("单节蓝图的走行架与车钩跨越多个刚体");
                chassis = body;
                var pos = block.localPos();
                Vector3d center = new Vector3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
                if (bogey) {
                    bogeys.add(center);
                } else {
                    Direction facing = state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                            .or(() -> state.getOptionalValue(BlockStateProperties.FACING))
                            .orElseThrow(() -> new IllegalArgumentException("车钩缺少朝向"));
                    hooks.add(hook(body, block, center, facing));
                }
            }
        }
        if (bogeys.size() < 2) throw new IllegalArgumentException("单节蓝图至少需要两个转向架");
        // Assembly projects face north. East-west legacy saves use west as the reference end.
        Vector3d first = bogeys.getFirst();
        boolean alongZ = bogeys.stream().anyMatch(p -> p.z != first.z);
        Direction front = alongZ ? Direction.NORTH : Direction.WEST;
        Vector3d forward = axis(front);
        bogeys.sort(Comparator.comparingDouble(p -> -p.dot(forward)));
        double last = Double.NEGATIVE_INFINITY;
        for (Vector3d bogey : bogeys) {
            double station = -bogey.dot(forward);
            if (station <= last || bogey.y != first.y || (alongZ ? bogey.x != first.x : bogey.z != first.z)) {
                throw new IllegalArgumentException("转向架中心重复或未在同一纵轴上");
            }
            last = station;
        }
        End head = end(bogeys.getFirst(), hooks, front);
        End tail = end(bogeys.getLast(), hooks, front.getOpposite());
        return new Car(chassis, head, tail, head.bogey.distance(tail.bogey), List.copyOf(bogeys));
    }

    // Photomancy teleports the recomputed centre of mass after installing the blocks.
    // Reproduce Sable's first mass pass in blueprint coordinates, without filling the bounding box.
    private static Vector3d pivot(SableBlueprint.SubLevelData body) {
        var world = EmptyBlockGetter.INSTANCE;
        double total = 0;
        Vector3d sum = new Vector3d();
        for (var block : body.blocks()) {
            var pos = block.localPos();
            var state = body.blockPalette().get(block.paletteId());
            double mass = PhysicsBlockPropertyHelper.getMass(world, pos, state);
            if (mass <= 0) continue;
            var center = MassTracker.BLOCK_CENTER_OF_MASS.apply(world, state);
            sum.fma(mass, new Vector3d(pos.getX(), pos.getY(), pos.getZ()).add(center));
            total += mass;
        }
        if (!(total > 0) || !sum.isFinite()) throw new IllegalArgumentException("无法确定车辆刚体质心");
        return sum.div(total);
    }

    private record Point(Vector3d position, Vector3d tangent, Vector3d up) {}
    private record Placement(Quaterniond rotation, Vector3d front, Vector3d frontJoint, Vector3d rearJoint) {}

    private static Vector3d unit(Vector3d v) {
        if (!Double.isFinite(v.lengthSquared()) || v.lengthSquared() < 1e-12) {
            throw new IllegalArgumentException("轨道方向或法向无效");
        }
        return v.normalize();
    }

    private static double number(JsonObject obj, String name) {
        JsonElement value = obj.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !Double.isFinite(value.getAsDouble())) throw new IllegalArgumentException("缺少有效坐标 " + name);
        return value.getAsDouble();
    }

    private static Vector3d vector(JsonObject obj, String prefix) {
        return new Vector3d(number(obj, prefix + "x"), number(obj, prefix + "y"), number(obj, prefix + "z"));
    }

    private static List<Point> sample(ServerLevel level, JsonObject anchor, double[] stations) {
        JsonArray distances = new JsonArray();
        for (double station : stations) distances.add(-station);
        anchor.add("distances", distances);
        try {
            Class<?> api = Class.forName("com.omiyaplus.railx.api.ConsistRailPath");
            Object raw = api.getMethod("sample", Level.class, String.class).invoke(null, level, anchor.toString());
            JsonObject result = JsonParser.parseString((String) raw).getAsJsonObject();
            if (!result.has("ok") || !result.get("ok").getAsBoolean()) {
                for (String key : List.of("reason", "message", "error")) {
                    if (result.has(key) && result.get(key).isJsonPrimitive()) {
                        throw new IllegalArgumentException("沿轨定位失败，" + result.get(key).getAsString());
                    }
                }
                throw new IllegalArgumentException("沿轨定位失败，请核对股道与可用长度");
            }
            JsonArray points = result.getAsJsonArray("points");
            if (points == null || points.size() != stations.length) throw new IllegalArgumentException("轨道采样点数不符");
            List<Point> path = new ArrayList<>(points.size());
            for (JsonElement element : points) {
                JsonObject point = element.getAsJsonObject();
                Vector3d tangent = unit(vector(point, "d"));
                Vector3d up = vector(point, "u");
                unit(up.fma(-up.dot(tangent), tangent));
                path.add(new Point(vector(point, "").fma(RAIL_HEIGHT, up), tangent, up));
            }
            return path;
        } catch (InvocationTargetException e) {
            throw new IllegalArgumentException("轨网采样失败，" + e.getCause().getMessage(), e.getCause());
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalArgumentException("请安装提供整列轨道采样接口的 RailX 附属", e);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("轨网返回的采样数据无效", e);
        }
    }

    private static Placement align(Car car, Point front, Point rear) {
        Vector3d forward = unit(new Vector3d(front.position).sub(rear.position));
        if (forward.dot(front.tangent) <= 0 || forward.dot(rear.tangent) <= 0) {
            throw new IllegalArgumentException("架间轨道折返，无法确定车体方向");
        }
        Vector3d up = new Vector3d(front.up).add(rear.up);
        unit(up.fma(-up.dot(forward), forward));
        Quaterniond rotation = new Quaterniond().lookAlong(forward, up).conjugate()
                .mul(new Quaterniond().lookAlong(axis(car.front.hook.facing), new Vector3d(0, 1, 0)));
        Vector3d origin = new Vector3d(front.position).sub(rotation.transform(new Vector3d(car.front.bogey)));
        return new Placement(rotation, front.position,
                rotation.transform(new Vector3d(car.front.hook.joint)).add(origin),
                rotation.transform(new Vector3d(car.rear.hook.joint)).add(origin));
    }

    private static BlueprintPlacementPlan placement(SableBlueprint blueprint, Car car, Placement pose, Vector3d center) {
        Vector3d position = pose.rotation.transform(new Vector3d(center).sub(car.front.bogey)).add(pose.front);
        Quaterniond orientation = new Quaterniond(pose.rotation);
        if (blueprint.subLevels().size() > 1) {
            // forPose takes the canonical basis even if a smaller body carries the running gear.
            Pose3d identity = new Pose3d(new Vector3d(), new Quaterniond(), new Vector3d(), new Vector3d(1));
            Pose3d relative = BlueprintPlacementPlan.forPose(blueprint, identity).pose(car.body);
            orientation.mul(new Quaterniond(relative.orientation()).invert());
            position.sub(orientation.transform(new Vector3d(relative.position())));
        }
        return BlueprintPlacementPlan.forPose(blueprint,
                new Pose3d(position, orientation, new Vector3d(), new Vector3d(1)));
    }

    public static List<BlueprintPlacementPlan> plan(ServerLevel level, List<SableBlueprint> blueprints, JsonObject spec) {
        if (level == null) throw new IllegalArgumentException("缺少放车所在的服务端世界");
        if (spec == null || blueprints == null || blueprints.isEmpty()
                || !spec.has("cars") || !spec.get("cars").isJsonArray()
                || blueprints.size() != spec.getAsJsonArray("cars").size()) {
            throw new IllegalArgumentException("编组车位与蓝图数量不符");
        }
        JsonObject anchor = new JsonObject();
        for (String field : List.of("x", "y", "z")) anchor.addProperty(field, number(spec, field));
        Vector3d direction = unit(new Vector3d(number(spec, "dx"), 0, number(spec, "dz")));
        anchor.addProperty("dx", direction.x);
        anchor.addProperty("dz", direction.z);

        Map<SableBlueprint, Car> dimensions = new IdentityHashMap<>();
        List<Car> cars = new ArrayList<>();
        for (int i = 0; i < blueprints.size(); i++) {
            JsonElement element = spec.getAsJsonArray("cars").get(i);
            if (!element.isJsonObject()) throw new IllegalArgumentException("第 " + (i + 1) + " 车参数无效");
            JsonElement reverse = element.getAsJsonObject().get("reverse");
            if (reverse != null && (!reverse.isJsonPrimitive() || !reverse.getAsJsonPrimitive().isBoolean())) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 车翻转标记无效");
            }
            try {
                Car car = dimensions.computeIfAbsent(blueprints.get(i), ConsistGeometry::measure);
                cars.add(reverse != null && reverse.getAsBoolean() ? car.flipped() : car);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 车，" + error.getMessage(), error);
            }
        }

        // Alternate rigid bogey chords with articulated coupler links. Solve all cars in one
        // RailX request per iteration so a straight consist needs only one graph traversal.
        double[] stations = new double[2 * cars.size()];
        for (int i = 0; i < cars.size(); i++) {
            Car car = cars.get(i);
            int index = 2 * i;
            if (i > 0) {
                stations[index] = stations[index - 1] + cars.get(i - 1).rear.overhang + car.front.overhang;
            }
            stations[index + 1] = stations[index] + car.span;
        }
        for (int pass = 0; pass < 12; pass++) {
            List<Point> path = sample(level, anchor, stations);
            List<Placement> poses = new ArrayList<>();
            double correction = 0;
            double maxError = 0;
            for (int i = 0; i < cars.size(); i++) {
                Car car = cars.get(i);
                int index = 2 * i;
                Point first = path.get(index);
                Point last = path.get(index + 1);
                Placement pose = align(car, first, last);
                if (i > 0) {
                    Placement previous = poses.getLast();
                    double reach = cars.get(i - 1).rear.hook.reach + car.front.hook.reach;
                    double error = reach - previous.rearJoint.distance(pose.frontJoint);
                    correction += error;
                    maxError = Math.max(maxError, Math.abs(error));
                }
                stations[index] += correction;
                double error = car.span - first.position.distance(last.position);
                correction += error;
                stations[index + 1] += correction;
                maxError = Math.max(maxError, Math.abs(error));
                poses.add(pose);
                if (!Double.isFinite(correction) || (i > 0 && stations[index] <= stations[index - 1])
                        || stations[index + 1] <= stations[index]) {
                    throw new IllegalArgumentException("第 " + (i + 1) + " 车架距或车钩无法匹配轨道");
                }
            }
            if (maxError <= TOLERANCE) {
                List<BlueprintPlacementPlan> plans = new ArrayList<>();
                Map<SableBlueprint.SubLevelData, Vector3d> centers = new IdentityHashMap<>();
                for (int i = 0; i < cars.size(); i++) {
                    Car car = cars.get(i);
                    Vector3d center = centers.computeIfAbsent(car.body, ConsistGeometry::pivot);
                    plans.add(placement(blueprints.get(i), car, poses.get(i), center));
                }
                return List.copyOf(plans);
            }
        }
        throw new IllegalArgumentException("轨道曲率或坡折过大，无法同时对齐转向架和车钩");
    }
}
