package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.cab.WorkshopSeats;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/** Independent of service runs. The visual assistant has no entity, collision or control ticket. */
public record FiremanFrame(UUID body, BlockPos anchor, int direction, Vec3 cushion, long tick)
        implements CustomPacketPayload {
    private static final Type<FiremanFrame> TYPE = new Type<>(ReverserAddon.path("fireman_seat"));
    public static Consumer<FiremanFrame> receive = packet -> {};
    private static final StreamCodec<RegistryFriendlyByteBuf,FiremanFrame> CODEC = StreamCodec.of((b,p) -> {
        b.writeUUID(p.body);
        b.writeBlockPos(p.anchor);
        b.writeByte(p.direction);
        b.writeVec3(p.cushion);
        b.writeLong(p.tick);
    }, b -> new FiremanFrame(b.readUUID(),b.readBlockPos(),b.readByte(),b.readVec3(),b.readLong()));

    @Override public Type<FiremanFrame> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("crew_fireman_1").optional().playToClient(TYPE,CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }

    private static final Map<ServerLevel,Map<UUID,FiremanFrame>> active = new WeakHashMap<>();

    static void clear() { active.clear(); }

    static void tick(ServerLevel level, Set<TrainControlModule> controls) {
        long now = level.getGameTime();
        var last = active.get(level);
        Map<UUID,FiremanFrame> next = null;
        for (var control : controls) {
            if (!control.traction().steam() || !control.traction().full() || !control.isTransmitter()
                    || control.status()!=TrainControlModule.TRANSMITTING) continue;
            int number = control.steam.automaticSeat(now);
            if (number<=0 || !(CouplingPanels.body(control) instanceof ServerSubLevel body) || body.isRemoved()) continue;
            var cab = PhysicalTraction.cab(control);
            if (cab==null || cab.forward==null || cab.forward!=cab.savedDirection()
                    || Sable.HELPER.getContaining(level,cab.seat)!=body) continue;
            UUID id = body.getUniqueId();
            if (next!=null && next.containsKey(id)) continue;
            int facing = cab.forward.get2DDataValue();
            var old = last==null ? null : last.get(id);
            boolean refresh = old==null || !cab.seat.equals(old.anchor) || old.direction!=facing || now-old.tick>=5;
            var packet = old;
            if (refresh) {
                var seat = WorkshopSeats.assistantSeat(level,cab.seat,number);
                if (seat==null) continue;
                packet = new FiremanFrame(id,cab.seat,facing,seat,now);
                var center = body.logicalPose().transformPosition(cab.seat.getCenter());
                for (var player : level.players()) {
                    if (player.distanceToSqr(center)<128*128 && player.connection.hasChannel(TYPE))
                        PacketDistributor.sendToPlayer(player,packet);
                }
            }
            if (next==null) next = new HashMap<>();
            next.put(id,packet);
        }
        if (last!=null) for (var entry : last.entrySet()) {
            if (next!=null && next.containsKey(entry.getKey())) continue;
            var prior=entry.getValue();
            var remove=new FiremanFrame(prior.body,prior.anchor,-1,Vec3.ZERO,now);
            for (var player : level.players()) {
                if (player.connection.hasChannel(TYPE)) PacketDistributor.sendToPlayer(player,remove);
            }
        }
        if (next!=null) active.put(level,next);
        else if (last!=null) active.remove(level);
    }
}
