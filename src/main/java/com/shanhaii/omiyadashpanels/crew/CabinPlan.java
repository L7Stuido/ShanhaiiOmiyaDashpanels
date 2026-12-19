package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;

import java.util.function.Consumer;

/** Car-local passenger routes are saved on the Workshop model's parent block. */
public record CabinPlan(int floor, List<Point> aisle, List<Point> doors, List<Point> seats, List<Point> stands,
                        Editor editor, Uniforms uniforms, CabinDuty cab) {
    private static final Gson JSON = new Gson();
    private static final String KEY = "OmiyaPassengerLayout";
    private static final int LIMIT = 28000;

    public record Pose(int lateral, int height, int forward, int yaw, int lean, int legs, boolean slim) {
        public Pose {
            if (lateral < -32 || lateral > 32 || height < -32 || height > 32 || forward < -32 || forward > 32
                    || yaw < -180 || yaw > 180 || lean < -20 || lean > 40 || legs < 30 || legs > 100)
                throw new IllegalArgumentException("乘务坐姿超出范围");
        }
    }

    public enum Kind { AISLE, DOOR, SEAT, STAND, DUTY, WINDOW }

    // Older layouts omit the editor fields. The order selects the first passenger trial route.
    public record Editor(List<Pose> poses, List<Point> duty, List<Point> windows, List<Kind> order, int speed) {
        public Editor {
            poses = List.copyOf(poses);
            duty = List.copyOf(duty);
            windows = List.copyOf(windows);
            order = List.copyOf(order);
            if (poses.size()!=3 || order.size()>1024 || speed<5 || speed>30)
                throw new IllegalArgumentException("车厢编辑参数无效");
        }
    }

    // Optional local Minecraft yaw in degrees, only interpreted for seat entrances.
    public record Point(int x, int z, Integer yaw) {
        public Point(int x, int z) { this(x,z,null); }
        public Point {
            if (yaw!=null && (yaw < -180 || yaw > 180)) throw new IllegalArgumentException("坐向需在 ±180° 内");
            if (x < -1024 || x > 1024 || z < -1024 || z > 1024)
                throw new IllegalArgumentException("车内标记超出模型原点 64 格");
        }
    }

    public CabinPlan(int floor,List<Point> aisle,List<Point> doors,List<Point> seats,List<Point> stands) {
        this(floor,aisle,doors,seats,stands,null,null);
    }

    public CabinPlan(int floor, List<Point> aisle, List<Point> doors, List<Point> seats, List<Point> stands, Editor editor) {
        this(floor,aisle,doors,seats,stands,editor,null);
    }

    public CabinPlan(int floor, List<Point> aisle, List<Point> doors, List<Point> seats, List<Point> stands,
                     Editor editor, Uniforms uniforms) {
        this(floor, aisle, doors, seats, stands, editor, uniforms, null);
    }

    public boolean defaultRoute() { return doors.isEmpty(); }

    static CabinPlan withUniforms(CabinPlan route, Uniforms uniforms) {
        if (route==null) return defaults(uniforms, null);
        return new CabinPlan(route.floor,route.aisle,route.doors,route.seats,route.stands,route.editor,uniforms,route.cab);
    }

    private static CabinPlan defaults(Uniforms uniforms, CabinDuty cab) {
        return new CabinPlan(0,List.of(),List.of(),List.of(),List.of(),null,uniforms,cab);
    }

    // An older route draft doesn't carry the cab installed with the car.
    CabinPlan inherit(CabinPlan saved) {
        if (saved==null) return this;
        return new CabinPlan(floor,aisle,doors,seats,stands,editor,
                uniforms==null ? saved.uniforms : uniforms, cab==null ? saved.cab : cab);
    }

    public CabinPlan {
        aisle = List.copyOf(aisle);
        doors = List.copyOf(doors);
        seats = List.copyOf(seats);
        stands = List.copyOf(stands);
        if (editor!=null) {
            int[] counts = {aisle.size(),doors.size(),seats.size(),stands.size(),editor.duty.size(),editor.windows.size()};
            for (Kind kind : editor.order) {
                if (--counts[kind.ordinal()]<0) throw new IllegalArgumentException("标记顺序无效");
            }
            for (int count : counts) if (count!=0) throw new IllegalArgumentException("车厢标记不完整");
        }
        boolean defaultRoute = (uniforms!=null || cab!=null) && editor==null && aisle.isEmpty() && doors.isEmpty()
                && seats.isEmpty() && stands.isEmpty();
        if (!defaultRoute && (aisle.isEmpty() || doors.isEmpty() || seats.isEmpty() && stands.isEmpty()))
            throw new IllegalArgumentException("请标记客门、过道以及座位入口或站立点");
        if (floor < -128 || floor > 128 || doors.size()>64 || aisle.size()>256 || seats.size()+stands.size()>512)
            throw new IllegalArgumentException("车厢高度或标记数量超出范围");
    }

    Vec3 at(Point point) {
        return new Vec3(.5 + point.x/16d, 1 + floor/16d, .5 + point.z/16d);
    }

    private String encoded() {
        String json = JSON.toJson(this);
        if (json.length()>LIMIT) throw new IllegalArgumentException("车厢配置过大");
        return json;
    }

    private static CabinPlan decode(String json) {
        if (json.length()>LIMIT) throw new IllegalArgumentException("车厢配置过大");
        var plan = JSON.fromJson(json,CabinPlan.class);
        if (plan==null) throw new IllegalArgumentException("车厢路线为空");
        return plan;
    }

    static CabinPlan read(BlockEntity owner) {
        String json = capture(owner);
        return json.isEmpty() ? null : decode(json);
    }

    private static CabinPlan savedPlan(BlockEntity owner) {
        try {
            return read(owner);
        } catch (IllegalArgumentException | com.google.gson.JsonParseException | NullPointerException invalid) {
            // A broken older route must still be replaceable or resettable.
            return null;
        }
    }

    public static boolean isWorkshop(BlockEntity owner) {
        return owner!=null && owner.getClass().getName().endsWith(".SkinnableBlockEntity");
    }

    public static String capture(BlockEntity owner) {
        if (!isWorkshop(owner)) return "";
        return owner.getPersistentData().getString(KEY);
    }

    public static void restore(BlockEntity owner,String json) {
        if (!isWorkshop(owner)) throw new IllegalArgumentException("缺少工坊车体");
        owner.getPersistentData().putString(KEY,decode(json).encoded());
        owner.setChanged();
        if (owner.getLevel() instanceof ServerLevel level) CrewService.edited(level,owner.getBlockPos());
    }

    private static boolean nearby(ServerPlayer player,BlockPos anchor) {
        var level = player.serverLevel();
        if (!player.hasPermissions(2) || !level.isLoaded(anchor)) return false;
        Vec3 center = anchor.getCenter();
        if (SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ServerSubLevel body)
            center = body.logicalPose().transformPosition(center);
        return player.distanceToSqr(center)<=64*64;
    }

    public record Detection(int floor,List<Point> aisle,List<Point> doors,List<Point> seats,int totalDoors) {}

    public record Scan(BlockPos anchor,long request) implements CustomPacketPayload {
        public static final Type<Scan> TYPE = new Type<>(ReverserAddon.path("scan_cabin"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Scan> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeLong(p.request); },
                b -> new Scan(b.readBlockPos(),b.readLong()));
        @Override public Type<Scan> type() { return TYPE; }

        private String scan(ServerPlayer player) {
            if (!nearby(player,anchor)) return "请由车厢附近的管理员探测";
            var level=player.serverLevel();
            var owner=level.getBlockEntity(anchor);
            if (!isWorkshop(owner)) return "请先点选工坊车体";
            try {
                var result=new WorkshopCar(level,owner).detect();
                String encoded=JSON.toJson(result);
                if (result.doors.size()>64 || result.aisle.size()>256 || result.seats.size()>512 || encoded.length()>LIMIT)
                    return "车厢标记过多，请分节探测";
                return encoded;
            } catch (IllegalArgumentException invalid) {
                return "探测失败 · "+invalid.getMessage();
            } catch (ReflectiveOperationException | LinkageError failure) {
                return "请检查工坊座位与门组件版本";
            }
        }
    }

    public record Query(BlockPos anchor,long request) implements CustomPacketPayload {
        public static final Type<Query> TYPE = new Type<>(ReverserAddon.path("read_cabin"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Query> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeLong(p.request); },
                b -> new Query(b.readBlockPos(),b.readLong()));
        @Override public Type<Query> type() { return TYPE; }
    }

    public record Snapshot(BlockPos anchor,long request,String json) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ReverserAddon.path("cabin_snapshot"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Snapshot> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeLong(p.request); b.writeUtf(p.json,LIMIT); },
                b -> new Snapshot(b.readBlockPos(),b.readLong(),b.readUtf(LIMIT)));
        public static Consumer<Snapshot> receive = packet -> {};
        public CabinPlan plan() { return decode(json); }
        public Detection detection() { return JSON.fromJson(json,Detection.class); }
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record Outfit(BlockPos anchor, Uniforms uniforms) implements CustomPacketPayload {
        public static final Type<Outfit> TYPE = new Type<>(ReverserAddon.path("crew_uniforms"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Outfit> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeShort(p.uniforms.packed()); },
                b -> new Outfit(b.readBlockPos(),Uniforms.unpack(b.readUnsignedShort())));
        @Override public Type<Outfit> type() { return TYPE; }

        private void apply(ServerPlayer player) {
            var level = player.serverLevel();
            if (!nearby(player,anchor)) {
                player.sendSystemMessage(Component.literal("请由车厢附近的管理员应用制服"));
                return;
            }
            var owner = level.getBlockEntity(anchor);
            if (!isWorkshop(owner)) {
                player.sendSystemMessage(Component.literal("请用扳手点选时装工坊车体"));
                return;
            }
            try {
                var updated = withUniforms(read(owner),uniforms);
                owner.getPersistentData().putString(KEY,updated.encoded());
                owner.setChanged();
                CrewService.edited(level,anchor);
                player.sendSystemMessage(Component.literal("已应用制服 · 司机 "+uniforms.driver().label
                        +" · 车掌 "+uniforms.conductor().label));
            } catch (IllegalArgumentException | com.google.gson.JsonParseException | NullPointerException invalid) {
                player.sendSystemMessage(Component.literal("车厢配置无效或过大，无法应用制服"));
            }
        }
    }

    public record Apply(BlockPos anchor, String json) implements CustomPacketPayload {
        public static final Type<Apply> TYPE = new Type<>(ReverserAddon.path("passenger_layout"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Apply> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeUtf(p.json,LIMIT); },
                b -> new Apply(b.readBlockPos(),b.readUtf(LIMIT)));

        public static Apply of(BlockPos anchor, CabinPlan plan) {
            return new Apply(anchor,plan==null ? "" : plan.encoded());
        }

        @Override public Type<Apply> type() { return TYPE; }

        private void apply(ServerPlayer player) {
            var level = player.serverLevel();
            if (!nearby(player,anchor)) {
                player.sendSystemMessage(Component.literal("请由车厢附近的管理员应用路线"));
                return;
            }
            try {
                var owner = level.getBlockEntity(anchor);
                if (!isWorkshop(owner))
                    throw new IllegalArgumentException("请用扳手点选时装工坊车体");
                if (json.isEmpty()) {
                    var saved = savedPlan(owner);
                    if (saved==null || saved.uniforms==null && saved.cab==null) owner.getPersistentData().remove(KEY);
                    else owner.getPersistentData().putString(KEY,defaults(saved.uniforms,saved.cab).encoded());
                    player.sendSystemMessage(Component.literal("已恢复车厢默认路线"));
                } else {
                    var plan = decode(json);
                    if (plan.defaultRoute()) throw new IllegalArgumentException("请先标记车内路线");
                    plan = plan.inherit(savedPlan(owner));
                    var car = ModelSeats.configured(level,owner,plan);
                    owner.getPersistentData().putString(KEY,plan.encoded());
                    player.sendSystemMessage(Component.literal("已应用车厢路线 · 客门 "+car.doors.size()
                            +" · 座位 "+plan.seats.size()+" · 站位 "+plan.stands.size()));
                }
                owner.setChanged();
                CrewService.edited(level,anchor);
            } catch (IllegalArgumentException invalid) {
                player.sendSystemMessage(Component.literal("车厢路线无效 · "+invalid.getMessage()));
            } catch (ReflectiveOperationException | LinkageError | com.google.gson.JsonParseException | NullPointerException invalid) {
                player.sendSystemMessage(Component.literal("请检查工坊模型、门扇和车厢标记"));
            }
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("crew_uniforms_1").optional().playToServer(Outfit.TYPE,Outfit.CODEC,
                (p,ctx) -> ctx.enqueueWork(() -> p.apply((ServerPlayer)ctx.player())));
        event.registrar("cabin_scan_1").optional().playToServer(Scan.TYPE,Scan.CODEC,(p,ctx) ->
                ctx.enqueueWork(()->{
                    var player=(ServerPlayer)ctx.player();
                    if (!player.connection.hasChannel(Snapshot.TYPE)) return;
                    var root = nearby(player,p.anchor) ? CabinAnchor.resolve(player.serverLevel(),p.anchor) : p.anchor;
                    ctx.reply(new Snapshot(root,p.request,new Scan(root,p.request).scan(player)));
                }));
        var reader = event.registrar("cabin_read_1").optional();
        reader.playToClient(Snapshot.TYPE,Snapshot.CODEC,
                (p,ctx) -> ctx.enqueueWork(() -> Snapshot.receive.accept(p)));
        reader.playToServer(Query.TYPE,Query.CODEC,(p,ctx) -> ctx.enqueueWork(() -> {
            var player = (ServerPlayer)ctx.player();
            if (!player.connection.hasChannel(Snapshot.TYPE)) return;
            if (!nearby(player,p.anchor)) {
                player.sendSystemMessage(Component.literal("请由车厢附近的管理员读取路线"));
                return;
            }
            var root = CabinAnchor.resolve(player.serverLevel(),p.anchor);
            if (!nearby(player,root)) return;
            String json = capture(player.serverLevel().getBlockEntity(root));
            if (json.length()<=LIMIT) ctx.reply(new Snapshot(root,p.request,json));
        }));
        event.registrar("cabin_1").optional().playToServer(Apply.TYPE,Apply.CODEC,
                (p,ctx) -> ctx.enqueueWork(() -> p.apply((ServerPlayer)ctx.player())));
    }
}
