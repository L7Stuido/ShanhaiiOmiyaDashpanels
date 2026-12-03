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
import java.util.function.Consumer;

public final class ControlPackets {
    public static final int MAX_INPUTS = 64;
    public static Consumer<Session> clientSessionHandler = active -> {};

    private ControlPackets() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("controls_2");
        registrar.playToServer(Select.TYPE, Select.CODEC, (packet, context) ->
                context.enqueueWork(() -> ControlSessions.select((ServerPlayer) context.player(), packet.pos())));
        registrar.playToServer(Frame.TYPE, Frame.CODEC, (packet, context) ->
                context.enqueueWork(() -> ControlSessions.receive((ServerPlayer) context.player(), packet)));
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

    public record Frame(int[] keys, List<TargetInput> inputs, boolean exit) implements CustomPacketPayload {
        public static final Type<Frame> TYPE = new Type<>(ReverserAddon.path("controls_frame"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
                (buf, value) -> {
                    if (value.keys.length > MAX_INPUTS || value.inputs.size() > MAX_INPUTS) {
                        throw new IllegalArgumentException("Too many control inputs");
                    }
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
                    boolean exit = buf.readBoolean();
                    int[] keys = buf.readVarIntArray(MAX_INPUTS);
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_INPUTS) throw new IllegalArgumentException("Invalid input count");
                    List<TargetInput> inputs = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        inputs.add(new TargetInput(buf.readBlockPos(), buf.readUtf(128), buf.readUtf(32), buf.readFloat()));
                    }
                    return new Frame(keys, List.copyOf(inputs), exit);
                });
        @Override public Type<Frame> type() { return TYPE; }
    }

    public record Session(boolean active, BlockPos anchor, boolean seated) implements CustomPacketPayload {
        public Session(boolean active) { this(active, BlockPos.ZERO, false); }
        public static final Type<Session> TYPE = new Type<>(ReverserAddon.path("controls_session"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Session> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeBoolean(value.active); buf.writeBlockPos(value.anchor); buf.writeBoolean(value.seated); },
                buf -> new Session(buf.readBoolean(), buf.readBlockPos(), buf.readBoolean()));
        @Override public Type<Session> type() { return TYPE; }
    }
}
