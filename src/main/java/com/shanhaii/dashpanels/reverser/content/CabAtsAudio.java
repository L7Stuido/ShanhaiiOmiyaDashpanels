package com.shanhaii.dashpanels.reverser.content;

import java.util.*;
import java.util.function.Consumer;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class CabAtsAudio {
    public static final int END_CHIME = 4;
    public record Sound(UUID source, BlockPos anchor, int mask) implements CustomPacketPayload {
        static final Type<Sound> TYPE=new Type<>(ReverserAddon.path("ats_audio"));
        static final StreamCodec<RegistryFriendlyByteBuf,Sound> CODEC=StreamCodec.of(
            (b,p)->{b.writeUUID(p.source);b.writeBlockPos(p.anchor);b.writeByte(p.mask);},
            b->new Sound(b.readUUID(),b.readBlockPos(),b.readUnsignedByte()));
        public Type<Sound> type(){return TYPE;}
    }
    public static Consumer<Sound> receive=p->{};
    public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("ats_audio_1").playToClient(Sound.TYPE,Sound.CODEC,(p,c)->c.enqueueWork(()->receive.accept(p)));
    }

    private static final Map<ServerPlayer,Map<UUID,Sound>> previous=new WeakHashMap<>();
    static void sync(ServerLevel level,Map<UUID,TrainControlModule> active){
        for(var player:level.players()){
            var before=previous.get(player);
            if(before==null && active.isEmpty())continue;
            var unheard=before==null ? new HashMap<UUID,Sound>() : new HashMap<>(before);
            var next=new HashMap<UUID,Sound>();
            active.forEach((id,desk)->{
                if(player.position().distanceToSqr(CouplingPanels.worldPoint(desk))>64*64)return;
                var last=unheard.remove(id);
                int mask=desk.protection.soundMask();
                if(mask==0){
                    if(last!=null)PacketDistributor.sendToPlayer(player,new Sound(id,desk.getParentPos(),END_CHIME));
                    return;
                }
                var sound=new Sound(id,desk.getParentPos(),mask);
                next.put(id,sound);
                if(!sound.equals(last)||level.getGameTime()%20==0)PacketDistributor.sendToPlayer(player,sound);
            });
            unheard.forEach((id,old)->PacketDistributor.sendToPlayer(player,new Sound(id,old.anchor,0)));
            if(next.isEmpty())previous.remove(player);else previous.put(player,next);
        }
    }
}
