package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Saved by the timetable, independently of the mutable vehicle library. */
public final class TimetablePlacement {
    private TimetablePlacement() {}

    public record Segment(String destination, String latin, String endpoint) {}
    public record Plan(String source, String catalogId, String dimension, double x, double y, double z,
                       double dx, double dz, int lead, String mode, boolean unattended, UUID previousService,
                       int advanceSeconds, int retryTicks, int expirySeconds, String expired,
                       String displayCode, String destination, String latin, String loopDirection,
                       Map<Integer, Segment> segments, boolean removeOnComplete) {
        public Plan(String source, String catalogId, String dimension, double x, double y, double z,
                    double dx, double dz, int lead, String mode, boolean unattended, UUID previousService,
                    int advanceSeconds, int retryTicks, int expirySeconds, String expired,
                    String displayCode, String destination, String latin, String loopDirection, Map<Integer, Segment> segments) {
            this(source,catalogId,dimension,x,y,z,dx,dz,lead,mode,unattended,previousService,advanceSeconds,
                    retryTicks,expirySeconds,expired,displayCode,destination,latin,loopDirection,segments,false);
        }
        public boolean generates() { return source.equals("blueprint") || source.equals("consist"); }
        public boolean continuation() { return source.equals("continue"); }
        public Plan withUnattended() {
            if (!"auto".equals(mode)) throw new IllegalStateException("本班未配置自动驾驶");
            return new Plan(source, catalogId, dimension, x, y, z, dx, dz, lead, mode, true, previousService,
                    advanceSeconds, retryTicks, expirySeconds, expired, displayCode, destination, latin, loopDirection, segments,removeOnComplete);
        }

        /** Never carry an indexed override to a different stop after a route edit. */
        public Plan rebind(Route before, Route after) {
            if (segments.isEmpty() || before==null || before.equals(after)) return this;
            var rebound = new TreeMap<Integer,Segment>();
            for (var entry : segments.entrySet()) {
                int old=entry.getKey();
                String key=entry.getValue().endpoint();
                if (!key.equals(endpoint(before,old))) continue;
                int index=uniqueIndex(before,after,old,key);
                if (index>=0) rebound.put(index,entry.getValue());
            }
            return new Plan(source,catalogId,dimension,x,y,z,dx,dz,lead,mode,unattended,previousService,advanceSeconds,
                    retryTicks,expirySeconds,expired,displayCode,destination,latin,loopDirection,Map.copyOf(rebound),removeOnComplete);
        }
    }

    private static int uniqueIndex(Route before,Route after,int old,String key) {
        var original=before.steps().get(old);
        var candidates = new ArrayList<Integer>();
        int previous=0;
        for(int i=0;i<before.steps().size();i++) if(key.equals(endpoint(before,i))) previous++;
        for(int i=0;i<after.steps().size();i++) if(key.equals(endpoint(after,i))) candidates.add(i);
        if(previous==1 && candidates.size()==1) return candidates.getFirst();
        // Repeated visits need the same unique physical marker. Ambiguous edits require re-selection.
        if(before.steps().equals(after.steps())) return old;
        if(before.steps().stream().filter(original::equals).count()!=1) return -1;
        candidates.removeIf(i -> !original.equals(after.steps().get(i)));
        return candidates.size()==1 ? candidates.getFirst() : -1;
    }

    public static String displayCode(Run run) {
        if (run == null) return "";
        return run.placement != null && !run.placement.displayCode.isEmpty() ? run.placement.displayCode : run.trainNumber;
    }
    public static String loopDirection(Run run) {
        return run == null || run.placement == null ? "" : run.placement.loopDirection;
    }
    public static UUID instanceId(Run run) { return run == null ? null : run.instance; }
    public static String destinationOverride(Run run, int stepIndex) {
        return override(run, stepIndex, false);
    }
    public static String latinOverride(Run run, int stepIndex) {
        return override(run, stepIndex, true);
    }
    private static String override(Run run, int index, boolean latin) {
        if (run == null || run.placement == null) return "";
        Plan plan = run.placement;
        Segment segment = plan.segments.get(index);
        if (segment != null && segment.endpoint.equals(endpoint(run.route, index))) {
            String value = latin ? segment.latin : segment.destination;
            if (!value.isEmpty()) return value;
        }
        return latin ? plan.latin : plan.destination;
    }
    private static String endpoint(Route route, int index) {
        if (index < 0 || index >= route.steps().size()) return "";
        Step step = route.steps().get(index);
        if (!step.passengerReversal() && step.action() != Action.TERMINATE && step.action() != Action.LOOP) return "";
        return step.action() + "/" + (step.stationId() == null ? step.station() : step.stationId());
    }

