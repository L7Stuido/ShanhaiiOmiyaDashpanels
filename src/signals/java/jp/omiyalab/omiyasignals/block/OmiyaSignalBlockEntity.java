package jp.omiyalab.omiyasignals.block;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class OmiyaSignalBlockEntity extends BlockEntity {
    private String binding = "";
    private String direction = "forward";
    private int lastPower = 9;
    private SignalSettings settings=SignalSettings.DEFAULT;
    private String destination="";
    public SignalSettings settings(){return settings;}
    public String destination(){return destination;}
    public String effectiveSource(){return settings.source().isEmpty()?binding:settings.source();}
    public String diagramSource(){
        String source=effectiveSource();
        if(source.startsWith("m;") && level instanceof ServerLevel world){
            try {
                var pos=BlockPos.of(Long.parseLong(source.substring(2)));
                if(world.hasChunkAt(pos) && world.getBlockEntity(pos) instanceof OmiyaSignalBlockEntity master
                        && !master.effectiveSource().startsWith("m;")) return master.effectiveSource();
            } catch(NumberFormatException ignored) {}
        }
        return source;
    }
    public void configure(SignalSettings next){settings=next;sync();}
    private void sync(){setChanged();if(level!=null && !level.isClientSide)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    public static final java.util.Set<OmiyaSignalBlockEntity> LOADED=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    @Override public void onLoad(){super.onLoad();if(level!=null&&!level.isClientSide)LOADED.add(this);}
    @Override public void setRemoved(){if(level!=null&&!level.isClientSide)LOADED.remove(this);super.setRemoved();}
    @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket(){return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);}
    @Override public CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider provider){return saveWithoutMetadata(provider);}

    public OmiyaSignalBlockEntity(BlockPos pos, BlockState state) { super(OmiyaBlocks.OMIYA_SIGNAL_BE.get(), pos, state); }
    public String binding() { return binding; }
    public void setBinding(String value) { binding = value == null ? "" : value; setChanged(); }
    public String direction() { return direction; }
    public void setDirection(String value) { direction = value == null ? "forward" : value; setChanged(); }
    public int power() { return lastPower; }

    public static void tick(net.minecraft.world.level.Level level0, BlockPos pos, BlockState state, OmiyaSignalBlockEntity be) {
        if (!(level0 instanceof ServerLevel level)) return;
        if (level.getGameTime() % 2 != 0) return;
        String source=be.effectiveSource();
        var indication=SignalRuntimeAccess.provider().indication(source,pos);
        if(source.startsWith("m;")){
            try{
                BlockPos target=BlockPos.of(Long.parseLong(source.substring(2)));
                if(level.hasChunkAt(target) && level.getBlockEntity(target) instanceof OmiyaSignalBlockEntity master
                        && !master.effectiveSource().startsWith("m;"))
                    indication=new SignalRuntimeAccess.Indication(master.power(),master.destination());
            }catch(NumberFormatException ignored){}
        }
        int requested=indication.power();
        int power = requested == 0 || requested == 3 || requested == 6 || requested == 9 ? requested : 9;
        if (!be.destination.equals(indication.destination()) || power != be.lastPower || state.getValue(OmiyaSignalBlock.POWER) != power) {
            be.lastPower = power;be.destination=indication.destination();
            level.setBlock(pos, state.setValue(OmiyaSignalBlock.POWER, power), 3);
            level.updateNeighborsAt(pos, state.getBlock());
            be.sync();
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.saveAdditional(tag, provider); tag.putString("Binding", binding); tag.putString("Direction", direction); tag.put("Wayside",settings.save());tag.putInt("Aspect",lastPower);tag.putString("Destination",destination); }
    @Override protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.loadAdditional(tag, provider); binding = tag.getString("Binding"); direction = tag.getString("Direction");settings=tag.contains("Wayside")?SignalSettings.read(tag.getCompound("Wayside")):SignalSettings.DEFAULT; lastPower=tag.contains("Aspect")?tag.getInt("Aspect"):9;destination=tag.getString("Destination"); }
}
