package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Marker entity for ATS-SOUTPUT; signal lookup is owned by AtsSBlockEntity. */
public final class AtsSOutputBlockEntity extends PneumaticEndpointBlockEntity {
    private static final Object LOCK = new Object();
    private static final Set<AtsSOutputBlockEntity> INSTANCES =
            Collections.newSetFromMap(new IdentityHashMap<>());
    public AtsSOutputBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.ATS_SOUTPUT.get(), pos, state);
    }

    @Override public void onLoad() {
        super.onLoad();
        synchronized (LOCK) {
            INSTANCES.add(this);
        }
    }

    @Override public void setRemoved() {
        synchronized (LOCK) {
            INSTANCES.remove(this);
        }
        super.setRemoved();
    }

    public static void notifyFor(final AtsSBlockEntity source) {
        final List<AtsSOutputBlockEntity> outputs;
        synchronized (LOCK) {
            outputs = List.copyOf(INSTANCES);
        }
        for (final AtsSOutputBlockEntity output : outputs) {
            if (output.isRemoved() || output.getLevel() == null || output.getLevel().isClientSide() != source.getLevel().isClientSide()) continue;
            if (AtsSBlockEntity.samePhysicalBody(source.getLevel(), source.getBlockPos(), output.getLevel(), output.getBlockPos())) {
                output.getLevel().updateNeighborsAt(output.getBlockPos(), output.getBlockState().getBlock());
                output.getLevel().updateNeighbourForOutputSignal(output.getBlockPos(), output.getBlockState().getBlock());
            }
        }
    }
}
