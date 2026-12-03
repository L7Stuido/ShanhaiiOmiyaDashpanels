package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;
import java.util.function.Consumer;

/** Bounded monitor pages. Requests contain an authorized session token, not a world lookup. */
public final class TrainControlPackets {
    public static final int MAX_ROWS = 12;
    public static Consumer<Data> clientHandler = data -> { };
    private TrainControlPackets() { }
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("train_monitor_2");
        registrar.playToServer(Query.TYPE, Query.CODEC, (packet, context) ->
                context.enqueueWork(() -> TrainControlMonitor.query((ServerPlayer) context.player(), packet)));
        registrar.playToServer(Disconnect.TYPE, Disconnect.CODEC, (packet, context) ->
                context.enqueueWork(() -> TrainControlMonitor.disconnect((ServerPlayer) context.player(), packet)));
        registrar.playToClient(Data.TYPE, Data.CODEC, (packet, context) ->
                context.enqueueWork(() -> clientHandler.accept(packet)));
    }
    public record Query(UUID token, int generation, boolean source, int page, int size, String filter,
                        boolean close, boolean panels) implements CustomPacketPayload {
        public Query(UUID token, int generation, boolean source, int page, int size, String filter, boolean close) {
            this(token, generation, source, page, size, filter, close, false);
        }
        public static final Type<Query> TYPE = new Type<>(ReverserAddon.path("train_monitor_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Query> CODEC = StreamCodec.of((buf, q) -> {
            buf.writeUUID(q.token); buf.writeVarInt(q.generation); buf.writeBoolean(q.source);
            buf.writeVarInt(q.page); buf.writeVarInt(q.size); buf.writeUtf(q.filter, 128); buf.writeBoolean(q.close); buf.writeBoolean(q.panels);
        }, buf -> new Query(buf.readUUID(), buf.readVarInt(), buf.readBoolean(), buf.readVarInt(),
                buf.readVarInt(), buf.readUtf(128), buf.readBoolean(), buf.readBoolean()));
        @Override public Type<Query> type() { return TYPE; }
    }
    public record Disconnect(UUID token, int generation, UUID panel) implements CustomPacketPayload {
        public static final Type<Disconnect> TYPE = new Type<>(ReverserAddon.path("train_monitor_disconnect"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Disconnect> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeUUID(p.token); buf.writeVarInt(p.generation); buf.writeUUID(p.panel);
        }, buf -> new Disconnect(buf.readUUID(), buf.readVarInt(), buf.readUUID()));
        @Override public Type<Disconnect> type() { return TYPE; }
    }
    public record Row(String name, Component typeName, String location, Component state, Component peer,
                      String match) { }
    public record Panel(UUID id, String name, String location) { }
    public record Data(UUID token, boolean open, int generation, boolean valid, int status, boolean transmitter,
                       int vehicles, String localLabel, String sourceLabel, int page, int total,
                       boolean source, boolean panels, List<Row> rows, List<Panel> panelRows) implements CustomPacketPayload {
        public Data(UUID token, boolean open, int generation, boolean valid, int status, boolean transmitter,
                    int vehicles, String localLabel, String sourceLabel, int page, int total,
                    boolean source, List<Row> rows) {
            this(token, open, generation, valid, status, transmitter, vehicles, localLabel, sourceLabel,
                    page, total, source, false, rows, List.of());
        }
        public static final Type<Data> TYPE = new Type<>(ReverserAddon.path("train_monitor_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC = StreamCodec.of((buf, d) -> {
            buf.writeUUID(d.token); buf.writeBoolean(d.open); buf.writeVarInt(d.generation); buf.writeBoolean(d.valid);
            buf.writeVarInt(d.status); buf.writeBoolean(d.transmitter); buf.writeVarInt(d.vehicles);
            buf.writeUtf(d.localLabel, 160); buf.writeUtf(d.sourceLabel, 160); buf.writeVarInt(d.page);
            buf.writeVarInt(d.total); buf.writeBoolean(d.source); buf.writeBoolean(d.panels);
            if (d.rows.size() > MAX_ROWS) throw new IllegalArgumentException("Too many monitor rows");
            buf.writeVarInt(d.rows.size());
            for (Row r : d.rows) {
                buf.writeUtf(r.name, 128); ComponentSerialization.STREAM_CODEC.encode(buf, r.typeName);
                buf.writeUtf(r.location, 96); ComponentSerialization.STREAM_CODEC.encode(buf, r.state);
                ComponentSerialization.STREAM_CODEC.encode(buf, r.peer); buf.writeUtf(r.match, 32);
            }
            if (d.panelRows.size() > 32) throw new IllegalArgumentException("Too many cab panels");
            buf.writeVarInt(d.panelRows.size());
            for (Panel p : d.panelRows) {
                buf.writeUUID(p.id()); buf.writeUtf(p.name(), 128); buf.writeUtf(p.location(), 96);
            }
        }, buf -> {
            UUID token = buf.readUUID(); boolean open = buf.readBoolean(); int generation = buf.readVarInt();
            boolean valid = buf.readBoolean(); int status = buf.readVarInt(); boolean transmitter = buf.readBoolean();
            int vehicles = buf.readVarInt(); String local = buf.readUtf(160), sourceLabel = buf.readUtf(160);
            int page = buf.readVarInt(), total = buf.readVarInt(); boolean source = buf.readBoolean(), panels = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > MAX_ROWS) throw new IllegalArgumentException("Invalid monitor row count");
            List<Row> rows = new ArrayList<>(count);
            for (int i = 0; i < count; i++) rows.add(new Row(buf.readUtf(128),
                    ComponentSerialization.STREAM_CODEC.decode(buf), buf.readUtf(96),
                    ComponentSerialization.STREAM_CODEC.decode(buf), ComponentSerialization.STREAM_CODEC.decode(buf), buf.readUtf(32)));
            int panelCount = buf.readVarInt();
            if (panelCount < 0 || panelCount > 32) throw new IllegalArgumentException("Invalid cab panel count");
            List<Panel> panelRows = new ArrayList<>(panelCount);
            for (int i = 0; i < panelCount; i++) panelRows.add(new Panel(buf.readUUID(), buf.readUtf(128), buf.readUtf(96)));
            return new Data(token, open, generation, valid, status, transmitter, vehicles, local, sourceLabel,
                    page, total, source, panels, List.copyOf(rows), List.copyOf(panelRows));
        });
        @Override public Type<Data> type() { return TYPE; }
    }
}
