package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;

/** Optional OSP telemetry. Keys are local sublevels, never the rendered world position. */
public final class SteamAccess {
    private SteamAccess() {}
    public enum Reading {
        STEAM_TRAVEL, STEAM_THROTTLE, STEAM_EXHAUST, STEAM_SLIP_MPS,
        STEAM_BOILER, STEAM_CYLINDER, STEAM_WATER, STEAM_FIRE, STEAM_CUTOFF,
        STEAM_COAL_KG, STEAM_WATER_KG, STEAM_SAFETY, STEAM_INJECT, STEAM_DRAIN,
        STEAM_WHISTLE, STEAM_AUTO, STEAM_SPEED, STEAM_MR, STEAM_BP, STEAM_BC, STEAM_IBC,
        STEAM_AUTO_REQUEST, STEAM_BLOWER, STEAM_COAL, STEAM_MANIFOLD, STEAM_FEED_KPA, STEAM_AUX, STEAM_ER
    }
    private static final Reading[] CHANNELS=Reading.values();
    private record Frame(long tick, float[] samples) {}
    private static final Map<SubLevel,Frame> FRAMES=new WeakHashMap<>();

    public static double sample(Level level,BlockPos pos,String channel) {
        if(level==null || pos==null || channel==null)return Double.NaN;
        var body=Sable.HELPER.getContaining(level,pos);
        if(body==null)return Double.NaN;
        Frame frame;
        synchronized(FRAMES){frame=FRAMES.get(body);}
        if(frame==null || level.getGameTime()-frame.tick>20)return Double.NaN;
        for(var reading:CHANNELS)if(reading.name().equals(channel))return frame.samples[reading.ordinal()];
        return Double.NaN;
    }

    public record Telemetry(BlockPos anchor, UUID body, long tick, float[] values) implements CustomPacketPayload {
        public static final Type<Telemetry> TYPE=new Type<>(ReverserAddon.path("steam"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Telemetry> CODEC=StreamCodec.of((b,v)->{
            b.writeBlockPos(v.anchor);
            b.writeUUID(v.body);
            b.writeVarLong(v.tick);
            for(float value:v.values)b.writeFloat(value);
        },b->{
            var anchor=b.readBlockPos();
            var body=b.readUUID();
            long tick=b.readVarLong();
            var values=new float[CHANNELS.length];
            for(int i=0;i<values.length;i++)values[i]=b.readFloat();
            return new Telemetry(anchor,body,tick,values);
        });
        public Type<Telemetry> type(){return TYPE;}
        public void accept(Level level){
            var local=Sable.HELPER.getContaining(level,anchor);
            if(local!=null && local.getUniqueId().equals(body)){
                synchronized(FRAMES){
                    var previous = FRAMES.get(local);
                    if (previous == null || previous.tick < tick) FRAMES.put(local,new Frame(tick,values));
                }
            }
        }
    }

    public static void publish(ServerLevel level,SubLevel body,BlockPos anchor,Vec3 point,float[] values) {
        synchronized(FRAMES){FRAMES.put(body,new Frame(level.getGameTime(),values));}
        if(level.getGameTime()%2!=0)return;
        var packet=new Telemetry(anchor,body.getUniqueId(),level.getGameTime(),values);
        for(var player:level.players())if(player.position().distanceToSqr(point)<192*192 && (level.getGameTime()%4==0 || player.isPassenger()))
            PacketDistributor.sendToPlayer(player,packet);
    }
}