    private static String text(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        String value = obj.get(key).getAsString().strip();
        if (value.length() > 256) throw new IllegalArgumentException("字段过长 " + key);
        return value;
    }
    private static int integer(JsonObject obj, String key, int fallback, int min, int max) {
        double n = obj.has(key) ? obj.get(key).getAsDouble() : fallback;
        if (n < min || n > max || n != (int)n) throw new IllegalArgumentException(key + " 须为 " + min + "–" + max + " 的整数");
        return (int)n;
    }
    private static double coordinate(JsonObject obj, String key) {
        double n = obj.has(key) ? obj.get(key).getAsDouble() : Double.NaN;
        if (!Double.isFinite(n) || Math.abs(n) > 30000000) throw new IllegalArgumentException("请检查放车点 " + key);
        return n;
    }
    public static Plan parse(JsonObject obj, Route route, JsonArray catalog) {
        String source = text(obj, "source", "existing");
        boolean generates = source.equals("blueprint") || source.equals("consist");
        if (!generates && !Set.of("existing", "continue").contains(source))
            throw new IllegalArgumentException("车辆来源无效");
        String mode = text(obj, "mode", generates ? "manual" : "cab");
        boolean unattended = obj.has("unattended") ? obj.get("unattended").getAsBoolean() : "auto".equals(mode);
        if (!Set.of("manual", "auto").contains(mode) && (generates || !mode.equals("cab")) || unattended && !mode.equals("auto"))
            throw new IllegalArgumentException("驾驶模式或离席设置无效");
        String expired = text(obj, "expired", "manual");
        if (!Set.of("skip", "manual").contains(expired)) throw new IllegalArgumentException("过期策略无效");
        UUID previous = source.equals("continue") ? UUID.fromString(text(obj, "previousService", "")) : null;
        String id = "", dimension = "";
        int lead = 0;
        double x = 0, y = 0, z = 0, dx = 0, dz = 0;
        if (generates) {
            id = text(obj, "catalogId", "");
            JsonObject selected = null;
            for (var entry : catalog) {
                var row = entry.getAsJsonObject();
                if (!id.isEmpty() && id.equals(text(row, "id", "")) && source.equals(text(row, "kind", ""))) {
                    selected = row;
                    break;
                }
            }
            if (selected == null) throw new IllegalArgumentException("库版本缺失或类型不符，请刷新并选择具体版本 " + id);
            int cars = selected.has("carCount") ? selected.get("carCount").getAsInt() : selected.getAsJsonArray("cars").size();
            lead = integer(obj, "lead", 0, 0, cars - 1);
            dimension = text(obj, "dimension", "minecraft:overworld");
            if (!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("放车点维度无效");
            x = coordinate(obj, "x");
            y = coordinate(obj, "y");
            z = coordinate(obj, "z");
            dx = coordinate(obj, "dx");
            dz = coordinate(obj, "dz");
            double size = Math.hypot(dx, dz);
            if (size < 1e-6) throw new IllegalArgumentException("车首方向不可为零");
            dx /= size;
            dz /= size;
        }
        Map<Integer, Segment> segments = new TreeMap<>();
        if (obj.has("segments")) {
            for (var entry : obj.getAsJsonObject("segments").entrySet()) {
                int index = Integer.parseInt(entry.getKey());
                String endpoint = endpoint(route, index);
                JsonObject value = entry.getValue().getAsJsonObject();
                if (endpoint.isEmpty() || !endpoint.equals(text(value, "endpoint", endpoint)))
                    throw new IllegalArgumentException("请核对第 " + (index+1) + " 步客运终点");
                segments.put(index, new Segment(text(value,"destination",""), text(value,"latin",""), endpoint));
            }
        }
        boolean remove = generates && obj.has("removeOnComplete")
                && obj.get("removeOnComplete").isJsonPrimitive()
                && obj.getAsJsonPrimitive("removeOnComplete").isBoolean() && obj.get("removeOnComplete").getAsBoolean();
        return new Plan(source, id, dimension, x, y, z, dx, dz, lead, mode, unattended, previous,
                integer(obj, "advanceSeconds", 0, 0, 86399), integer(obj, "retryTicks", 2400, 1, 1728000),
                integer(obj, "expirySeconds", 300, 0, 86400), expired, text(obj,"displayCode",""),
                text(obj,"destination",""), text(obj,"latin",""), text(obj,"loopDirection",""), Map.copyOf(segments), remove);
    }

    public static JsonObject request(Run run) {
        Plan plan = run.placement;
        JsonObject request = new JsonObject();
        request.addProperty("id", plan.catalogId);
        request.addProperty("x", plan.x);
        request.addProperty("y", plan.y);
        request.addProperty("z", plan.z);
        request.addProperty("dx", plan.dx);
        request.addProperty("dz", plan.dz);
        JsonObject cab = new JsonObject();
        cab.addProperty("lead", plan.lead);
        cab.addProperty("mode", plan.mode);
        if (plan.mode.equals("auto")) cab.addProperty("ats", true);
        cab.addProperty("trainNumber", run.trainNumber);
        cab.addProperty("unattended", plan.unattended);
        request.add("cab", cab);
        return request;
    }

    public static JsonObject dispatch(MinecraftServer server, Run run) {
        for (var level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(run.placement.dimension))
                return ConsistService.dispatch(level, run.placementJob, request(run),
                        () -> "CANCELLED".equals(run.state) || run.placementFailed);
        }
        throw new IllegalArgumentException("放车点维度未加载 " + run.placement.dimension);
    }
}
