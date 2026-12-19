package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/** Daily service hours follow the dispatcher clock. -1 inherits the ordinary timetable. */
public final class TrafficSchedule {
    private static final Gson JSON=new Gson();
    public static final List<Integer> INHERIT=Collections.nCopies(24,-1);
    final Map<UUID,List<Integer>> totals=new HashMap<>();
    final Map<BlockPos,List<Integer>> overrides=new HashMap<>();

    final Map<BlockPos,List<Integer>> boarding=new HashMap<>();
    final Map<BlockPos,List<Integer>> alighting=new HashMap<>();

    void remove(BlockPos origin) {
        overrides.remove(origin);
        boarding.remove(origin);
        alighting.remove(origin);
    }

    record Split(UUID action,int board,int alight) {
        // Mix sequential passenger IDs as well as random ones. A retry uses the same draw.
        private int draw(int passenger) {
            long x=action.getMostSignificantBits() ^ Long.rotateLeft(action.getLeastSignificantBits(),17) ^ passenger;
            x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;
            x=(x^(x>>>27))*0x94d049bb133111ebL;
            return Math.floorMod(x^(x>>>31),100);
        }

        boolean wantsBoard(int id,boolean legacy) {
            return board<0 ? legacy : draw(id)<board;
        }

        boolean wantsExit(int id,int fallback) {
            return alight<0 ? Math.floorMod(id^action.hashCode(),100)<fallback : draw(id)<alight;
        }
    }

    Split split(BlockPos pos,UUID action,int hour) {
        return new Split(action,boarding.getOrDefault(pos,INHERIT).get(hour),
                alighting.getOrDefault(pos,INHERIT).get(hour));
    }

    public static int hour(double seconds) {
        return Math.floorMod((long)Math.floor(seconds/3600),24);
    }

    int weight(Platform p,int hour) {
        int override=overrides.getOrDefault(p.origin,INHERIT).get(hour);
        return override<0 ? p.plan.rateAt(hour*3600d) : override;
    }

    public static double share(int total,int weight,int sum) {
        if (total<0) return weight;
        return sum==0 ? 0 : (double)total*weight/sum;
    }

    private static List<Integer> validate(List<Integer> rates,int limit) {
        if (rates.size()!=24 || rates.stream().anyMatch(v->v==null || v< -1 || v>limit))
            throw new IllegalArgumentException("无效的分时客流");
        return List.copyOf(rates);
    }

    private static <T> void set(Map<T,List<Integer>> map,T key,List<Integer> values,int limit) {
        var rates=validate(values,limit);
        if (rates.equals(INHERIT)) map.remove(key);
        else map.put(key,rates);
    }

    void save(CompoundTag root) {
        var entries=new ListTag();
        totals.forEach((station,rates)->{
            var tag=new CompoundTag();
            tag.putUUID("station",station);
            tag.putIntArray("hours",rates);
            entries.add(tag);
        });
        var positions=new HashSet<>(overrides.keySet());
        positions.addAll(boarding.keySet());
        positions.addAll(alighting.keySet());
        for (var pos:positions) {
            var tag=new CompoundTag();
            tag.putLong("platform",pos.asLong());
            tag.putIntArray("hours",overrides.getOrDefault(pos,INHERIT));
            if (boarding.containsKey(pos)) tag.putIntArray("board",boarding.get(pos));
            if (alighting.containsKey(pos)) tag.putIntArray("alight",alighting.get(pos));
            entries.add(tag);
        }
        root.put("hourlyTraffic",entries);
    }

    void load(CompoundTag root) {
        for (var entry:root.getList("hourlyTraffic",10)) {
            var tag=(CompoundTag)entry;
            var hours=Arrays.stream(tag.getIntArray("hours")).boxed().toList();
            try {
                if (tag.hasUUID("station")) set(totals,tag.getUUID("station"),hours,1200);
                else if (tag.contains("platform")) {
                    var pos=BlockPos.of(tag.getLong("platform"));
                    set(overrides,pos,hours,120);
                    if (tag.contains("board")) set(boarding,pos,Arrays.stream(tag.getIntArray("board")).boxed().toList(),100);
                    if (tag.contains("alight")) set(alighting,pos,Arrays.stream(tag.getIntArray("alight")).boxed().toList(),100);
                }
            } catch (IllegalArgumentException invalid) {
                com.mojang.logging.LogUtils.getLogger().warn("Skipping invalid platform hours");
            }
        }
    }

