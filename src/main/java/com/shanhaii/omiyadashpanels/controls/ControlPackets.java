package com.shanhaii.omiyadashpanels.controls;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class ControlPackets {
    public static final int MAX_INPUTS = 64;
    public static Consumer<Session> clientSessionHandler = active -> {};

    private ControlPackets() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("controls_3");
        registrar.playToServer(Select.TYPE, Select.CODEC, (packet, context) ->
                context.enqueueWork(() -> ControlSessions.select((ServerPlayer) context.player(), packet.pos())));
        registrar.playToServer(Frame.TYPE, Frame.CODEC, (packet, context) ->
                context.enqueueWork(() -> ControlSessions.receiveNetwork((ServerPlayer) context.player(), packet)));
        registrar.playToClient(Session.TYPE, Session.CODEC, (packet, context) ->
                context.enqueueWork(() -> clientSessionHandler.accept(packet)));
    }

    public record Select(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Select> TYPE = new Type<>(ReverserAddon.path("controls_select"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Select> CODEC = StreamCodec.of(
                (buf, value) -> buf.writeBlockPos(value.pos), buf -> new Select(buf.readBlockPos()));
        @Override public Type<Select> type() { return TYPE; }
    }

    public record TargetInput(BlockPos pos, String module, String action, float value) {}

    public record Ticket(UUID body, int end, UUID session, long topology) {
        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(body);
            buf.writeByte(end);
            buf.writeUUID(session);
            buf.writeVarLong(topology);
        }
        private static Ticket read(RegistryFriendlyByteBuf buf) {
            return new Ticket(buf.readUUID(), buf.readByte(), buf.readUUID(), buf.readVarLong());
        }
    }

    public record Frame(int[] keys, List<TargetInput> inputs, boolean exit, Ticket ticket, long sequence)
            implements CustomPacketPayload {
        /** Trusted, local server automation has no wire credentials. */
        public Frame(int[] keys, List<TargetInput> inputs, boolean exit) {
            this(keys, inputs, exit, null, 0);
        }
        public static final Type<Frame> TYPE = new Type<>(ReverserAddon.path("controls_frame"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
                (buf, value) -> {
                    if (value.keys.length > MAX_INPUTS || value.inputs.size() > MAX_INPUTS) {
                        throw new IllegalArgumentException("Too many control inputs");
                    }
                    value.ticket.write(buf);
                    buf.writeVarLong(value.sequence);
                    buf.writeBoolean(value.exit);
                    buf.writeVarIntArray(value.keys);
                    buf.writeVarInt(value.inputs.size());
                    for (TargetInput input : value.inputs) {
                        buf.writeBlockPos(input.pos);
                        buf.writeUtf(input.module, 128);
                        buf.writeUtf(input.action, 32);
                        buf.writeFloat(input.value);
                    }
                }, buf -> {
                    var ticket = Ticket.read(buf);
                    long sequence = buf.readVarLong();
                    boolean exit = buf.readBoolean();
                    int[] keys = buf.readVarIntArray(MAX_INPUTS);
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_INPUTS) throw new IllegalArgumentException("Invalid input count");
                    List<TargetInput> inputs = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        inputs.add(new TargetInput(buf.readBlockPos(), buf.readUtf(128), buf.readUtf(32), buf.readFloat()));
                    }
                    return new Frame(keys, List.copyOf(inputs), exit, ticket, sequence);
                });
        @Override public Type<Frame> type() { return TYPE; }
    }

    public record Session(boolean active, BlockPos anchor, boolean seated, Ticket ticket) implements CustomPacketPayload {
        public Session(boolean active) { this(active, BlockPos.ZERO, false, null); }
        public static final Type<Session> TYPE = new Type<>(ReverserAddon.path("controls_session"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Session> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeBoolean(value.active); buf.writeBlockPos(value.anchor); buf.writeBoolean(value.seated);
                    if (value.active) value.ticket.write(buf);
                },
                buf -> {
                    boolean active = buf.readBoolean();
                    return new Session(active, buf.readBlockPos(), buf.readBoolean(), active ? Ticket.read(buf) : null);
                });
        @Override public Type<Session> type() { return TYPE; }
    }
}
