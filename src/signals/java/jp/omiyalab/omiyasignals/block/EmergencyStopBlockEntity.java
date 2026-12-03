package jp.omiyalab.omiyasignals.block;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Tracks loaded emergency buttons so a saved stop can be reflected back into
 * the block state after a world reload without scanning every block in a chunk.
 */
public final class EmergencyStopBlockEntity extends BlockEntity {
    public static final Set<EmergencyStopBlockEntity> LOADED = ConcurrentHashMap.newKeySet();

    public EmergencyStopBlockEntity(BlockPos pos, BlockState state) {
        super(OmiyaBlocks.EMERGENCY_STOP_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (getLevel() != null && !getLevel().isClientSide) {
            LOADED.add(this);
            if (getLevel() instanceof ServerLevel server) {
                SignalRuntimeAccess.provider().syncEmergencyButton(server, getBlockPos());
            }
        }
    }

    @Override
    public void setRemoved() {
        LOADED.remove(this);
        super.setRemoved();
    }

    public static void syncLoaded(MinecraftServer server) {
        for (EmergencyStopBlockEntity button : LOADED) {
            if (button == null || button.isRemoved() || !(button.getLevel() instanceof ServerLevel level)
                || (server != null && level.getServer() != server)) {
                continue;
            }
            SignalRuntimeAccess.provider().syncEmergencyButton(level, button.getBlockPos());
        }
    }

    public static void clearLoaded() {
        LOADED.clear();
    }
}
