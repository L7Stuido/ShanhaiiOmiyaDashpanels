package com.shanhaii.dashpanels.reverser.mixin;

import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.compat.PendingPlotPacket;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CommandBlockEditScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Applies block-entity packets to Sable's physical Plot chunks.
 *
 * Sable keeps Plot chunks in the client level's chunk cache, but vanilla's
 * lookup can miss them while a Plot is being rebuilt.  The Plot itself owns
 * the authoritative chunk/BlockEntity map, so resolve that map before letting
 * the packet fall through to vanilla handling.
 */
@Mixin(ClientPacketListener.class)
public abstract class MixinClientPacketListener {
    @Unique
    private static final Logger LOGGER = LogUtils.getLogger();
    @Unique
    private static final long FALLBACK_LOG_INTERVAL_MS = 5_000L;
    @Unique
    private static final long PLOT_PACKET_REPLAY_TTL_NANOS = 2_000_000_000L;
    @Unique
    private static final int MAX_PENDING_PLOT_CHUNKS = 64;
    @Unique
    private static final Object FALLBACK_LOG_LOCK = new Object();
    @Unique
    private static final Map<String, Long> LAST_FALLBACK_LOG = new HashMap<>();
    /**
     * Sable can replace a physical Plot chunk immediately after the ordinary
     * BlockEntity packet for a configuration change. LevelChunk replacement
     * clears and recreates every BlockEntity, so retain the last electronic
     * display packet briefly and replay it after that replacement completes.
     */
    @Unique
    private static final Map<Long, Map<Long, PendingPlotPacket>> PENDING_PLOT_PACKETS = new HashMap<>();

    @Unique
    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotBlockEntityData(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            // Vanilla's ensureRunningOnSameThread schedules its own lambda and
            // returns; it does not re-enter this method.  Schedule the complete
            // handler here so Plot lookup is actually performed on the client
            // thread instead of being skipped on every network packet.
            ClientPacketListener listener = (ClientPacketListener) (Object) this;
            if (listener.getLevel() == null) {
                return;
            }
            minecraft.execute(() -> {
                shanhaii$rememberElectronicDisplayPacket(listener, packet);
                shanhaii$applyBlockEntityPacket(listener, packet);
            });
            ci.cancel();
            return;
        }

