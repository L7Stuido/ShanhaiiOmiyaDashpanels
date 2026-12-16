package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Every update stands alone. No delta base, credentials, or replayable input is sent to observers. */
public record DriveSnapshot(UUID body, BlockPos anchor, long tick, long topology, int end,
                            boolean automatic, boolean emergency, boolean ats,
                            float speed, float bp, float bc, float ibc, float force) implements CustomPacketPayload {
    public static final Type<DriveSnapshot> TYPE = new Type<>(ReverserAddon.path("drive_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf,DriveSnapshot> CODEC = StreamCodec.of((b,p) -> {
        b.writeUUID(p.body);
        b.writeBlockPos(p.anchor);
        b.writeVarLong(p.tick);
        b.writeVarLong(p.topology);
        b.writeByte(p.end);
        b.writeBoolean(p.automatic);
        b.writeBoolean(p.emergency);
        b.writeBoolean(p.ats);
        b.writeFloat(p.speed);
        b.writeFloat(p.bp);
        b.writeFloat(p.bc);
        b.writeFloat(p.ibc);
        b.writeFloat(p.force);
    }, b -> new DriveSnapshot(b.readUUID(),b.readBlockPos(),b.readVarLong(),b.readVarLong(),b.readByte(),
            b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readFloat(),b.readFloat(),b.readFloat(),
            b.readFloat(),b.readFloat()));

    public Type<DriveSnapshot> type() { return TYPE; }

    private static final Map<SubLevel,DriveSnapshot> latest = new WeakHashMap<>();

    public static DriveSnapshot sample(Level level, BlockPos pos) {
        var local = Sable.HELPER.getContaining(level,pos);
        synchronized (latest) {
            var value = latest.get(local);
            return value != null && level.getGameTime() - value.tick <= 30 ? value : null;
        }
    }

    public void accept(Level level) {
        var local = Sable.HELPER.getContaining(level,anchor);
        if (local == null || !body.equals(local.getUniqueId())) return;
        synchronized (latest) {
            var old = latest.get(local);
            if (old == null || old.tick < tick) latest.put(local,this);
        }
    }

    public static void publish(ServerLevel level, TrainControlModule desk, PhysicalTraction.Status status) {
        var local = CouplingPanels.body(desk);
        if (local == null) return;
        long now = level.getGameTime();
        int end = ControlSessions.activeEnd(desk);
        var packet = new DriveSnapshot(local.getUniqueId(),desk.getParentPos(),now,ControlSessions.topology(desk),
                end,desk.automatic(),desk.emergency() || desk.protection.tripped(),desk.atsEnabled(),
                (float)status.speedKmh(),(float)status.bp(),(float)status.bc(),(float)status.ibc(),(float)status.tractionKN());
        DriveSnapshot old;
        synchronized (latest) { old = latest.put(local,packet); }
        boolean edge = old == null || old.end != end || old.topology != packet.topology
                || old.automatic != packet.automatic || old.emergency != packet.emergency || old.ats != packet.ats;
        if (!edge && now % 2 != 0) return;
        var point = CouplingPanels.worldPoint(desk);
        for (var player : level.players()) {
            if (player.position().distanceToSqr(point) > 192*192) continue;
            if (edge || now%4 == 0 || ControlSessions.authorizesPanel(player,desk))
                PacketDistributor.sendToPlayer(player,packet);
        }
    }
}
