package jp.omiyalab.omiyasignals.network;

import java.util.*;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.Source;
import jp.omiyalab.omiyasignals.block.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class WaysidePackets {
    private WaysidePackets(){}
    public static java.util.function.Consumer<Choices> openClient = p -> {};
    private static final int BATCH_SIZE=24;
    public record Choices(BlockPos pos,int request,boolean first,boolean last,List<Source> sources) implements CustomPacketPayload {
        static final Type<Choices> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:signal_choices"));
        static final StreamCodec<RegistryFriendlyByteBuf,Choices> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeVarInt(p.request);b.writeBoolean(p.first);b.writeBoolean(p.last);b.writeVarInt(p.sources.size());
            for(var source:p.sources){
                b.writeUtf(source.key(),4096);b.writeUtf(source.label(),2048);b.writeVarInt(source.line().size());
                for(var v:source.line()){b.writeDouble(v.x());b.writeDouble(v.y());b.writeDouble(v.z());}
            }
        },b->{
            var pos=b.readBlockPos();int request=b.readVarInt();boolean first=b.readBoolean(),last=b.readBoolean();
            int count=b.readVarInt();
            if(count<0||count>BATCH_SIZE)throw new IllegalArgumentException("信号源分包大小无效");
            var sources=new ArrayList<Source>();
            for(int i=0;i<count;i++){
                var key=b.readUtf(4096);var label=b.readUtf(2048);int size=b.readVarInt();
                if(size<0||size>16)throw new IllegalArgumentException("轨段预览点数无效");
                var line=new ArrayList<SignalRuntimeAccess.Vec>(size);
                for(int j=0;j<size;j++)line.add(new SignalRuntimeAccess.Vec(b.readDouble(),b.readDouble(),b.readDouble()));
                sources.add(new Source(key,label,line));
            }
            return new Choices(pos,request,first,last,sources);
        });
        public Type<Choices> type(){return TYPE;}
    }
    public record Save(BlockPos pos, SignalSettings next, SignalSettings original) implements CustomPacketPayload {
        static final Type<Save> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:signal_save"));
        static final StreamCodec<RegistryFriendlyByteBuf,Save> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeNbt(p.next.save());b.writeNbt(p.original.save());
        },b->new Save(b.readBlockPos(),SignalSettings.read(b.readNbt()),SignalSettings.read(b.readNbt())));
        public Type<Save> type(){return TYPE;}
    }
    public static boolean wrench(net.minecraft.world.item.ItemStack item){return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).equals(ResourceLocation.parse("create:wrench"));}
    private static boolean mayEdit(ServerPlayer p, BlockPos pos){
        return p.mayBuild() && p.mayInteract(p.level(),pos) && p.canInteractWithBlock(pos,1) &&
                (wrench(p.getMainHandItem()) || wrench(p.getOffhandItem()));
    }
    public static List<Source> choices(ServerPlayer player,BlockPos pos,int radius){
        var world=player.serverLevel();var result=new ArrayList<>(SignalRuntimeAccess.provider().sources(world,pos,radius));
        for(var be:OmiyaSignalBlockEntity.LOADED){
            var at=be.getBlockPos();
            if(be.getLevel()!=world || pos.equals(at) || pos.distSqr(at)>(double)radius*radius || be.effectiveSource().startsWith("m;"))continue;
            result.add(new Source("m;"+at.asLong(),"复示信号机 "+at.toShortString(),List.of(new SignalRuntimeAccess.Vec(at.getX()+.5,at.getY()+.75,at.getZ()+.5))));
        }
        return result;
    }
    public static void open(ServerPlayer p,BlockPos pos){
        if(p.level().getBlockEntity(pos) instanceof OmiyaSignalBlockEntity be)sendChoices(p,pos,be.settings().radius(),0);
    }
    private static void sendChoices(ServerPlayer p,BlockPos pos,int radius,int request){
        if(!mayEdit(p,pos) || radius<1 || radius>SignalSettings.MAX_RADIUS || !(p.level().getBlockEntity(pos) instanceof OmiyaSignalBlockEntity))return;
        var sources=choices(p,pos,radius);
        for(int i=0;i==0 || i<sources.size();i+=BATCH_SIZE){
            int end=Math.min(i+BATCH_SIZE,sources.size());
            PacketDistributor.sendToPlayer(p,new Choices(pos,request,i==0,end==sources.size(),sources.subList(i,end)));
        }
    }
    public static boolean selectable(String key, List<Source> sources){
        var keys=new HashSet<String>();
        sources.forEach(s->keys.add(s.key()));
        if(keys.contains(key))return true;
        String[] f=key.split(";",-1);
        if(f.length!=4 || !Set.of("r","d").contains(f[0]))return false;
        String prefix=f[0]+";"+f[1]+";"+f[2]+";";
        return Arrays.stream(f[3].split(",",-1)).allMatch(id->!id.equals("*") && keys.contains(prefix+id));
    }
    public static java.util.function.Consumer<LampCode> receiveCode=p->{};
    public record Refresh(BlockPos pos,int radius,int request) implements CustomPacketPayload {
        static final Type<Refresh> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:refresh_sources"));
        static final StreamCodec<RegistryFriendlyByteBuf,Refresh> CODEC=StreamCodec.of(
                (b,p)->{b.writeBlockPos(p.pos);b.writeVarInt(p.radius);b.writeVarInt(p.request);},
                b->new Refresh(b.readBlockPos(),b.readVarInt(),b.readVarInt()));
        public Type<Refresh> type(){return TYPE;}
    }
    public record ReadPower(BlockPos pos,String key,int radius) implements CustomPacketPayload {
        static final Type<ReadPower> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:read_lamp"));
        static final StreamCodec<RegistryFriendlyByteBuf,ReadPower> CODEC=StreamCodec.of(
                (b,p)->{b.writeBlockPos(p.pos);b.writeUtf(p.key,4096);b.writeVarInt(p.radius);},b->new ReadPower(b.readBlockPos(),b.readUtf(4096),b.readVarInt()));
        public Type<ReadPower> type(){return TYPE;}
    }
    public record LampCode(BlockPos pos,String key,int power) implements CustomPacketPayload {
        static final Type<LampCode> TYPE=new Type<>(ResourceLocation.parse("omiyasignals:lamp_code"));
        static final StreamCodec<RegistryFriendlyByteBuf,LampCode> CODEC=StreamCodec.of(
                (b,p)->{b.writeBlockPos(p.pos);b.writeUtf(p.key,4096);b.writeByte(p.power);},b->new LampCode(b.readBlockPos(),b.readUtf(4096),b.readByte()));
        public Type<LampCode> type(){return TYPE;}
    }
    public static void register(PayloadRegistrar reg){
        reg.playToServer(Refresh.TYPE,Refresh.CODEC,(p,c)->{
            if(p.request!=0 && c.player() instanceof ServerPlayer player)sendChoices(player,p.pos,p.radius,p.request);
        });
        reg.playToClient(LampCode.TYPE,LampCode.CODEC,(p,c)->receiveCode.accept(p));
        reg.playToServer(ReadPower.TYPE,ReadPower.CODEC,(p,c)->{
            if(!(c.player() instanceof ServerPlayer player) || !mayEdit(player,p.pos) ||
                    !(player.level().getBlockEntity(p.pos) instanceof OmiyaSignalBlockEntity be))return;
            int code=SignalRuntimeAccess.provider().indication(p.key,p.pos).power();
            if(p.key.startsWith("m;")){
                code=9;
                try {
                    BlockPos at=BlockPos.of(Long.parseLong(p.key.substring(2)));
                    if(p.radius>=1 && p.radius<=SignalSettings.MAX_RADIUS && at.distSqr(p.pos)<=(double)p.radius*p.radius && player.level().hasChunkAt(at) && player.level().getBlockEntity(at) instanceof OmiyaSignalBlockEntity target)code=target.power();
                } catch(NumberFormatException ignored){}
            }
            PacketDistributor.sendToPlayer(player,new LampCode(p.pos,p.key,code));
        });
        reg.playToClient(Choices.TYPE,Choices.CODEC,(p,c)->openClient.accept(p));
        reg.playToServer(Save.TYPE,Save.CODEC,(p,c)->{
            if(!(c.player() instanceof ServerPlayer player)||!mayEdit(player,p.pos) ||
                    !(player.level().getBlockEntity(p.pos) instanceof OmiyaSignalBlockEntity be))return;
            if(!be.settings().equals(p.original)){
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("信号机配置已变化，请重新打开"));return;
            }
            if(!p.next.source().equals(p.original.source()) && !p.next.source().isEmpty() &&
                    !selectable(p.next.source(),choices(player,p.pos,p.next.radius()))){
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("所选来源已不在探测范围内，请重新选择"));return;
            }
            be.configure(p.next);
        });
    }
}
