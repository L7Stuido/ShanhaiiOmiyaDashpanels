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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;

/** Car-local passenger routes are saved on the Workshop model's parent block. */
public record CabinPlan(int floor, List<Point> aisle, List<Point> doors, List<Point> seats, List<Point> stands) {
    private static final Gson JSON = new Gson();
    private static final String KEY = "OmiyaPassengerLayout";
    private static final int LIMIT = 28000;

    public record Point(int x, int z) {
        public Point {
            if (x < -1024 || x > 1024 || z < -1024 || z > 1024)
                throw new IllegalArgumentException("车内标记超出模型原点 64 格");
        }
    }

    public CabinPlan {
        aisle = List.copyOf(aisle);
        doors = List.copyOf(doors);
        seats = List.copyOf(seats);
        stands = List.copyOf(stands);
        if (aisle.isEmpty() || doors.isEmpty() || seats.isEmpty() && stands.isEmpty())
            throw new IllegalArgumentException("请标记客门、过道以及座位入口或站立点");
        if (floor < -128 || floor > 128 || doors.size()>64 || aisle.size()>256 || seats.size()+stands.size()>512)
            throw new IllegalArgumentException("车厢高度或标记数量超出范围");
    }

    Vec3 at(Point point) {
        return new Vec3(.5 + point.x/16d, 1 + floor/16d, .5 + point.z/16d);
    }

    static CabinPlan read(BlockEntity owner) {
        String json = owner.getPersistentData().getString(KEY);
        return json.isEmpty() ? null : JSON.fromJson(json,CabinPlan.class);
    }

    public record Apply(BlockPos anchor, String json) implements CustomPacketPayload {
        public static final Type<Apply> TYPE = new Type<>(ReverserAddon.path("passenger_layout"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Apply> CODEC = StreamCodec.of(
                (b,p) -> { b.writeBlockPos(p.anchor); b.writeUtf(p.json,LIMIT); },
                b -> new Apply(b.readBlockPos(),b.readUtf(LIMIT)));

        public static Apply of(BlockPos anchor, CabinPlan plan) {
            return new Apply(anchor,plan==null ? "" : JSON.toJson(plan));
        }

        @Override public Type<Apply> type() { return TYPE; }

        private void apply(ServerPlayer player) {
            var level = player.serverLevel();
            Vec3 center = anchor.getCenter();
            if (SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ServerSubLevel body)
                center = body.logicalPose().transformPosition(center);
            if (!player.hasPermissions(2) || !level.isLoaded(anchor) || player.distanceToSqr(center)>64*64) {
                player.sendSystemMessage(Component.literal("请由车厢附近的管理员应用路线"));
                return;
            }
            try {
                var owner = level.getBlockEntity(anchor);
                if (owner==null || !owner.getClass().getName().endsWith(".SkinnableBlockEntity"))
                    throw new IllegalArgumentException("请用扳手点选时装工坊车体");
                if (json.isEmpty()) {
                    owner.getPersistentData().remove(KEY);
                    player.sendSystemMessage(Component.literal("已恢复车厢默认路线"));
                } else {
                    var plan = JSON.fromJson(json,CabinPlan.class);
                    if (plan==null) throw new IllegalArgumentException("车厢路线为空");
                    var car = ModelSeats.configured(level,owner,plan);
                    owner.getPersistentData().putString(KEY,JSON.toJson(plan));
                    player.sendSystemMessage(Component.literal("已应用车厢路线 · 客门 "+car.doors.size()
                            +" · 座位 "+plan.seats.size()+" · 站位 "+plan.stands.size()));
                }
                owner.setChanged();
                CrewService.refreshModels(level);
            } catch (IllegalArgumentException invalid) {
                player.sendSystemMessage(Component.literal("车厢路线无效 · "+invalid.getMessage()));
            } catch (ReflectiveOperationException | LinkageError | com.google.gson.JsonParseException | NullPointerException invalid) {
                player.sendSystemMessage(Component.literal("请检查工坊模型、门扇和车厢标记"));
            }
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("cabin_1").optional().playToServer(Apply.TYPE,Apply.CODEC,
                (p,ctx) -> ctx.enqueueWork(() -> p.apply((ServerPlayer)ctx.player())));
    }
}
