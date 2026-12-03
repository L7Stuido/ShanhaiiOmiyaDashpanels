package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/** Stores the server-synchronised redstone state for the ABB audio module. */
public final class HbBlockEntity extends BlockEntity {
    private boolean active;
    private static Consumer<HbBlockEntity> clientTickHook = node -> { };
    private static Consumer<HbBlockEntity> clientRemovalHook = node -> { };

    public HbBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.HB.get(), pos, state);
    }

    public static void tick(final Level level, final BlockPos pos, final BlockState state,
                            final HbBlockEntity node) {
        if (level.isClientSide) {
            clientTickHook.accept(node);
            return;
        }

        final int modularSignal = AirBrakeNetwork.fourSideSignal(level, pos, state);
        final boolean nextActive = modularSignal > 0 || level.getBestNeighborSignal(pos) > 0;
        if (node.active != nextActive) {
            node.active = nextActive;
            node.sync();
        } else {
            node.setChanged();
        }
    }

    public static void installClientAudioHooks(final Consumer<HbBlockEntity> tickHook,
                                                final Consumer<HbBlockEntity> removalHook) {
        clientTickHook = tickHook;
        clientRemovalHook = removalHook;
    }

    @Override
    public void setRemoved() {
        if (level != null && level.isClientSide) clientRemovalHook.accept(this);
        super.setRemoved();
    }

    public boolean isActive() {
        return active;
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("active", active);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        active = tag.getBoolean("active");
    }
}
