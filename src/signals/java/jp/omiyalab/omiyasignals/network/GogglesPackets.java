package jp.omiyalab.omiyasignals.network;

import com.simibubi.create.content.equipment.goggles.GogglesItem;
import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.config.GogglesConfig;
import jp.omiyalab.omiyasignals.rail.GogglesScene.*;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.*;
import java.util.function.Consumer;

public final class GogglesPackets {
    private static final int PAGE_SIZE = 48;
    public static Consumer<Page> receive = page -> {};
    public record Request(int generation,int radius) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:goggles_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of(
                (b,p)->{b.writeVarInt(p.generation);b.writeVarInt(p.radius);}, b->new Request(b.readVarInt(),b.readVarInt()));
        public Type<Request> type(){return TYPE;}
    }
    public record Page(int generation,ResourceLocation dimension,boolean first,boolean last,List<Mark> marks) implements CustomPacketPayload {
        public static final Type<Page> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:goggles_scene"));
        static final StreamCodec<RegistryFriendlyByteBuf,Page> CODEC=StreamCodec.of((b,p)->{
            b.writeVarInt(p.generation);b.writeResourceLocation(p.dimension);b.writeBoolean(p.first);b.writeBoolean(p.last);
            b.writeCollection(p.marks,(buf,m)->{
                buf.writeEnum(m.kind());buf.writeInt(m.color());buf.writeUtf(m.label(),500);
                buf.writeCollection(m.points(),(v,pos)->v.writeVec3(pos));
            });
        },b->{
            int generation=b.readVarInt();var dim=b.readResourceLocation();boolean first=b.readBoolean(),last=b.readBoolean();
            var marks=b.readCollection(RegistryFriendlyByteBuf.limitValue(ArrayList::new,PAGE_SIZE),buf->new Mark(
                    buf.readEnum(Kind.class),buf.readInt(),buf.readUtf(500),
                    buf.readCollection(RegistryFriendlyByteBuf.limitValue(ArrayList::new,67),v->v.readVec3())));
            return new Page(generation,dim,first,last,marks);
        });
        public Type<Page> type(){return TYPE;}
    }
    public static void register(PayloadRegistrar registrar){
        registrar.playToServer(Request.TYPE,Request.CODEC,(p,ctx)->OmiyaEvents.goggles((ServerPlayer)ctx.player(),p));
        registrar.playToClient(Page.TYPE,Page.CODEC,(p,ctx)->receive.accept(p));
    }
    public static final class Stream {
        private record Sent(int tick,int generation,ResourceLocation dimension,List<Mark> marks){}
        private final Map<UUID,Sent> players=new HashMap<>();
        public void forget(ServerPlayer player){players.remove(player.getUUID());}
        public void request(ServerPlayer player,Request req,RailSnapshotService snapshots){
            if(!player.connection.hasChannel(Page.TYPE))return;
            int now=player.getServer().getTickCount();
            var previous=players.get(player.getUUID());
            if(previous!=null && now-previous.tick<5)return;
            if(!GogglesItem.isWearingGoggles(player) || req.radius<=0){forget(player);return;}
            int radius=Math.min(req.radius,GogglesConfig.MAX_RADIUS);
            var dim=player.level().dimension().location();
            var marks=snapshots.gogglesScene().nearby(dim.toString(),player.position(),radius);
            players.put(player.getUUID(),new Sent(now,req.generation,dim,marks));
            if(previous!=null && previous.generation==req.generation && dim.equals(previous.dimension) && marks.equals(previous.marks))return;
            for(int i=0;i==0 || i<marks.size();i+=PAGE_SIZE){
                int end=Math.min(i+PAGE_SIZE,marks.size());
                PacketDistributor.sendToPlayer(player,new Page(req.generation,dim,i==0,end==marks.size(),marks.subList(i,end)));
            }
        }
    }
}
