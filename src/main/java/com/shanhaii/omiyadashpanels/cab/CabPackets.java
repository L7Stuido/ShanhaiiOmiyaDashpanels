package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;
import java.util.function.Consumer;

public final class CabPackets {
    public static Consumer<DeskDisplaySync.Update> displayHandler = p -> {};
    public static Consumer<Data> clientHandler = data -> {};
    public static Consumer<ParkingOptions> parkingHandler = data -> {};
    public static Consumer<Delta> deltaHandler = data -> {};
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("cab_10");
        registrar.playToClient(DeskDisplaySync.Update.TYPE, DeskDisplaySync.Update.CODEC, (p, ctx) -> ctx.enqueueWork(() -> displayHandler.accept(p)));
        registrar.playToClient(Data.TYPE, Data.CODEC, (p, ctx) -> ctx.enqueueWork(() -> clientHandler.accept(p)));
        registrar.playToClient(Delta.TYPE,Delta.CODEC,(p,ctx)->ctx.enqueueWork(()->deltaHandler.accept(p)));
        registrar.playToClient(ParkingOptions.TYPE,ParkingOptions.CODEC,(p,ctx)->ctx.enqueueWork(()->parkingHandler.accept(p)));
        registrar.playToServer(SelectService.TYPE,SelectService.CODEC,(p,ctx)->ctx.enqueueWork(()->ControlSessions.selectService((ServerPlayer)ctx.player(),p)));
        registrar.playToServer(SelectParking.TYPE,SelectParking.CODEC,(p,ctx)->ctx.enqueueWork(()->ControlSessions.selectParking((ServerPlayer)ctx.player(),p)));
        registrar.playToServer(Layout.TYPE, Layout.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ControlSessions.saveLayout((ServerPlayer) ctx.player(), p)));
    }
    private static int count(RegistryFriendlyByteBuf buf, int max) {
        int n = buf.readVarInt(); if (n < 0 || n > max) throw new IllegalArgumentException("Invalid cab payload count"); return n;
    }
    private static void writeLayout(RegistryFriendlyByteBuf buf, Map<String, CabBindings.Widget> layout) {
        if (layout.size() > CabBindings.MAX_WIDGETS) throw new IllegalArgumentException("Too many HUD widgets");
        buf.writeVarInt(layout.size()); layout.forEach((k, w) -> {
            buf.writeUtf(k, 180); buf.writeDouble(w.x()); buf.writeDouble(w.y()); buf.writeDouble(w.scale()); buf.writeBoolean(w.hidden());buf.writeVarInt(w.layer());buf.writeUtf(w.group(),32);buf.writeVarInt(w.anchor());buf.writeDouble(w.opacity());buf.writeVarInt(w.decimals());buf.writeUtf(w.format(),128);
        });
    }
    private static Map<String, CabBindings.Widget> readLayout(RegistryFriendlyByteBuf buf) {
        Map<String, CabBindings.Widget> layout = new LinkedHashMap<>(); int n = count(buf, CabBindings.MAX_WIDGETS);
        for (int i = 0; i < n; i++) layout.put(buf.readUtf(180), new CabBindings.Widget(buf.readDouble(),buf.readDouble(),buf.readDouble(),buf.readBoolean(),buf.readVarInt(),buf.readUtf(32),buf.readVarInt(),buf.readDouble(),buf.readVarInt(),buf.readUtf(128)));
        return Map.copyOf(layout);
    }
    public record ParkingChoice(UUID id,String name,double distance){}
    public record ServiceChoice(UUID id,String label){}
    public record ParkingOptions(UUID cab,List<ParkingChoice> choices,UUID selected,List<ServiceChoice> services) implements CustomPacketPayload{
        public ParkingOptions(UUID cab,List<ParkingChoice> choices,UUID selected){this(cab,choices,selected,List.of());}
        public static final Type<ParkingOptions> TYPE=new Type<>(ReverserAddon.path("cab_parking_options"));
        public static final StreamCodec<RegistryFriendlyByteBuf,ParkingOptions> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.cab);b.writeBoolean(p.selected!=null);if(p.selected!=null)b.writeUUID(p.selected);b.writeVarInt(p.choices.size());
            for(var c:p.choices){b.writeUUID(c.id);b.writeUtf(c.name,160);b.writeDouble(c.distance);}b.writeVarInt(p.services.size());for(var c:p.services){b.writeUUID(c.id);b.writeUtf(c.label,384);}
        },b->{UUID cab=b.readUUID(),selected=b.readBoolean()?b.readUUID():null;int n=count(b,32);var choices=new ArrayList<ParkingChoice>();for(int i=0;i<n;i++)choices.add(new ParkingChoice(b.readUUID(),b.readUtf(160),b.readDouble()));int m=count(b,2048);var services=new ArrayList<ServiceChoice>();for(int i=0;i<m;i++)services.add(new ServiceChoice(b.readUUID(),b.readUtf(384)));return new ParkingOptions(cab,List.copyOf(choices),selected,List.copyOf(services));});
        @Override public Type<ParkingOptions> type(){return TYPE;}
    }
    public record SelectService(UUID cab,UUID service) implements CustomPacketPayload{
        public static final Type<SelectService> TYPE=new Type<>(ReverserAddon.path("cab_select_service"));
        public static final StreamCodec<RegistryFriendlyByteBuf,SelectService> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.cab);b.writeUUID(p.service);},b->new SelectService(b.readUUID(),b.readUUID()));
        @Override public Type<SelectService> type(){return TYPE;}
    }
    public record SelectParking(UUID cab,UUID marker) implements CustomPacketPayload{
        public static final Type<SelectParking> TYPE=new Type<>(ReverserAddon.path("cab_select_parking"));
        public static final StreamCodec<RegistryFriendlyByteBuf,SelectParking> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.cab);b.writeBoolean(p.marker!=null);if(p.marker!=null)b.writeUUID(p.marker);},b->new SelectParking(b.readUUID(),b.readBoolean()?b.readUUID():null));
        @Override public Type<SelectParking> type(){return TYPE;}
    }
    public record Layout(UUID cab, Map<String, CabBindings.Widget> widgets,boolean shared,long expectedRevision) implements CustomPacketPayload {
        public Layout(UUID cab,Map<String,CabBindings.Widget> widgets){this(cab,widgets,false,0);}
        public static final Type<Layout> TYPE = new Type<>(ReverserAddon.path("cab_layout"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Layout> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeUUID(p.cab); writeLayout(buf, p.widgets);buf.writeBoolean(p.shared);buf.writeLong(p.expectedRevision);
        }, buf -> new Layout(buf.readUUID(), readLayout(buf),buf.readBoolean(),buf.readLong()));
        @Override public Type<Layout> type() { return TYPE; }
    }
    public record Data(UUID cab, List<CabTelemetry.Row> rows, Map<String, CabBindings.Widget> layout,Map<String,CabBindings.Widget> sharedLayout,long layoutRevision,boolean canEditShared) implements CustomPacketPayload {
        public Data(UUID cab,List<CabTelemetry.Row> rows,Map<String,CabBindings.Widget> layout){this(cab,rows,layout,layout,0,false);}
        public static final Type<Data> TYPE = new Type<>(ReverserAddon.path("cab_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeUUID(p.cab); writeLayout(buf, p.layout);writeLayout(buf,p.sharedLayout);buf.writeLong(p.layoutRevision);buf.writeBoolean(p.canEditShared);
            if (p.rows.size() > CabBindings.MAX_WIDGETS) throw new IllegalArgumentException("Too many cab readings");
            buf.writeVarInt(p.rows.size()); for (var r : p.rows) {
                buf.writeUtf(r.key(), 180); buf.writeUtf(r.name(), 128); ComponentSerialization.STREAM_CODEC.encode(buf,r.state());buf.writeUtf(r.imageUrl(),2048);buf.writeVarInt(r.keyHints().size());r.keyHints().forEach((k,v)->{buf.writeUtf(k,64);buf.writeVarInt(v);});
                buf.writeBoolean(r.display() != null);
                if (r.display() != null) DeskDisplay.CODEC.encode(buf, r.display());
                var a = r.appearance();
                buf.writeResourceLocation(a.type()); buf.writeBoolean(a.black()); buf.writeFloat(a.angle());
                buf.writeFloat(a.first()); buf.writeFloat(a.second()); buf.writeBoolean(a.present());
                buf.writeBoolean(a.ready()); buf.writeBoolean(a.active()); buf.writeVarInt(a.detail()); buf.writeFloat(a.diameter());
                buf.writeFloat(a.rectangleLength()); buf.writeFloat(a.rectangleWidth()); buf.writeFloat(a.flashHz());
                if (r.readings().size() > 8) throw new IllegalArgumentException("Too many instrument channels");
                buf.writeVarInt(r.readings().size()); for (var v : r.readings()) {
                    buf.writeUtf(v.channel(), 128); buf.writeDouble(v.value()); buf.writeUtf(v.unit(), 32); buf.writeDouble(v.min()); buf.writeDouble(v.max());buf.writeBoolean(v.available());buf.writeLong(v.ageTicks());
                }
            }
        }, buf -> {
            UUID cab = buf.readUUID(); var layout = readLayout(buf);var shared=readLayout(buf);long revision=buf.readLong();boolean canEdit=buf.readBoolean(); int n = count(buf, CabBindings.MAX_WIDGETS);
            List<CabTelemetry.Row> rows = new ArrayList<>(); for (int i = 0; i < n; i++) {
                String key = buf.readUtf(180), name = buf.readUtf(128); var state=ComponentSerialization.STREAM_CODEC.decode(buf);String image=buf.readUtf(2048);int hints=count(buf,16);var keys=new LinkedHashMap<String,Integer>();for(int k=0;k<hints;k++)keys.put(buf.readUtf(64),buf.readVarInt());
                var display = buf.readBoolean() ? DeskDisplay.CODEC.decode(buf) : null;
                var appearance = new CabTelemetry.Appearance(buf.readResourceLocation(), buf.readBoolean(),
                        finite(buf), finite(buf), finite(buf), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), finite(buf),
                        finite(buf), finite(buf), finite(buf));
                List<CabTelemetry.Reading> values = new ArrayList<>(); int m = count(buf, 8);
                for (int j = 0; j < m; j++) values.add(new CabTelemetry.Reading(buf.readUtf(128),buf.readDouble(),buf.readUtf(32),buf.readDouble(),buf.readDouble(),buf.readBoolean(),buf.readLong()));
                rows.add(new CabTelemetry.Row(key,name,state,List.copyOf(values),appearance,image,Map.copyOf(keys),display));
            }
            return new Data(cab, List.copyOf(rows), layout,shared,revision,canEdit);
        });
        @Override public Type<Data> type() { return TYPE; }
    }
    /** Full manifests are periodic; ordered reliable deltas carry only changed rows between them. */
    public record Delta(Data changed,List<String> removed,boolean layoutChanged) implements CustomPacketPayload {
        public static final Type<Delta> TYPE=new Type<>(ReverserAddon.path("cab_delta"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Delta> CODEC=StreamCodec.of((b,p)->{
            Data.CODEC.encode(b,p.changed);b.writeBoolean(p.layoutChanged);b.writeVarInt(p.removed.size());for(String key:p.removed)b.writeUtf(key,180);
        },b->{var data=Data.CODEC.decode(b);boolean layout=b.readBoolean();int n=count(b,CabBindings.MAX_WIDGETS);var removed=new ArrayList<String>();for(int i=0;i<n;i++)removed.add(b.readUtf(180));return new Delta(data,List.copyOf(removed),layout);});
        public static Delta between(Data before, Data after) {
            boolean layouts = before.layoutRevision != after.layoutRevision || before.canEditShared != after.canEditShared
                    || !before.layout.equals(after.layout) || !before.sharedLayout.equals(after.sharedLayout);
            var changed = new ArrayList<CabTelemetry.Row>();
            List<String> removed = List.of();
            int index = 0;
            // Most samples have identical panel order. Only index the tail after a structural change.
            while (index < before.rows.size() && index < after.rows.size()) {
                var old = before.rows.get(index);
                var row = after.rows.get(index);
                if (!old.key().equals(row.key())) break;
                if (!old.equals(row)) changed.add(row);
                index++;
            }
            if (index < before.rows.size() || index < after.rows.size()) {
                var previous = new HashMap<String, CabTelemetry.Row>();
                for (int i = index; i < before.rows.size(); i++) {
                    var row = before.rows.get(i);
                    previous.put(row.key(), row);
                }
                for (int i = index; i < after.rows.size(); i++) {
                    var row = after.rows.get(i);
                    if (!row.equals(previous.remove(row.key()))) changed.add(row);
                }
                removed = List.copyOf(previous.keySet());
            }
            var data = new Data(after.cab, List.copyOf(changed), layouts ? after.layout : Map.of(),
                    layouts ? after.sharedLayout : Map.of(), after.layoutRevision, after.canEditShared);
            return new Delta(data, removed, layouts);
        }

        public Data apply(Data previous) {
            if (previous == null || !previous.cab.equals(changed.cab)) return null;
            List<CabTelemetry.Row> rows = previous.rows;
            if (removed.isEmpty() && changed.rows.size() == 1) {
                var replacement = changed.rows.getFirst();
                var copy = new ArrayList<>(rows);
                int i = 0;
                while (i < rows.size() && !rows.get(i).key().equals(replacement.key())) i++;
                if (i == rows.size()) copy.add(replacement);
                else copy.set(i, replacement);
                rows = List.copyOf(copy);
            } else if (!changed.rows.isEmpty() || !removed.isEmpty()) {
                var merged = new LinkedHashMap<String, CabTelemetry.Row>();
                previous.rows.forEach(r -> merged.put(r.key(), r));
                removed.forEach(merged::remove);
                changed.rows.forEach(r -> merged.put(r.key(), r));
                rows = List.copyOf(merged.values());
            } else if (!layoutChanged) {
                return previous;
            }
            return new Data(changed.cab, rows, layoutChanged ? changed.layout : previous.layout,
                    layoutChanged ? changed.sharedLayout : previous.sharedLayout, changed.layoutRevision, changed.canEditShared);
        }
        @Override public Type<Delta> type(){return TYPE;}
    }
    private static float finite(RegistryFriendlyByteBuf buf) {
        float value = buf.readFloat();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite cab model state");
        return value;
    }
}
