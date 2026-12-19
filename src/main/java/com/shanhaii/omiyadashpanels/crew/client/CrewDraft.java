package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CabinPlan.Pose;
import com.shanhaii.omiyadashpanels.crew.CabinPlan;
import com.shanhaii.omiyadashpanels.crew.CabinDuty;
import com.shanhaii.omiyadashpanels.crew.Uniforms;
import com.google.gson.Gson;
import com.shanhaii.omiyadashpanels.crew.PlatformPlan;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Client authoring data. All horizontal coordinates are offsets from the selected block. */
record CrewDraft(int format, List<Pose> poses, List<Mark> marks, Flow flow, int floorOffset, Uniforms uniforms, CabinDuty cab) {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int FORMAT = 1;
    static final int MAX_MARKS = 1024;

    enum Role {
        DRIVER("司机"), CONDUCTOR("车掌"), PASSENGER("乘客");
        final String label;
        Role(String label) { this.label = label; }
    }

    enum Tool {
        AISLE("过道", 0xff62e1a3), SEAT("座位入口", 0xff74bcf7),
        STAND("站立点", 0xffedc471), DOOR("客门", 0xffda99ee),
        DUTY("车掌路径", 0xffefaf6a), WINDOW("乘务窗", 0xff66d8dc),
        SPAWN("生成区", 0xff62e1a3), EXIT("离开区", 0xffff827a),
        WAIT("候车区", 0xff74bcf7), WALK("通行区", 0xffedcf71),
        BLOCK("禁行区", 0xffc89bec), QUEUE("排队区", 0xffffa061);

        final String label;
        final int color;
        Tool(String label, int color) {
            this.label = label;
            this.color = color;
        }
        boolean area() { return ordinal() >= SPAWN.ordinal(); }
        boolean route() { return this == AISLE || this == DUTY; }
    }

    static Pose initial(Role role) {
        return new Pose(0, 0, 0, 0, role == Role.DRIVER ? 6 : 0, 81, role == Role.CONDUCTOR);
    }

    record Flow(int perMinute, int capacity, int alighting, int speedTenths, Integer morning, Integer evening, Integer photographers) {
        Flow(int rate, int capacity, int share, int speed) {
            this(rate,capacity,share,speed,null,null,10);
        }
        Flow {
            if (photographers==null) photographers=10;
            check(photographers,0,100);
            check(perMinute, 0, 120);
            check(capacity, 1, 500);
            check(alighting, 0, 100);
            check(speedTenths, 5, 30);
            if (morning!=null) check(morning,0,120);
            if (evening!=null) check(evening,0,120);
        }
    }

    record Mark(Tool tool, int x, int z, int endX, int endZ, int offsetX, int offsetZ, Integer yaw) {
        Mark(Tool tool, int x, int z, int endX, int endZ, int offsetX, int offsetZ) {
            this(tool,x,z,endX,endZ,offsetX,offsetZ,null);
        }
        Mark(Tool tool, int x, int z, int endX, int endZ) {
            this(tool, x, z, endX, endZ, 0, 0);
        }
        Mark {
            Objects.requireNonNull(tool);
            if (yaw!=null) check(yaw,-180,180);
            if (tool==Tool.QUEUE) tool=Tool.WALK;
            check(x, -512, 512);
            check(z, -512, 512);
            check(endX, x, 512);
            check(endZ, z, 512);
            check(offsetX, -8, 7);
            check(offsetZ, -8, 7);
            if (!tool.area() && (endX != x || endZ != z)) throw new IllegalArgumentException();
        }
        float centerX() { return x+.5f+offsetX/16f; }
        float centerZ() { return z+.5f+offsetZ/16f; }
        boolean contains(int px, int pz) {
            return x <= px && px <= endX && z <= pz && pz <= endZ;
        }
    }

    private static void check(int value, int min, int max) {
        if (value < min || value > max) throw new IllegalArgumentException();
    }

    CrewDraft {
        check(floorOffset, -128, 128);
        poses = List.copyOf(poses);
        marks = List.copyOf(marks);
        Objects.requireNonNull(flow);
        if (format != FORMAT || poses.size() != Role.values().length || marks.size() > MAX_MARKS)
            throw new IllegalArgumentException();
    }

    static CrewDraft empty() {
        var poses = new ArrayList<Pose>();
        for (var role : Role.values()) poses.add(initial(role));
        return new CrewDraft(FORMAT, poses, List.of(), new Flow(12, 80, 30, 14), 0, null, null);
    }

    Uniforms outfit() { return uniforms==null ? Uniforms.DEFAULT : uniforms; }

    CrewDraft dressed(Uniforms next) {
        return new CrewDraft(format,poses,marks,flow,floorOffset,next,cab);
    }

    CrewDraft fittings(CabinPlan plan) {
        return new CrewDraft(format,poses,marks,flow,floorOffset,plan.uniforms(),plan.cab());
    }

    CrewDraft pose(Role role, Pose next) {
        var changed = new ArrayList<>(poses);
        changed.set(role.ordinal(), next);
        return new CrewDraft(format, changed, marks, flow, floorOffset, uniforms, cab);
    }

    CrewDraft markers(List<Mark> next) { return new CrewDraft(format, poses, next, flow, floorOffset, uniforms, cab); }
    CrewDraft traffic(Flow next) { return new CrewDraft(format, poses, marks, next, floorOffset, uniforms, cab); }
    CrewDraft floor(int offset) { return new CrewDraft(format, poses, marks, flow, offset, uniforms, cab); }
    int layer() { return Math.floorDiv(floorOffset+15, 16); }

    private List<CabinPlan.Point> points(Tool type) {
        return marks.stream().filter(m -> m.tool()==type)
                .map(m -> new CabinPlan.Point(m.x()*16+m.offsetX(),m.z()*16+m.offsetZ(),m.yaw())).toList();
    }

