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
    private record Sample(long received, AirState frame) {}

    private static AirState current(BlockEntity node) {
        if (node == null || node.isRemoved() || node.getLevel() == null) return null;
        return current(node.getLevel(), node.getBlockPos());
    }

    private static AirState current(Level level, BlockPos pos) {
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null || body.isRemoved()) return null;
        Sample sample;
        synchronized (FRAMES) { sample = FRAMES.get(body); }
        if (sample == null || !sample.frame.base.body.equals(body.getUniqueId())) return null;
        long age = level.getGameTime() - sample.received;
        return age < 0 || age > 16 ? null : sample.frame;
    }

    public static boolean engineRunning(Level level, BlockPos pos) {
        var frame = current(level, pos);
        return frame != null && frame.base.bit(ENGINE) != 0;
    }

    /** Load, electric braking, slip in m/s, horn, bell, running, RPM fraction, air brake fraction. */
    public static float[] sample(BlockEntity bogey) {
        var frame = current(bogey);
        return frame == null ? null : frame.values();
    }

    // The optional player is a client-only class. Never link or initialize it on a server.
    private static final class Playback {
        static final boolean AVAILABLE = VehicleAudioAccess.class.getClassLoader()
                .getResource("cn/v16diesel/client/VehicleSounds.class") != null;
    }

    public static boolean replacesHorn(BlockEntity whistle) {
        if (!Playback.AVAILABLE) return false;
        var state = current(whistle);
        return state != null && state.base.bit(REPLACES_HORN) != 0;
    }

    public static boolean external(Level level, BlockPos pos) {
        if (!Playback.AVAILABLE) return false;
        var state = current(level, pos);
        return state != null && state.base.bit(EXTERNAL) != 0;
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
            new AirState(this, 0).accept(level);
        }
    }

    /** Negotiated replacement for one legacy frame. A legacy frame also releases the air brake. */
    public record AirState(State base, float airBrake) implements CustomPacketPayload {
        public static final Type<AirState> TYPE = new Type<>(ReverserAddon.path("vehicle_audio_air"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AirState> CODEC = StreamCodec.of((buf, frame) -> {
            State.CODEC.encode(buf, frame.base);
            buf.writeFloat(frame.airBrake);
        }, buf -> new AirState(State.CODEC.decode(buf), buf.readFloat()));

        public AirState {
            airBrake = fraction(airBrake);
        }

        @Override public Type<AirState> type() { return TYPE; }

        float[] values() {
            return new float[] {base.load, base.electricBrake, base.slip, base.bit(HORN), base.bit(BELL),
                    base.bit(ENGINE), base.rpm, airBrake};
        }

        CustomPacketPayload payload(boolean supported) {
            return supported && airBrake > 0 ? this : base;
        }

        public void accept(Level level) {
            var car = Sable.HELPER.getContaining(level, base.anchor);
            if (car == null || car.isRemoved() || !car.getUniqueId().equals(base.body)) return;
            synchronized (FRAMES) {
                var previous = FRAMES.get(car);
                if (previous == null || previous.frame.base.tick <= base.tick)
                    FRAMES.put(car, new Sample(level.getGameTime(), this));
            }
        }
    }

    private static float fraction(double value) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 0, 1) : 0;
    }

    public static void publish(ServerSubLevel car, BlockPos anchor, double load, double electricBrake, double slip,
                               boolean horn, boolean bell, boolean running, double rpm, boolean replacesHorn, boolean external) {
        publish(car, anchor, load, electricBrake, slip, horn, bell, running, rpm, replacesHorn, external, 0);
    }

    public static void publish(ServerSubLevel car, BlockPos anchor, double load, double electricBrake, double slip,
                               boolean horn, boolean bell, boolean running, double rpm, boolean replacesHorn,
                               boolean external, double airBrake) {
        var level = car.getLevel();
        long now = level.getGameTime();
        int flags = (horn ? HORN : 0) | (bell ? BELL : 0) | (running ? ENGINE : 0)
                | (replacesHorn ? REPLACES_HORN : 0) | (external ? EXTERNAL : 0);
        float air = fraction(airBrake);
        AirState frame;
        synchronized (FRAMES) {
            var old = FRAMES.get(car);
            if (old != null && old.frame.base.flags == flags && now >= old.received && now - old.received < 4
                    && (old.frame.airBrake > 0) == (air > 0)
                    && (old.frame.base.load > 0) == (load > 0)) return;
            var state = new State(anchor, car.getUniqueId(), now, fraction(load), fraction(electricBrake),
                    Double.isFinite(slip) ? (float) slip : 0, flags, running ? fraction(rpm) : 0);
            frame = new AirState(state, air);
            FRAMES.put(car, new Sample(now, frame));
        }
        var point = car.logicalPose().transformPosition(Vec3.atCenterOf(anchor));
        for (var player : level.players()) {
            if (player.position().distanceToSqr(point) <= 192 * 192)
                PacketDistributor.sendToPlayer(player, frame.payload(air > 0 && player.connection.hasChannel(AirState.TYPE)));
        }
    }
}