        ClientPacketListener listener = (ClientPacketListener) (Object) this;
        shanhaii$rememberElectronicDisplayPacket(listener, packet);
        shanhaii$applyBlockEntityPacket(listener, packet);
        ci.cancel();
    }

    /**
     * Runs after ClientPacketListener.updateLevelChunk(). Sable's
     * ClientChunkCache mixin may cancel replaceWithPacketData internally, but
     * that work is still synchronous inside updateLevelChunk, making this the
     * first stable point at which the rebuilt Plot BlockEntity can be found.
     */
    @Unique
    @Inject(
            method = "handleLevelChunkWithLight",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;"
                            + "updateLevelChunk(IILnet/minecraft/network/protocol/game/ClientboundLevelChunkPacketData;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void shanhaii$replayElectronicDisplayPacketAfterPlotChunk(
            ClientboundLevelChunkWithLightPacket chunkPacket, CallbackInfo ci) {
        ClientPacketListener listener = (ClientPacketListener) (Object) this;
        ClientLevel level = listener.getLevel();
        if (level == null) {
            return;
        }

        long now = System.nanoTime();
        ChunkPos chunkPos = new ChunkPos(chunkPacket.getX(), chunkPacket.getZ());
        Map<Long, PendingPlotPacket> packets = PENDING_PLOT_PACKETS.remove(chunkPos.toLong());
        shanhaii$discardExpiredPendingPackets(now);
        if (packets == null || packets.isEmpty()) {
            return;
        }

        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !container.inBounds(chunkPos) || container.getPlot(chunkPos) == null) {
            return;
        }

        for (PendingPlotPacket pending : packets.values()) {
            if (pending.level() == level && now - pending.receivedAtNanos() <= PLOT_PACKET_REPLAY_TTL_NANOS) {
                shanhaii$applyBlockEntityPacket(listener, pending.packet());
            }
        }
    }

    @Unique
    private static void shanhaii$applyBlockEntityPacket(ClientPacketListener listener,
                                                         ClientboundBlockEntityDataPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = listener.getLevel();
        if (level == null) {
            return;
        }

        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        BlockPos pos = packet.getPos();
        if (container == null || !container.inBounds(pos)) {
            shanhaii$applyVanillaBlockEntityPacket(listener, packet);
            return;
        }

        ChunkPos chunkPos = new ChunkPos(pos);
        LevelPlot plot = container.getPlot(chunkPos);
        // The container's coordinate range can overlap ordinary world chunks;
        // only treat an existing Plot as a Sable packet target.
        if (plot == null) {
            shanhaii$applyVanillaBlockEntityPacket(listener, packet);
            return;
        }

        ChunkPos localChunk = plot.toLocal(chunkPos);
        LevelChunk chunk = plot.getChunk(localChunk);
        BlockEntity entity = chunk == null ? null : chunk.getBlockEntity(pos);
        if (entity == null && chunk != null) {
            // A few Sable/client versions briefly expose a stale map key while
            // replacing a chunk.  Match the BE's own global position as a
            // narrowly-scoped recovery, without accepting another position.
            for (BlockEntity candidate : chunk.getBlockEntities().values()) {
                if (!candidate.isRemoved() && pos.equals(candidate.getBlockPos())) {
                    entity = candidate;
                    break;
                }
            }
        }

        if (entity != null && !entity.isRemoved() && entity.getType() == packet.getType()) {
            entity.onDataPacket(listener.getConnection(), packet, listener.registryAccess());
            if (entity instanceof CommandBlockEntity
                    && minecraft.screen instanceof CommandBlockEditScreen commandScreen) {
                commandScreen.updateGui();
            }
            return;
        }

        shanhaii$logFallback(pos, packet, chunkPos, localChunk, chunk, entity);
        shanhaii$applyVanillaBlockEntityPacket(listener, packet);
    }

    @Unique
    private static void shanhaii$rememberElectronicDisplayPacket(ClientPacketListener listener,
                                                                   ClientboundBlockEntityDataPacket packet) {
        ClientLevel level = listener.getLevel();
        if (level == null || !shanhaii$containsElectronicDisplay(packet.getTag())) {
            return;
        }

        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        BlockPos pos = packet.getPos();
        ChunkPos chunkPos = new ChunkPos(pos);
        if (container == null || !container.inBounds(pos) || container.getPlot(chunkPos) == null) {
            return;
        }

        long now = System.nanoTime();
        shanhaii$discardExpiredPendingPackets(now);
        long chunkKey = chunkPos.toLong();
        Map<Long, PendingPlotPacket> packets = PENDING_PLOT_PACKETS.get(chunkKey);
        if (packets == null) {
            if (PENDING_PLOT_PACKETS.size() >= MAX_PENDING_PLOT_CHUNKS) {
                PENDING_PLOT_PACKETS.clear();
            }
            packets = new HashMap<>();
            PENDING_PLOT_PACKETS.put(chunkKey, packets);
        }
        packets.put(pos.asLong(), new PendingPlotPacket(level, packet, now));
    }

    @Unique
    private static boolean shanhaii$containsElectronicDisplay(CompoundTag tag) {
        if (tag == null || !tag.contains("modules", Tag.TAG_LIST)) {
            return false;
        }

        ListTag modules = tag.getList("modules", Tag.TAG_COMPOUND);
        for (int index = 0; index < modules.size(); index++) {
            CompoundTag module = modules.getCompound(index);
            if (module.getString("type").startsWith("reverser_addon:electronic_display_")) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private static void shanhaii$discardExpiredPendingPackets(long now) {
        Iterator<Map.Entry<Long, Map<Long, PendingPlotPacket>>> chunks = PENDING_PLOT_PACKETS.entrySet().iterator();
        while (chunks.hasNext()) {
            Map<Long, PendingPlotPacket> packets = chunks.next().getValue();
            packets.values().removeIf(packet -> now - packet.receivedAtNanos() > PLOT_PACKET_REPLAY_TTL_NANOS);
            if (packets.isEmpty()) {
                chunks.remove();
            }
        }
    }

    @Unique
    private static void shanhaii$applyVanillaBlockEntityPacket(ClientPacketListener listener,
                                                                ClientboundBlockEntityDataPacket packet) {
        ClientLevel level = listener.getLevel();
        if (level == null) {
            return;
        }
        level.getBlockEntity(packet.getPos(), packet.getType()).ifPresent(entity -> {
            entity.onDataPacket(listener.getConnection(), packet, listener.registryAccess());
            Minecraft minecraft = Minecraft.getInstance();
            if (entity instanceof CommandBlockEntity
                    && minecraft.screen instanceof CommandBlockEditScreen commandScreen) {
                commandScreen.updateGui();
            }
        });
    }

    @Unique
    private static void shanhaii$logFallback(BlockPos pos,
                                    ClientboundBlockEntityDataPacket packet,
                                    ChunkPos globalChunk,
                                    ChunkPos localChunk,
                                    LevelChunk chunk,
                                    BlockEntity entity) {
        String key = pos.toShortString() + '|' + String.valueOf(packet.getType());
        long now = System.currentTimeMillis();
        synchronized (FALLBACK_LOG_LOCK) {
            Long previous = LAST_FALLBACK_LOG.get(key);
            if (previous != null && now - previous < FALLBACK_LOG_INTERVAL_MS) {
                return;
            }
            if (LAST_FALLBACK_LOG.size() > 1024) {
                LAST_FALLBACK_LOG.clear();
            }
            LAST_FALLBACK_LOG.put(key, now);
        }

        LOGGER.warn("Sable Plot BE packet fell back to vanilla: pos={}, type={}, globalChunk={}, localChunk={}, "
                        + "chunkLoaded={}, chunkObjectPos={}, foundEntity={}, entityPos={}, foundType={}",
                pos, packet.getType(), globalChunk, localChunk, chunk != null,
                chunk == null ? "none" : chunk.getPos(),
                entity == null ? "none" : entity.getClass().getName(),
                entity == null ? "none" : entity.getBlockPos(),
                entity == null ? "none" : entity.getType());
    }

}