    CabinPlan cabin() {
        var order = marks.stream().filter(m -> !m.tool().area())
                .map(m -> CabinPlan.Kind.valueOf(m.tool().name())).toList();
        var editor = new CabinPlan.Editor(poses,points(Tool.DUTY),points(Tool.WINDOW),order,flow.speedTenths);
        return new CabinPlan(floorOffset,points(Tool.AISLE),points(Tool.DOOR),points(Tool.SEAT),points(Tool.STAND),editor,uniforms,cab);
    }

    private static Mark pointMark(Tool tool,CabinPlan.Point point) {
        int x=Math.floorDiv(point.x()+8,16);
        int z=Math.floorDiv(point.z()+8,16);
        return new Mark(tool,x,z,x,z,point.x()-x*16,point.z()-z*16,point.yaw());
    }

    CrewDraft detected(CabinPlan.Detection scan) {
        var result=new ArrayList<Mark>();
        boolean keepAisle=marks.stream().anyMatch(m->m.tool==Tool.AISLE);
        scan.doors().forEach(p->result.add(pointMark(Tool.DOOR,p)));
        if (!keepAisle) scan.aisle().forEach(p->result.add(pointMark(Tool.AISLE,p)));
        scan.seats().forEach(p->result.add(pointMark(Tool.SEAT,p)));
        for (var m:marks) if (m.tool!=Tool.SEAT && m.tool!=Tool.DOOR) result.add(m);
        return new CrewDraft(format,poses,result,flow,keepAisle ? floorOffset : scan.floor(),uniforms,cab);
    }

    private static CabinPlan.Point horizontal(CabinDuty.Mark mark) {
        return new CabinPlan.Point(mark.x(),mark.z());
    }

    static CrewDraft fromCabin(CabinPlan plan) {
        var editor = plan.editor();
        var points = new java.util.EnumMap<CabinPlan.Kind,List<CabinPlan.Point>>(CabinPlan.Kind.class);
        points.put(CabinPlan.Kind.AISLE,plan.aisle());
        points.put(CabinPlan.Kind.DOOR,plan.doors());
        points.put(CabinPlan.Kind.SEAT,plan.seats());
        points.put(CabinPlan.Kind.STAND,plan.stands());
        if (editor!=null) {
            points.put(CabinPlan.Kind.DUTY,editor.duty());
            points.put(CabinPlan.Kind.WINDOW,editor.windows());
        } else if (plan.cab()!=null) {
            // Assembly presets have 3D cab marks but no 2D editor history.
            var cab = plan.cab();
            points.put(CabinPlan.Kind.DUTY,List.of(horizontal(cab.duty())));
            points.put(CabinPlan.Kind.WINDOW,List.of(horizontal(cab.leftWindow()),horizontal(cab.rightWindow())));
        }
        var order = new ArrayList<CabinPlan.Kind>();
        if (editor==null) points.forEach((kind,list) -> order.addAll(java.util.Collections.nCopies(list.size(),kind)));
        else order.addAll(editor.order());
        int[] next = new int[CabinPlan.Kind.values().length];
        var marks = new ArrayList<Mark>();
        for (var kind : order) {
            var point = points.get(kind).get(next[kind.ordinal()]++);
            marks.add(pointMark(Tool.valueOf(kind.name()),point));
        }
        var defaults = empty();
        var flow = editor==null ? defaults.flow : new Flow(defaults.flow.perMinute,defaults.flow.capacity,
                defaults.flow.alighting,editor.speed());
        return new CrewDraft(FORMAT,editor==null ? defaults.poses : editor.poses(),marks,flow,plan.floor(),plan.uniforms(),plan.cab());
    }

    PlatformPlan platform() {
        var areas=marks.stream().filter(m->m.tool.area()).map(m->new PlatformPlan.Area(
                PlatformPlan.Kind.valueOf(m.tool.name()),m.x,m.z,m.endX,m.endZ)).toList();
        return new PlatformPlan(floorOffset,flow.perMinute,flow.capacity,
                flow.alighting,flow.speedTenths,flow.morning==null ? flow.perMinute : flow.morning,
                flow.evening==null ? flow.perMinute : flow.evening,areas,flow.photographers);
    }

    CrewDraft withPlatform(PlatformPlan plan) {
        var next=new ArrayList<Mark>();
        for (var mark:marks) if (!mark.tool.area()) next.add(mark);
        for (var a:plan.areas()) next.add(new Mark(Tool.valueOf(a.kind().name()),a.x(),a.z(),a.endX(),a.endZ()));
        return markers(next).floor(plan.floor()).traffic(new Flow(plan.rate(),plan.capacity(),plan.alighting(),
                plan.speed(),plan.morning(),plan.evening(),plan.photographers()));
    }

    static Path location(Minecraft mc, BlockPos anchor) {
        var server = mc.getSingleplayerServer();
        String world = server != null ? server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString()
                : mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "local";
        String scope = world + "/" + mc.level.dimension().location();
        String name = anchor.getX() + "_" + anchor.getY() + "_" + anchor.getZ() + ".json";
        return mc.gameDirectory.toPath().resolve("omiya_crew").resolve(UUID.nameUUIDFromBytes(scope.getBytes(UTF_8)).toString()).resolve(name);
    }

    static CrewDraft load(Path file) throws IOException {
        if (Files.notExists(file)) return empty();
        if (Files.size(file) > 1024 * 1024) throw new IOException("草稿过大");
        try {
            return Objects.requireNonNull(JSON.fromJson(Files.readString(file), CrewDraft.class));
        } catch (RuntimeException e) {
            throw new IOException("无法识别乘务草稿", e);
        }
    }

    void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "draft-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(this));
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
