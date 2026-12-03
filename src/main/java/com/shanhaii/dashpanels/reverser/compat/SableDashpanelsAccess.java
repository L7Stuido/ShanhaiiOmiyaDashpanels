package com.shanhaii.dashpanels.reverser.compat;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Server-side lookup and update helpers for Dashpanels block entities in Sable plots. */
public final class SableDashpanelsAccess {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadLocal<ConfigurationSyncState> CONFIGURATION_SYNC = new ThreadLocal<>();
    private static final Map<ServerLevel, List<DelayedSync>> DELAYED_SYNCS = new WeakHashMap<>();
    private static final int DELAYED_SYNC_TICKS = 4;

    private record DelayedSync(BlockPos pos, UUID requester, int ticksLeft) {
    }

    /**
     * A configuration packet can cause several nested blockChanged/networkUpdate calls while
     * individual values are loaded. Keep those calls in a small transaction and publish only the
     * final BlockEntity snapshot after every value has been applied.
     */
    private static final class ConfigurationSyncState {
        private final ServerPlayer requester;
        private final Set<BlockEntity> pending = Collections.newSetFromMap(new IdentityHashMap<>());

        private ConfigurationSyncState(ServerPlayer requester) {
            this.requester = requester;
        }
    }

    private SableDashpanelsAccess() {
    }

    public static void beginConfigurationSync() {
        beginConfigurationSync(null);
    }

    public static void beginConfigurationSync(ServerPlayer requester) {
        CONFIGURATION_SYNC.set(new ConfigurationSyncState(requester));
    }

    /** Records the panel even when a third-party mixin prevents blockChanged from reaching us. */
    public static void trackConfigurationEntity(BlockEntity blockEntity) {
        ConfigurationSyncState state = CONFIGURATION_SYNC.get();
        if (state != null && blockEntity != null) {
            state.pending.add(blockEntity);
        }
    }

    public static void endConfigurationSync() {
        ConfigurationSyncState state = CONFIGURATION_SYNC.get();
        if (state == null) {
            return;
        }
        try {
            flushConfigurationSync(state);
        } finally {
            CONFIGURATION_SYNC.remove();
        }
    }

    /** Discards a failed transaction so a partially decoded packet is never published. */
    public static void abortConfigurationSync() {
        CONFIGURATION_SYNC.remove();
    }

    public static BlockEntity findBlockEntity(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }

        // A physical body's global coordinate can overlap a normal-world
        // coordinate. Resolve the plot-local chunk first so packets cannot be
        // applied to an unrelated cached BlockEntity.
        BlockEntity plotEntity = findServerSubLevelBlockEntity(level, pos);
        if (plotEntity != null) {
            return plotEntity;
        }

        try {
            return level.getBlockEntity(pos);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Resolves a block entity from the Sable server plot that owns {@code pos}.
     * Keeping this lookup separate from the ordinary level fallback lets packet
     * handlers remember that they found a physical panel even when Sable's
     * containing lookup is temporarily unavailable during a later GUI opening.
     */
    public static BlockEntity findServerSubLevelBlockEntity(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }

        ServerSubLevel subLevel = findServerSubLevel(level, pos);
        if (subLevel == null) {
            return null;
        }

        try {
            LevelPlot plot = subLevel.getPlot();
            if (plot == null) {
                return null;
            }

            // LevelPlot stores chunks in plot-local coordinates. Packet
            // positions and BlockEntity positions remain global.
            net.minecraft.world.level.ChunkPos localChunk = plot.toLocal(
                    new net.minecraft.world.level.ChunkPos(pos)
            );
            LevelChunk chunk = plot.getChunk(localChunk);
            return chunk == null ? null : chunk.getBlockEntity(pos);
        } catch (RuntimeException ignored) {
            // The plot may be between assembly and registration.
            return null;
        }
    }

    /** DBS validates channels against block state and BE together. Use the current
     * plot for both, including an empty result, instead of a recycled host chunk. */
    public static net.minecraft.world.level.block.state.BlockState cableBlockState(Level level, BlockPos pos) {
        ServerSubLevel body=findServerSubLevel(level,pos);
        if(body==null)return level.getBlockState(pos);
        var plot=body.getPlot();var chunk=plot.getChunk(plot.toLocal(new ChunkPos(pos)));
        return chunk==null?net.minecraft.world.level.block.Blocks.AIR.defaultBlockState():chunk.getBlockState(pos);
    }
    public static BlockEntity cableBlockEntity(Level level,BlockPos pos){
        return findServerSubLevel(level,pos)==null?level.getBlockEntity(pos):findServerSubLevelBlockEntity(level,pos);
    }

