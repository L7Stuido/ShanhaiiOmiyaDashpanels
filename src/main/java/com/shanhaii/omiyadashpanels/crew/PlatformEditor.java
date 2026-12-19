package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** A click identifies a painted cell. The persistent key stays at the original platform block. */
public final class PlatformEditor {
    private static final Gson JSON = new Gson();
    public enum Action { READ, APPLY, REMOVE, HOURS }

    public static boolean matchesLevel(BlockPos origin, int floor, BlockPos hit) {
        int dy = hit.getY() - origin.getY();
        return (dy == 0 || dy == Math.floorDiv(floor + 8,16))
                && Math.abs(hit.getX()-origin.getX()) <= PlatformPlan.RADIUS
                && Math.abs(hit.getZ()-origin.getZ()) <= PlatformPlan.RADIUS;
    }

    static boolean covers(BlockPos origin, PlatformPlan plan, BlockPos hit) {
        if (origin.equals(hit)) return true;
        if (!matchesLevel(origin,plan.floor(),hit)) return false;
        int x = hit.getX()-origin.getX(), z = hit.getZ()-origin.getZ();
        for (var area : plan.areas()) {
            if (x>=area.x() && x<=area.endX() && z>=area.z() && z<=area.endZ()) return true;
        }
        return false;
    }

    private static String revision(Platform platform) {
        if (platform == null) return "";
        var data = platform.station + JSON.toJson(platform.plan);
        return UUID.nameUUIDFromBytes(data.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public record Result(String error, String message, long origin, List<Long> matches,
                         String revision, PlatformPlan plan, TrafficSchedule.State hours) {}

    public record Request(long id, String dimension, BlockPos hit, BlockPos origin, Action action,
                          String revision, PlatformPlan plan, String edit) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ReverserAddon.path("platform_editor"));
        @Override public Type<Request> type() { return TYPE; }

        // 1024 painted rectangles fit in under 10 KiB, even on the serverbound channel.
        private static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of((b,p)->{
            b.writeLong(p.id);
            b.writeUtf(p.dimension,256);
            b.writeBlockPos(p.hit);
            b.writeBlockPos(p.origin);
            b.writeEnum(p.action);
            b.writeUtf(p.revision,36);
            b.writeUtf(p.edit,2048);
            if (p.action == Action.APPLY) {
                var plan=p.plan;
                b.writeShort(plan.floor()).writeShort(plan.rate()).writeShort(plan.capacity())
                        .writeShort(plan.alighting()).writeShort(plan.speed()).writeShort(plan.morning())
                        .writeShort(plan.evening()).writeShort(plan.areas().size());
                for (var a:plan.areas()) {
                    b.writeEnum(a.kind());
                    b.writeShort(a.x()).writeShort(a.z()).writeShort(a.endX()).writeShort(a.endZ());
                }
                b.writeByte(plan.photographers());
            }
        },b->{
            long id=b.readLong();
            String dimension=b.readUtf(256);
            var hit=b.readBlockPos();
            var origin=b.readBlockPos();
            var action=b.readEnum(Action.class);
            String revision=b.readUtf(36);
            String edit=b.readUtf(2048);
            PlatformPlan plan=null;
            if (action == Action.APPLY) {
                int floor=b.readShort(), rate=b.readShort(), capacity=b.readShort(), alighting=b.readShort();
                int speed=b.readShort(), morning=b.readShort(), evening=b.readShort(), count=b.readUnsignedShort();
                if (count>PlatformPlan.MAX_AREAS) throw new IllegalArgumentException("站台区域过多");
                var areas=new ArrayList<PlatformPlan.Area>(count);
                for (int i=0; i<count; i++) areas.add(new PlatformPlan.Area(b.readEnum(PlatformPlan.Kind.class),
                        b.readShort(),b.readShort(),b.readShort(),b.readShort()));
                plan=new PlatformPlan(floor,rate,capacity,alighting,speed,morning,evening,areas,b.isReadable() ? (int)b.readUnsignedByte() : 10);
            }
            return new Request(id,dimension,hit,origin,action,revision,plan,edit);
        });

        private Result fail(String reason) {
            return new Result(reason,"",origin.asLong(),List.of(),"",null,null);
        }

        Result handle(ServerPlayer player) {
            var level=player.serverLevel();
            if (!dimension.equals(level.dimension().location().toString())) return fail("维度已切换，请重开站台");
            boolean writing=action==Action.APPLY || action==Action.REMOVE || action==Action.HOURS && !edit.isEmpty();
            if (writing && !player.hasPermissions(2)) return fail("需要管理员权限（等级 2）");
            if (player.distanceToSqr(hit.getCenter())>4096) return fail("距点击位置超过 64 格，请靠近重开");
            if (!level.isLoaded(hit)) return fail("点击位置尚未加载");
            var book=PlatformPlan.Book.get(level);
            if (action==Action.READ) {
                var matches=book.platforms.values().stream().filter(p->covers(p.origin,p.plan,hit))
                        .map(p->p.origin.asLong()).toList();
                BlockPos key=matches.size()==1 ? BlockPos.of(matches.getFirst()) : origin;
                var selected=matches.contains(key.asLong()) ? book.platforms.get(key) : null;
                return new Result("","",key.asLong(),matches,PlatformEditor.revision(selected),
                        selected==null ? null : selected.plan,null);
            }

            var current=book.platforms.get(origin);
            if (current==null) {
                if (action!=Action.APPLY || !revision.isEmpty()) return fail("站台已停用，请重新读取");
                if (!origin.equals(hit)) return fail("新站台请在原点应用");
                if (book.platforms.values().stream().anyMatch(p->covers(p.origin,p.plan,hit)))
                    return fail("此处已有生效站台，请重新读取");
            } else {
                // Trust only the stored geometry for long-distance edits.
                if (!covers(origin,current.plan,hit)) return fail("已超出本站台范围，请重开");
                if (!PlatformEditor.revision(current).equals(revision)) return fail("站台已被修改，请先保存草稿并重读");
            }
            try {
                if (action==Action.HOURS) {
                    var hours=book.schedule.handle(player,origin,edit);
                    return new Result("","",origin.asLong(),List.of(),revision,null,hours);
                }
                String message=book.update(level,origin,action==Action.REMOVE ? null : plan);
                var applied=book.platforms.get(origin);
                return new Result("",message,origin.asLong(),List.of(),PlatformEditor.revision(applied),
                        applied==null ? null : applied.plan,null);
            } catch (IllegalArgumentException invalid) {
                return fail(invalid.getMessage()==null ? "站台配置无效" : invalid.getMessage());
            } catch (com.google.gson.JsonParseException | NullPointerException invalid) {
                return fail("站台配置无效，请检查区域与分时设置");
            }
        }
    }

    public record Reply(long id, String json) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ReverserAddon.path("platform_editor_reply"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC = StreamCodec.of(
                (b,p)->{b.writeLong(p.id);b.writeUtf(p.json,120000);},
                b->new Reply(b.readLong(),b.readUtf(120000)));
        public static Consumer<Reply> receive=p->{};
        public Result result() { return JSON.fromJson(json,Result.class); }
        @Override public Type<Reply> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("platform_editor_1").optional();
        channel.playToServer(Request.TYPE,Request.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            var player=(ServerPlayer)ctx.player();
            if (player.connection.hasChannel(Reply.TYPE)) ctx.reply(new Reply(p.id,JSON.toJson(p.handle(player))));
        }));
        channel.playToClient(Reply.TYPE,Reply.CODEC,(p,ctx)->ctx.enqueueWork(()->Reply.receive.accept(p)));
    }
}
