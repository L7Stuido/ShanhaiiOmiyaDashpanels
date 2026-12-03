package jp.omiyalab.omiyasignals.block;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class AtsSafetyBlockEntity extends BlockEntity {
    private final jp.omiyalab.omiyasignals.rail.AtsPulseService ats=new jp.omiyalab.omiyasignals.rail.AtsPulseService();
    public AtsSafetyBlockEntity(BlockPos pos, BlockState state) { super(OmiyaBlocks.ATS_SAFETY_BE.get(), pos, state); }
    public static void tick(net.minecraft.world.level.Level level0, BlockPos pos, BlockState state, AtsSafetyBlockEntity be) {
        if (!(level0 instanceof ServerLevel level)) return;
        boolean powered=be.ats.sample(SignalRuntimeAccess.provider().sampleTrain(level,pos),level.getGameTime());
        if(level.getBlockState(pos).getValue(AtsSafetyBlock.POWERED)!=powered) {
            level.setBlock(pos,level.getBlockState(pos).setValue(AtsSafetyBlock.POWERED,powered),3);
            level.updateNeighborsAt(pos,state.getBlock());
        }
        be.setChanged();
    }

    @Override protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.saveAdditional(tag, provider); ats.save(tag); }
    @Override protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider) { super.loadAdditional(tag, provider); ats.load(tag); }
}
