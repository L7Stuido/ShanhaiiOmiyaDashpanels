package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

public record PlatformPlan(int floor, int rate, int capacity, int alighting, int speed,
                           int morning, int evening, List<Area> areas, Integer photographers) {
    public PlatformPlan(int floor,int rate,int capacity,int alighting,int speed,int morning,int evening,List<Area> areas) {
        this(floor,rate,capacity,alighting,speed,morning,evening,areas,10);
    }

    public enum Kind { SPAWN, WAIT, QUEUE, WALK, BLOCK, EXIT }
    public record Area(Kind kind, int x, int z, int endX, int endZ) {
        public Area {
            if (kind==Kind.QUEUE) kind = Kind.WALK;
        }
    }
    private static final Gson JSON = new Gson();
    public static final int RADIUS = 256;
    public static final int MAX_CELLS = 32768;
    public static final int MAX_AREAS = 1024;
    private static final int LIMIT = 96000;

    public PlatformPlan {
        if (photographers==null) photographers = 10;
        if (photographers<0 || photographers>100) throw new IllegalArgumentException("摄影比例应为 0–100%");
        areas = List.copyOf(areas);
        if (Math.abs((long)floor)>128 || rate<0 || rate>120 || capacity<1 || capacity>500
                || alighting<0 || alighting>100 || speed<5 || speed>30 || morning<0 || morning>120
                || evening<0 || evening>120 || areas.size()>MAX_AREAS) throw new IllegalArgumentException("客流参数超出范围");
        int cells = 0;
        for (var a : areas) {
            if (a.kind==null || a.x < -RADIUS || a.endX>RADIUS || a.z < -RADIUS || a.endZ>RADIUS || a.x>a.endX || a.z>a.endZ)
                throw new IllegalArgumentException("站台区域需在原点 256 格内");
            cells += (a.endX-a.x+1)*(a.endZ-a.z+1);
        }
        if (cells>MAX_CELLS) throw new IllegalArgumentException("站台区域合计最多 32768 格");
    }

    /** Passenger IDs are random. Keep the same pace factor across doors and station changes. */
    public static double pace(int passenger) {
        return .8 + .4 * Integer.toUnsignedLong(passenger) / 4294967295d;
    }

    double speedFor(int passenger) {
        return speed / 10d * pace(passenger);
    }

    int rateAt(double seconds) {
        int hour = Math.floorMod((long)(seconds/3600),24);
        if (hour>=7 && hour<9) return morning;
        if (hour>=17 && hour<19) return evening;
        return rate;
    }

    public record Apply(BlockPos anchor, String json) implements CustomPacketPayload {
        public static final Type<Apply> TYPE = new Type<>(ReverserAddon.path("platform_plan"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Apply> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeUtf(p.json,LIMIT); },
                b -> new Apply(b.readBlockPos(),b.readUtf(LIMIT)));

        public static Apply of(BlockPos anchor, PlatformPlan plan) {
            String data = plan == null ? "" : JSON.toJson(plan);
            if (data.length()>LIMIT) throw new IllegalArgumentException("区域过多，请合并相邻范围");
            return new Apply(anchor,data);
        }

        @Override public Type<Apply> type() { return TYPE; }

        private void apply(ServerPlayer player) {
            var level = player.serverLevel();
            if (!player.hasPermissions(2) || !level.isLoaded(anchor) || player.distanceToSqr(anchor.getCenter())>64*64) {
                player.sendSystemMessage(Component.literal("请由附近的管理员应用站台客流"));
                return;
            }
            try {
                var book = Book.get(level);
                var plan = json.isEmpty() ? null : Objects.requireNonNull(JSON.fromJson(json,PlatformPlan.class));
                String result = book.update(level,anchor,plan);
                player.sendSystemMessage(Component.literal(result));
            } catch (IllegalArgumentException | com.google.gson.JsonParseException | NullPointerException failure) {
                player.sendSystemMessage(Component.literal("客流配置无效，请检查车站原点和区域连通性"));
            }
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        TrafficSchedule.register(event);
        PlatformEditor.register(event);
        event.registrar("platform_1").optional().playToServer(Apply.TYPE,Apply.CODEC,
                (p,ctx) -> ctx.enqueueWork(() -> p.apply((ServerPlayer)ctx.player())));
    }

    static final class Book extends SavedData {
        boolean managed;
        final TrafficSchedule schedule=new TrafficSchedule();
        final Map<BlockPos,Platform> platforms = new LinkedHashMap<>();

        static Book get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(Book::new,Book::load),"omiya_platforms");
        }

        String update(ServerLevel level, BlockPos anchor, PlatformPlan plan) {
            if (plan == null) {
                if (platforms.remove(anchor)==null) return "该原点尚未启用客流";
                schedule.remove(anchor);
                setDirty();
                return "已停用本站台客流";
            }
            var zone = DispatchSavedData.get(level.getServer()).stations().stream()
                    .filter(s -> s.dimension().equals(level.dimension().location().toString())
                            && s.contains(anchor.getX()+.5,anchor.getZ()+.5))
                    .min(Comparator.comparingDouble(s -> (s.maxX()-s.minX())*(s.maxZ()-s.minZ())))
                    .orElseThrow(() -> new IllegalArgumentException("站台原点不在本维度的车站范围内"));
            var next = new Platform(anchor,zone.id(),plan);
            var old = platforms.get(anchor);
            if (old == null || !old.plan.equals(plan) || !old.station.equals(zone.id())) {
                if (old!=null && !old.station.equals(zone.id())) schedule.remove(anchor);
                platforms.put(anchor,next);
                managed = true;
                setDirty();
            }
            return zone.name()+" · 已启用站台客流，候车上限 "+plan.capacity+" 人";
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            var list = new ListTag();
            for (var platform : platforms.values()) {
                var n = new CompoundTag();
                n.putLong("origin",platform.origin.asLong());
                n.putUUID("station",platform.station);
                String json = JSON.toJson(platform.plan);
                if (json.length()<60000) n.putString("config",json);
                else n.putByteArray("config",json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                list.add(n);
            }
            schedule.save(tag);
            tag.putBoolean("managed",managed);
            tag.put("platforms",list);
            return tag;
        }

        private static Book load(CompoundTag tag, HolderLookup.Provider registries) {
            var book = new Book();
            for (var entry : tag.getList("platforms",10)) {
                var n = (CompoundTag)entry;
                try {
                    var pos = BlockPos.of(n.getLong("origin"));
                    String json = n.contains("config",net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)
                            ? new String(n.getByteArray("config"),java.nio.charset.StandardCharsets.UTF_8)
                            : n.getString("config");
                    var plan = JSON.fromJson(json,PlatformPlan.class);
                    book.platforms.put(pos,new Platform(pos,n.getUUID("station"),plan));
                } catch (RuntimeException invalid) {
                    com.mojang.logging.LogUtils.getLogger().warn("Skipping broken platform at {}",n.getLong("origin"),invalid);
                }
            }
            book.schedule.load(tag);
            book.managed = tag.getBoolean("managed") || !book.platforms.isEmpty();
            return book;
        }
    }
}
