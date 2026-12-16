package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Sound state belongs to one physical car, not its consist or its plot coordinates. */
public final class VehicleAudioAccess {
    private VehicleAudioAccess() {}

    private static final int HORN = 1, BELL = 2, ENGINE = 4, REPLACES_HORN = 8, EXTERNAL = 16;
    private static final Map<SubLevel, Sample> FRAMES = new WeakHashMap<>();
    private record Sample(long received, State state) {}

    private static State current(BlockEntity node) {
        if (node == null || node.isRemoved() || node.getLevel() == null) return null;
        var level = node.getLevel();
        var body = Sable.HELPER.getContaining(level, node.getBlockPos());
        Sample frame;
        synchronized (FRAMES) { frame = FRAMES.get(body); }
        return frame == null || level.getGameTime() - frame.received > 16 ? null : frame.state;
    }

    /** Load, electric braking, wheel slip in m/s, horn, bell, engine running, RPM fraction. */
    public static float[] sample(BlockEntity bogey) {
        var frame = current(bogey);
        if (frame == null) return null;
        return new float[] { frame.load, frame.electricBrake, frame.slip,
                frame.bit(HORN), frame.bit(BELL), frame.bit(ENGINE), frame.rpm };
    }

    // The optional player is a client-only class. Never link or initialize it on a server.
    private static final class Playback {
        static final boolean AVAILABLE = VehicleAudioAccess.class.getClassLoader()
                .getResource("cn/v16diesel/client/VehicleSounds.class") != null;
    }

    public static boolean replacesHorn(BlockEntity whistle) {
        if (!Playback.AVAILABLE) return false;
        var state = current(whistle);
        return state != null && state.bit(REPLACES_HORN) != 0;
    }

    public static boolean external(Level level, BlockPos pos) {
        if (!Playback.AVAILABLE) return false;
        Sample frame;
        synchronized (FRAMES) { frame = FRAMES.get(Sable.HELPER.getContaining(level, pos)); }
        return frame != null && level.getGameTime() - frame.received <= 16 && frame.state.bit(EXTERNAL) != 0;
    }

    public record State(BlockPos anchor, UUID body, long tick, float load, float electricBrake, float slip,
                        int flags, float rpm) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ReverserAddon.path("vehicle_audio"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of((buf, state) -> {
            buf.writeBlockPos(state.anchor);
            buf.writeUUID(state.body);
            buf.writeLong(state.tick);
            buf.writeFloat(state.load);
            buf.writeFloat(state.electricBrake);
            buf.writeFloat(state.slip);
            buf.writeByte(state.flags);
            buf.writeFloat(state.rpm);
        }, buf -> new State(buf.readBlockPos(), buf.readUUID(), buf.readLong(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readUnsignedByte(), buf.readFloat()));

        @Override public Type<State> type() { return TYPE; }
        private int bit(int mask) { return (flags & mask) != 0 ? 1 : 0; }
        public void accept(Level level) {
            var car = Sable.HELPER.getContaining(level, anchor);
            if (car == null || !car.getUniqueId().equals(body)) return;
            synchronized (FRAMES) {
                var previous = FRAMES.get(car);
                if (previous == null || previous.state.tick <= tick)
                    FRAMES.put(car, new Sample(level.getGameTime(), this));
            }
        }
    }

    private static float fraction(double value) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 0, 1) : 0;
    }

    public static void publish(ServerSubLevel car, BlockPos anchor, double load, double electricBrake, double slip,
                               boolean horn, boolean bell, boolean running, double rpm, boolean replacesHorn, boolean external) {
        var level = car.getLevel();
        long now = level.getGameTime();
        int flags = (horn ? HORN : 0) | (bell ? BELL : 0) | (running ? ENGINE : 0)
                | (replacesHorn ? REPLACES_HORN : 0) | (external ? EXTERNAL : 0);
        State state;
        synchronized (FRAMES) {
            var old = FRAMES.get(car);
            if (old != null && old.state.flags == flags && now - old.received < 4) return;
            state = new State(anchor, car.getUniqueId(), now, fraction(load), fraction(electricBrake),
                    Double.isFinite(slip) ? (float) slip : 0, flags, running ? fraction(rpm) : 0);
            FRAMES.put(car, new Sample(now, state));
        }
        var point = car.logicalPose().transformPosition(Vec3.atCenterOf(anchor));
        for (var player : level.players()) {
            if (player.position().distanceToSqr(point) <= 192 * 192) PacketDistributor.sendToPlayer(player, state);
        }
    }
}