    public static boolean isInServerSubLevel(BlockEntity blockEntity) {
        if (blockEntity == null) {
            return false;
        }
        try {
            return SableCompanion.INSTANCE.getContaining(blockEntity) instanceof ServerSubLevel;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Checks the packet's host level and position directly. Plot block
     * entities can carry an embedded/local level on a dedicated server, so
     * resolving from the block entity itself is not always reliable there.
     */
    public static boolean isInServerSubLevel(Level level, BlockPos pos) {
        return findServerSubLevel(level, pos) != null;
    }

    /**
     * Notifies the Sable plot holder so its tracked clients receive a block-entity update.
     * Returns false for ordinary levels, allowing the caller to use Dashpanels' normal path.
     */
    public static boolean notifyBlockEntityChanged(BlockEntity blockEntity) {
        // Only the dedicated electronic-display configuration path needs an
        // immediate packet. All other blockChanged() calls must stay on
        // DashPanels/Sable's normal section update path (used by global module
        // position and rotation editing).
        ConfigurationSyncState state = CONFIGURATION_SYNC.get();
        // A config listener may touch another network member while the display
        // is being decoded. Only suppress the explicitly registered panel;
        // unrelated block entities must retain DashPanels/Sable's native path.
        if (state == null || blockEntity == null || !state.pending.contains(blockEntity)) {
            return false;
        }

        ServerSubLevel subLevel = findContainingServerSubLevel(blockEntity);
        if (subLevel == null || subLevel.getPlot() == null) {
            // Keep the transaction authoritative even while Sable is replacing
            // a Plot/embedded level. Falling through to BaseBlockEntity's
            // host chunk source here would enqueue a stale section snapshot.
            LOGGER.debug("Deferring electronic display sync lookup: beId={}, pos={}",
                    System.identityHashCode(blockEntity), blockEntity.getBlockPos());
            return true;
        }

        ChunkPos localChunk = subLevel.getPlot().toLocal(new ChunkPos(blockEntity.getBlockPos()));
        PlotChunkHolder holder = subLevel.getPlot().getChunkHolder(localChunk);
        if (holder == null) {
            LOGGER.debug("Deferring electronic display sync for unloaded Plot chunk: beId={}, pos={}, localChunk={}",
                    System.identityHashCode(blockEntity), blockEntity.getBlockPos(), localChunk);
            return true;
        }

        // Do not send an intermediate value. The final snapshot is emitted by endConfigurationSync.
        state.pending.add(blockEntity);
        return true;
    }

    private static ServerSubLevel findContainingServerSubLevel(BlockEntity blockEntity) {
        try {
            SubLevelAccess containing = SableCompanion.INSTANCE.getContaining(blockEntity);
            if (containing instanceof ServerSubLevel subLevel) {
                return subLevel;
            }
        } catch (RuntimeException ignored) {
            // Resolve through the host level below when a wrapped BE is in transit.
        }

        Level level = blockEntity.getLevel();
        return level == null ? null : findServerSubLevel(level, blockEntity.getBlockPos());
    }

    private static void flushConfigurationSync(ConfigurationSyncState state) {
        for (BlockEntity requestedEntity : state.pending) {
            try {
                flushConfigurationEntity(state, requestedEntity);
            } catch (RuntimeException failure) {
                // One malformed/replaced Plot entity must not prevent the
                // remaining transaction targets from being attempted.
                LOGGER.warn("Electronic display sync failed for entity: beId={}, pos={}",
                        System.identityHashCode(requestedEntity), requestedEntity.getBlockPos(), failure);
            }
        }
    }

    private static void flushConfigurationEntity(ConfigurationSyncState state, BlockEntity requestedEntity) {
        ServerSubLevel subLevel = findContainingServerSubLevel(requestedEntity);
        if (subLevel == null || subLevel.getPlot() == null) {
            LOGGER.warn("Electronic display sync skipped: no containing Sable plot, beId={}, pos={}",
                    System.identityHashCode(requestedEntity), requestedEntity.getBlockPos());
            flushRequesterFallback(state, requestedEntity);
            return;
        }

        // ServerSubLevel#getLevel is the host world even when the Plot chunk
        // carries a wrapped/embedded Level reference.
        ServerLevel serverLevel = subLevel.getLevel();
        BlockPos pos = requestedEntity.getBlockPos();
        ChunkPos globalChunk = new ChunkPos(pos);
        ChunkPos localChunk = subLevel.getPlot().toLocal(globalChunk);
        PlotChunkHolder holder = subLevel.getPlot().getChunkHolder(localChunk);
        BlockEntity authoritative = holder == null ? null : holder.getChunk().getBlockEntity(pos);
        if (authoritative == null) {
            authoritative = requestedEntity;
        }

        Packet<ClientGamePacketListener> update = null;
        RuntimeException packetFailure = null;
        try {
            update = authoritative.getUpdatePacket();
        } catch (RuntimeException failure) {
            packetFailure = failure;
        }

        int trackingCount = subLevel.getTrackingPlayers().size();
        Set<UUID> recipients = new HashSet<>();
        // The requester is the player who sent the configuration packet.  Add
        // it by UUID even if Sable has not refreshed its tracking set yet (or
        // the player is represented by a wrapped level during a plot update).
        // Resolution below still goes through the authoritative host level,
        // matching ServerSubLevel#playerSink semantics.
        if (state.requester != null) {
            recipients.add(state.requester.getUUID());
        }
        for (UUID uuid : subLevel.getTrackingPlayers()) {
            recipients.add(uuid);
        }

        int sent = 0;
        if (update != null) {
            for (UUID uuid : recipients) {
                Player tracked = serverLevel.getPlayerByUUID(uuid);
                if (!(tracked instanceof ServerPlayer player)) {
                    continue;
                }
                try {
                    player.connection.send(update);
                    sent++;
                } catch (RuntimeException sendFailure) {
                    LOGGER.warn("Electronic display sync send failed: player={}, pos={}", uuid, pos,
                            sendFailure);
                }
            }
        }

        // Keep the vanilla/Sable queue as a fallback when there was no usable
        // direct packet. The call is made on the host ServerLevel, never on a
        // wrapped Plot level.
        boolean nativeFallback = update == null || sent == 0;
        if (nativeFallback) {
            try {
                serverLevel.getChunkSource().blockChanged(pos);
            } catch (RuntimeException fallbackFailure) {
                LOGGER.warn("Electronic display native sync fallback failed: pos={}", pos,
                        fallbackFailure);
            }
        }

        String packetType = "none";
        int tagKeys = 0;
        String packetPos = "none";
        if (update instanceof ClientboundBlockEntityDataPacket dataPacket) {
            packetType = String.valueOf(dataPacket.getType());
            packetPos = String.valueOf(dataPacket.getPos());
            if (dataPacket.getTag() != null) {
                tagKeys = dataPacket.getTag().getAllKeys().size();
            }
        } else if (update != null) {
            packetType = update.getClass().getName();
        }
        LOGGER.info("Electronic display sync: beId={}, authoritativeId={}, beClass={}, pos={}, "
                        + "plotChunk={}, localChunk={}, holder={}, packetNull={}, packetFailure={}, packetPos={}, packetType={}, "
                        + "tagKeys={}, tracking={}, recipients={}, sent={}, nativeFallback={}",
                System.identityHashCode(requestedEntity), System.identityHashCode(authoritative),
                authoritative.getClass().getName(), pos, globalChunk, localChunk, holder != null,
                update == null, packetFailure == null ? "none" : packetFailure.getClass().getName(),
                packetPos, packetType, tagKeys, trackingCount, recipients.size(), sent, nativeFallback);
        queueDelayedSync(serverLevel, pos, state.requester);
    }

    public static void tick(ServerLevel level) {
        List<DelayedSync> pending;
        synchronized (DELAYED_SYNCS) {
            pending = DELAYED_SYNCS.get(level);
            if (pending == null || pending.isEmpty()) {
                return;
            }
            pending = new ArrayList<>(pending);
            DELAYED_SYNCS.remove(level);
        }
        for (DelayedSync sync : pending) {
            sendDelayedSync(level, sync);
            if (sync.ticksLeft() > 1) {
                queueDelayedSync(level, sync.pos(), sync.requester(), sync.ticksLeft() - 1);
            }
        }
    }

    private static void queueDelayedSync(ServerLevel level, BlockPos pos, ServerPlayer requester) {
        queueDelayedSync(level, pos, requester == null ? null : requester.getUUID(), DELAYED_SYNC_TICKS);
    }

    private static void queueDelayedSync(ServerLevel level, BlockPos pos, UUID requester, int ticks) {
        synchronized (DELAYED_SYNCS) {
            DELAYED_SYNCS.computeIfAbsent(level, ignored -> new ArrayList<>())
                    .add(new DelayedSync(pos, requester, ticks));
        }
    }

    private static void sendDelayedSync(ServerLevel level, DelayedSync sync) {
        BlockEntity entity = findServerSubLevelBlockEntity(level, sync.pos());
        if (entity == null || entity.isRemoved()) {
            return;
        }
        Packet<ClientGamePacketListener> update;
        try {
            update = entity.getUpdatePacket();
        } catch (RuntimeException failure) {
            return;
        }
        if (update == null) {
            return;
        }
        Set<UUID> recipients = new HashSet<>();
        if (sync.requester() != null) {
            recipients.add(sync.requester());
        }
        ServerSubLevel subLevel = findContainingServerSubLevel(entity);
        if (subLevel != null) {
            recipients.addAll(subLevel.getTrackingPlayers());
        }
        for (UUID uuid : recipients) {
            Player player = level.getPlayerByUUID(uuid);
            if (player instanceof ServerPlayer serverPlayer) {
                serverPlayer.connection.send(update);
            }
        }
    }

    private static void flushRequesterFallback(ConfigurationSyncState state, BlockEntity entity) {
        ServerPlayer requester = state.requester;
        if (requester == null) {
            return;
        }
        try {
            Packet<ClientGamePacketListener> update = entity.getUpdatePacket();
            if (update != null) {
                requester.connection.send(update);
                LOGGER.info("Electronic display sync requester fallback: beId={}, pos={}, sent=1, packetType={}",
                        System.identityHashCode(entity), entity.getBlockPos(), update.getClass().getName());
            } else {
                LOGGER.warn("Electronic display sync requester fallback had no packet: beId={}, pos={}",
                        System.identityHashCode(entity), entity.getBlockPos());
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Electronic display sync requester fallback failed: beId={}, pos={}",
                    System.identityHashCode(entity), entity.getBlockPos(), failure);
        }
    }

    public static boolean isWithinInteractionRange(Player player, BlockPos pos) {
        if (player == null || player.level() == null) {
            return false;
        }
        if (com.shanhaii.omiyadashpanels.controls.ControlSessions.authorizesInvocation(player, pos)) {
            return true;
        }

        // Sable patches Player.canInteractWithBlock to transform the eye
        // position into the physical sublevel's local space. Prefer that
        // authoritative check whenever it succeeds; the calculations below
        // remain as compatibility fallbacks for builds where the patch is not
        // present or a plot is being assembled.
        try {
            if (player.canInteractWithBlock(pos, 2.0D)) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // Continue with the projection/local-space fallbacks below.
        }

        if (findBlockEntity(player.level(), pos) instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel) {
            var eye = player.getEyePosition();
            var body = SableCompanion.INSTANCE.getContaining(panel);
            if (body != null) {
                var v = new org.joml.Vector3d(eye.x,eye.y,eye.z); body.logicalPose().transformPositionInverse(v);
                eye = new Vec3(v.x,v.y,v.z);
            }
            if (com.shanhaii.dashpanels.reverser.content.PanelGeometry.bounds(panel).inflate(player.blockInteractionRange()+2).contains(eye)) return true;
        }
        double reach = player.blockInteractionRange() + 2.0D;
        double maxDistance = reach * reach;
        double directDistance = player.position().distanceToSqr(pos.getCenter());
        double distance;
        try {
            // Entity positions are world-space while a panel block position
            // remains plot-local inside Sable. Project only the panel; feeding
            // the already-global player position back through
            // distanceSquaredWithSubLevels can apply a second pose transform.
            Vec3 panelPosition = SableCompanion.INSTANCE.projectOutOfSubLevel(
                    player.level(), pos.getCenter());
            distance = player.position().distanceToSqr(panelPosition);
        } catch (RuntimeException ignored) {
            // Keep ordinary interactions usable if an optional Sable implementation is unavailable.
            distance = directDistance;
        }
        if (distance <= maxDistance) {
            return true;
        }

        // Some dedicated-server Sable builds expose the panel's Plot-local
        // coordinates to packet handlers while the projection helper still
        // returns world coordinates. Permit the local-space comparison only
        // when the target position is known to belong to a server sublevel;
        // ordinary-world panels never take this fallback.
        return isInServerSubLevel(player.level(), pos) && directDistance <= maxDistance;
    }

    private static ServerSubLevel findServerSubLevel(Level level, BlockPos pos) {
        try {
            SubLevelAccess containing = SableCompanion.INSTANCE.getContaining(level, pos);
            return containing instanceof ServerSubLevel subLevel ? subLevel : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