    public record Edit(UUID station, List<Integer> originalTotals,List<Integer> originalPlatform,
                       List<Integer> totals,List<Integer> platform,
                       List<Integer> originalBoard,List<Integer> originalAlight,
                       List<Integer> board,List<Integer> alight) {}
    public record State(UUID station,String name,long second,List<Integer> totals,List<Integer> platform,
                        List<Integer> defaults,List<Integer> others,String message,boolean saved,
                        List<Integer> board,List<Integer> alight,int defaultAlight) {}

    State handle(ServerPlayer player,BlockPos anchor,String edit) {
        var level=player.serverLevel();
        var book=PlatformPlan.Book.get(level);
        var local=book.platforms.get(anchor);
        if (local==null) throw new IllegalArgumentException("请先在此原点应用站台");
        var station=local.station;
        String name=DispatchSavedData.get(level.getServer()).stations().stream()
                .filter(s->s.id().equals(station)).map(s->s.name()).findFirst().orElse("车站");
        var all=totals.getOrDefault(station,INHERIT);
        var here=overrides.getOrDefault(anchor,INHERIT);
        var board=boarding.getOrDefault(anchor,INHERIT);
        var alight=alighting.getOrDefault(anchor,INHERIT);
        boolean saved=false;
        String message="";
        if (!edit.isEmpty()) {
            var change=JSON.fromJson(edit,Edit.class);
            boolean legacy=change.originalBoard==null && change.originalAlight==null && change.board==null && change.alight==null;
            if (!station.equals(change.station) || !all.equals(change.originalTotals) || !here.equals(change.originalPlatform)
                    || !legacy && (!board.equals(change.originalBoard) || !alight.equals(change.originalAlight))) {
                message="配置已变动，请重新打开";
            } else {
                all=validate(change.totals,1200);
                here=validate(change.platform,120);
                if (!legacy) {
                    board=validate(change.board,100);
                    alight=validate(change.alight,100);
                    set(boarding,anchor,board,100);
                    set(alighting,anchor,alight,100);
                }
                set(totals,station,all,1200);
                set(overrides,anchor,here,120);
                book.setDirty();
                saved=true;
                message="分时客流已保存";
            }
        }
        var defaults=new ArrayList<Integer>();
        var others=new ArrayList<Integer>();
        for (int h=0;h<24;h++) {
            defaults.add(local.plan.rateAt(h*3600d));
            int sum=0;
            for (var p:book.platforms.values()) if (p!=local && p.station.equals(station)) sum+=weight(p,h);
            others.add(sum);
        }
        return new State(station,name,(long)RailwayOperations.get(level.getServer()).seconds(),all,here,defaults,others,message,saved,board,alight,local.plan.alighting());
    }

    public record Request(BlockPos anchor,long id,String edit) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ReverserAddon.path("traffic_hours"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of(
                (b,p)->{b.writeBlockPos(p.anchor);b.writeLong(p.id);b.writeUtf(p.edit,2048);},
                b->new Request(b.readBlockPos(),b.readLong(),b.readUtf(2048)));
        public static Request of(BlockPos anchor,long id,Edit edit) {
            return new Request(anchor,id,edit==null?"":JSON.toJson(edit));
        }
        @Override public Type<Request> type() {return TYPE;}

        private String result(ServerPlayer player) {
            var level=player.serverLevel();
            if (!player.hasPermissions(2) || !level.isLoaded(anchor) || player.distanceToSqr(anchor.getCenter())>4096)
                return "请由附近的管理员操作";
            try {
                return JSON.toJson(PlatformPlan.Book.get(level).schedule.handle(player,anchor,edit));
            } catch (IllegalArgumentException | com.google.gson.JsonParseException | NullPointerException failure) {
                return "请先在此原点应用站台";
            }
        }
    }

    public record Reply(long id,String data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE=new Type<>(ReverserAddon.path("traffic_hours_reply"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.of(
                (b,p)->{b.writeLong(p.id);b.writeUtf(p.data,4096);},
                b->new Reply(b.readLong(),b.readUtf(4096)));
        public static Consumer<Reply> receive=p->{};
        public State state() {return JSON.fromJson(data,State.class);}
        @Override public Type<Reply> type() {return TYPE;}
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("traffic_hours_1").optional();
        channel.playToServer(Request.TYPE,Request.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            var player=(ServerPlayer)ctx.player();
            if (player.connection.hasChannel(Reply.TYPE)) ctx.reply(new Reply(p.id,p.result(player)));
        }));
        channel.playToClient(Reply.TYPE,Reply.CODEC,(p,ctx)->ctx.enqueueWork(()->Reply.receive.accept(p)));
    }
}
