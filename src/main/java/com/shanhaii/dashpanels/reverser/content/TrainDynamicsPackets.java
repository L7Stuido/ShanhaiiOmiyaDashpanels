package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Time-stamped, per-vehicle longitudinal telemetry for the monitor and cab HUD. */
public final class TrainDynamicsPackets {
    public static final int MAX_CARS = 64;
    public static Consumer<Frame> clientHandler = frame -> { };

    private TrainDynamicsPackets() { }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("train_dynamics_2");
        registrar.playToServer(Query.TYPE, Query.CODEC, (packet, context) ->
                context.enqueueWork(() -> TrainControlMonitor.dynamics((net.minecraft.server.level.ServerPlayer) context.player(), packet)));
        registrar.playToClient(Frame.TYPE, Frame.CODEC, (packet, context) ->
                context.enqueueWork(() -> clientHandler.accept(packet)));
    }

    public record Query(UUID token) implements CustomPacketPayload {
        public static final Type<Query> TYPE = new Type<>(ReverserAddon.path("train_dynamics_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Query> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeUUID(packet.token()), buf -> new Query(buf.readUUID()));
        @Override public Type<Query> type() { return TYPE; }
    }

    /** Force values are kN and speed is km/h. NaN means that the physical reading is unavailable. */
    public record Car(UUID body, int order, double tractionKN, double resistanceKN, double brakeKN,
                      double speedKmh, boolean forceAvailable, boolean resistanceAvailable,
                      boolean resistanceEstimated, double bpKpa, double bcKpa) { }

    public record Frame(UUID stream, UUID train, long tick, int consistSize, boolean truncated,
                        String status, List<Car> cars) implements CustomPacketPayload {
        public Frame {
            status = status == null ? "" : status.substring(0, Math.min(96, status.length()));
            cars = List.copyOf(cars);
        }

        public static final Type<Frame> TYPE = new Type<>(ReverserAddon.path("train_dynamics_frame"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of((buf, frame) -> {
            if (frame.cars().size() > MAX_CARS) throw new IllegalArgumentException("Too many train vehicles");
            buf.writeUUID(frame.stream()); buf.writeUUID(frame.train()); buf.writeLong(frame.tick());
            buf.writeVarInt(frame.consistSize()); buf.writeBoolean(frame.truncated()); buf.writeUtf(frame.status(), 96);
            buf.writeVarInt(frame.cars().size());
            for (Car car : frame.cars()) {
                buf.writeUUID(car.body()); buf.writeVarInt(car.order());
                buf.writeDouble(car.tractionKN()); buf.writeDouble(car.resistanceKN());
                buf.writeDouble(car.brakeKN()); buf.writeDouble(car.speedKmh());
                int flags = (car.forceAvailable() ? 1 : 0) | (car.resistanceAvailable() ? 2 : 0)
                        | (car.resistanceEstimated() ? 4 : 0);
                buf.writeByte(flags); buf.writeDouble(car.bpKpa()); buf.writeDouble(car.bcKpa());
            }
        }, buf -> {
            UUID stream = buf.readUUID(), train = buf.readUUID(); long tick = buf.readLong();
            int consistSize = Math.clamp(buf.readVarInt(), 0, 4096); boolean truncated = buf.readBoolean();
            String status = buf.readUtf(96); int count = buf.readVarInt();
            if (count < 0 || count > MAX_CARS) throw new IllegalArgumentException("Invalid train vehicle count");
            List<Car> cars = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                UUID body = buf.readUUID(); int order = Math.clamp(buf.readVarInt(), 0, 4096);
                double traction = finiteOrNaN(buf.readDouble()); double resistance = finiteOrNaN(buf.readDouble());
                double brake = finiteOrNaN(buf.readDouble()); double speed = finiteOrNaN(buf.readDouble());
                int flags = buf.readUnsignedByte();
                cars.add(new Car(body, order, traction, resistance, brake, speed,
                        (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, finiteOrNaN(buf.readDouble()), finiteOrNaN(buf.readDouble())));
            }
            return new Frame(stream, train, tick, consistSize, truncated, status, cars);
        });

        @Override public Type<Frame> type() { return TYPE; }
    }

    private static double finiteOrNaN(double value) { return Double.isFinite(value) ? value : Double.NaN; }
}
