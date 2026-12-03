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

    public OmiyaSignalBlockEntity(BlockPos pos, BlockState state) { super(OmiyaBlocks.OMIYA_SIGNAL_BE.get(), pos, state); }
    public String binding() { return binding; }
    public void setBinding(String value) { binding = value == null ? "" : value; setChanged(); }
    public String direction() { return direction; }
    public void setDirection(String value) { direction = value == null ? "forward" : value; setChanged(); }
    public int power() { return lastPower; }

    public static void tick(net.minecraft.world.level.Level level0, BlockPos pos, BlockState state, OmiyaSignalBlockEntity be) {
        if (!(level0 instanceof ServerLevel level)) return;
        if (level.getGameTime() % 2 != 0) return;
        int requested = be.binding.isBlank() ? 9 : SignalRuntimeAccess.provider().aspectPower(be.binding, be.direction);
        int power = requested == 0 || requested == 3 || requested == 6 || requested == 9 ? requested : 9;
        if (power != be.lastPower || state.getValue(OmiyaSignalBlock.POWER) != power) {
            be.lastPower = power;
            level.setBlock(pos, state.setValue(OmiyaSignalBlock.POWER, power), 3);
            level.updateNeighborsAt(pos, state.getBlock());
            be.setChanged();
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.saveAdditional(tag, provider); tag.putString("Binding", binding); tag.putString("Direction", direction); }
    @Override protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.loadAdditional(tag, provider); binding = tag.getString("Binding"); direction = tag.getString("Direction"); }
}
