package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;

public final class MarkerPackets {
    public static java.util.function.Consumer<List<ParkingMarkers.Marker>> client=markers->{};
    public static void register(RegisterPayloadHandlersEvent event){event.registrar("parking_2").playToClient(Data.TYPE,Data.CODEC,(p,c)->c.enqueueWork(()->client.accept(p.markers)));}
    public static void send(ServerPlayer p){PacketDistributor.sendToPlayer(p,new Data(List.copyOf(ParkingMarkers.get(p.getServer()).all())));}
    public static void broadcast(MinecraftServer server){server.getPlayerList().getPlayers().forEach(MarkerPackets::send);}
    private static void writeId(RegistryFriendlyByteBuf b,UUID id){b.writeBoolean(id!=null);if(id!=null)b.writeUUID(id);}
    private static UUID readId(RegistryFriendlyByteBuf b){return b.readBoolean()?b.readUUID():null;}
    public record Data(List<ParkingMarkers.Marker> markers) implements CustomPacketPayload {
        public static final Type<Data> TYPE=new Type<>(ReverserAddon.path("parking_markers"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Data> CODEC=StreamCodec.of((b,p)->{
            b.writeVarInt(p.markers.size());for(var m:p.markers){b.writeUUID(m.id());b.writeUtf(m.name(),64);b.writeUtf(m.dimension(),128);b.writeUtf(m.edgeId(),512);b.writeUtf(m.fromNodeId(),256);b.writeDouble(m.position());b.writeVec3(m.world());b.writeUtf(m.purpose(),64);writeId(b,m.stationId());writeId(b,m.trackId());}
        },b->{int n=b.readVarInt();if(n<0||n>4096)throw new IllegalArgumentException("Invalid marker count");var list=new ArrayList<ParkingMarkers.Marker>();for(int i=0;i<n;i++)list.add(new ParkingMarkers.Marker(b.readUUID(),b.readUtf(64),b.readUtf(128),b.readUtf(512),b.readUtf(256),b.readDouble(),b.readVec3(),b.readUtf(64),readId(b),readId(b)));return new Data(List.copyOf(list));});
        @Override public Type<Data> type(){return TYPE;}
    }
}
