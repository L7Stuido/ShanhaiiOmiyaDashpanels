package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.block.BrakePipeBlock;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirControlBlockEntity;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;

/** Server-side two-click cable linking and traversal through BPconnector blocks. */
public final class PneumaticLinkManager {
    private static final int MAX_LINK_HOPS = 64;
    private static final int MAX_PIPE_NODES = 512;
    private static final Map<UUID, PendingLink> PENDING = new HashMap<>();
    private static final Object LOCK = new Object();
    private static final Set<PneumaticEndpointBlockEntity> ENDPOINTS =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Object DISCOVERY_LOCK = new Object();
    private static final Map<Level, Long> LAST_SUBLEVEL_DISCOVERY = new WeakHashMap<>();
    private static final long SUBLEVEL_DISCOVERY_INTERVAL_TICKS = 10;

    private PneumaticLinkManager() { }

    public static void registerEndpoint(final PneumaticEndpointBlockEntity endpoint) {
        synchronized (LOCK) {
            final Level endpointLevel = endpoint.getLevel();
            if (endpointLevel == null || endpoint.isRemoved()) return;
            ENDPOINTS.removeIf(existing -> existing != endpoint
                    && existing.getLevel() == endpointLevel
                    && existing.getBlockPos().equals(endpoint.getBlockPos()));
            ENDPOINTS.add(endpoint);
        }
    }

    public static void unregisterEndpoint(final PneumaticEndpointBlockEntity endpoint) {
        synchronized (LOCK) {
            ENDPOINTS.remove(endpoint);
        }
    }

    private static List<PneumaticEndpointBlockEntity> snapshotEndpoints() {
        synchronized (LOCK) {
            return List.copyOf(ENDPOINTS);
        }
    }

    /**
     * Removes links whose Sable body or authoritative plot block entity has
     * disappeared.  Sable can delete a physical body without running the
     * normal Minecraft block replacement callback, leaving an endpoint object
     * registered with both links intact.  A body that is merely unloaded is
     * deliberately retained so its saved links can resolve when it comes back.
     */
    public static void reconcile(final ServerLevel logicalLevel) {
        final SubLevelContainer container = SubLevelContainer.getContainer(logicalLevel);
        if (container == null) return;
        for (final PneumaticEndpointBlockEntity endpoint : snapshotEndpoints()) {
            if (endpoint.isRemoved() || endpoint.getLevel() == null
                    || endpoint.getLevel().isClientSide() || endpoint.getLevel() != logicalLevel) continue;
            final SubLevel body;
            try {
                body = Sable.HELPER.getContaining(endpoint.getLevel(), endpoint.getBlockPos());
            } catch (RuntimeException unavailable) {
                continue;
            }
            if (!(body instanceof ServerSubLevel foundBody)) continue;
            final SubLevel registered = container.getSubLevel(foundBody.getUniqueId());
            if (foundBody.isRemoved() || registered == null) {
                invalidateEndpoint(endpoint);
                continue;
            }
            final ServerSubLevel serverBody = registered instanceof ServerSubLevel currentBody
                    ? currentBody : foundBody;
            // A null chunk holder means the plot chunk is unloaded.  Keep the
            // endpoint and its saved links until Sable loads it again.
            final var plot = serverBody.getPlot();
            final var chunk = plot == null ? null
                    : plot.getChunk(plot.toLocal(new net.minecraft.world.level.ChunkPos(endpoint.getBlockPos())));
            if (chunk != null && chunk.getBlockEntity(endpoint.getBlockPos()) != endpoint) {
                invalidateEndpoint(endpoint);
            }
        }
    }

    private static void invalidateEndpoint(final PneumaticEndpointBlockEntity endpoint) {
        unlinkAll(endpoint);
        unregisterEndpoint(endpoint);
    }

    /**
     * Resolves by the stored Sable body id as well as position. Looking only in
     * the caller's Level loses hoses whose other end lives in another sub-level.
     * Client and integrated-server block entities share a JVM, so the lookup
     * must remain on the requester's logical side.
     */
    public static @Nullable PneumaticEndpointBlockEntity resolveEndpoint(
            final PneumaticEndpointBlockEntity requester,
            final PneumaticEndpointBlockEntity.EndpointReference reference) {
        final Level requesterLevel = requester.getLevel();
        if (requesterLevel == null) return null;
        if (requesterLevel.getBlockEntity(reference.pos()) instanceof PneumaticEndpointBlockEntity current
                && !current.isRemoved()
                && current.getLevel() == requesterLevel
                && reference.matches(current)) return current;
        for (final PneumaticEndpointBlockEntity endpoint : snapshotEndpoints()) {
            final Level endpointLevel = endpoint.getLevel();
            if (!endpoint.isRemoved() && endpointLevel != null
                    && endpointLevel.isClientSide() == requesterLevel.isClientSide()
                    && reference.matches(endpoint)) return endpoint;
        }
        return null;
    }

    /** Snapshot of loaded cock valves. The pressure network uses it to discover open pipe leaks. */
    public static List<BpConnectorBlockEntity> getBpConnectors(final Level logicalLevel) {
        // Sable can create or restore plot block entities without calling the
        // ordinary LevelChunk onLoad callback. Keep connector picking consistent
        // with getEndpoints() so BP valves and hose heads remain discoverable.
        discoverLoadedSubLevelEndpoints(logicalLevel);
        final List<BpConnectorBlockEntity> connectors = new ArrayList<>();
        for (final PneumaticEndpointBlockEntity endpoint : snapshotEndpoints()) {
            if (endpoint instanceof BpConnectorBlockEntity connector && !connector.isRemoved()
                    && connector.getLevel() != null
                    && connector.getLevel().isClientSide() == logicalLevel.isClientSide()) connectors.add(connector);
        }
        return connectors;
    }

    /** Snapshot of loaded pneumatic endpoints on the requested logical side. */
    public static List<PneumaticEndpointBlockEntity> getEndpoints(final Level logicalLevel) {
        discoverLoadedSubLevelEndpoints(logicalLevel);
        final List<PneumaticEndpointBlockEntity> endpoints = new ArrayList<>();
        for (final PneumaticEndpointBlockEntity endpoint : snapshotEndpoints()) {
            if (!endpoint.isRemoved() && endpoint.getLevel() != null
                    && endpoint.getLevel().isClientSide() == logicalLevel.isClientSide()) endpoints.add(endpoint);
        }
        return endpoints;
    }

    /**
     * Sable's embedded plot accessor does not reliably invoke BlockEntity.onLoad for
     * every imported/assembled plot chunk. Discover those loaded BEs from the plot
     * chunks themselves so interaction and pneumatic searches do not depend on the
     * ordinary LevelChunk lifecycle having registered them first.
     */
    private static void discoverLoadedSubLevelEndpoints(final Level logicalLevel) {
        if (logicalLevel == null) return;
        synchronized (DISCOVERY_LOCK) {
            final long now = logicalLevel.getGameTime();
            final Long last = LAST_SUBLEVEL_DISCOVERY.get(logicalLevel);
            if (last != null && now >= last && now - last < SUBLEVEL_DISCOVERY_INTERVAL_TICKS) return;
            LAST_SUBLEVEL_DISCOVERY.put(logicalLevel, now);

            final SubLevelContainer container = SubLevelContainer.getContainer(logicalLevel);
            if (container == null) return;
            for (final SubLevel subLevel : container.getAllSubLevels()) {
                if (subLevel == null || subLevel.getLevel() != logicalLevel || subLevel.getPlot() == null) continue;
                final LevelPlot plot = subLevel.getPlot();
                for (final var holder : plot.getLoadedChunks()) {
                    final var chunk = holder.getChunk();
                    if (chunk == null) continue;
                    for (final BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                        if (blockEntity instanceof PneumaticEndpointBlockEntity endpoint
                                && !endpoint.isRemoved() && endpoint.getLevel() == logicalLevel) {
                            registerEndpoint(endpoint);
                        }
                    }
                }
            }
        }
    }

    /** True when the endpoint is still the authoritative BE in its loaded plot chunk. */
    public static boolean isCurrentBlockEntity(final PneumaticEndpointBlockEntity endpoint) {
        final Level level = endpoint == null ? null : endpoint.getLevel();
        if (level == null || endpoint.isRemoved()) return false;
        try {
            final SubLevel body = Sable.HELPER.getContaining(level, endpoint.getBlockPos());
            if (body == null) return level.getBlockEntity(endpoint.getBlockPos()) == endpoint;
            final var plot = body.getPlot();
            if (plot == null) return false;
            final var chunk = plot.getChunk(
                    plot.toLocal(new net.minecraft.world.level.ChunkPos(endpoint.getBlockPos())));
            return chunk != null && chunk.getBlockEntity(endpoint.getBlockPos()) == endpoint;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public static void selectOrLink(final Player player, final PneumaticEndpointBlockEntity endpoint,
                                    final Direction face) {
        selectOrLink(player, endpoint, face, false);
    }

    public static void selectOrLink(final Player player, final PneumaticEndpointBlockEntity endpoint,
                                    final Direction face, final boolean linear) {
        selectOrLink(player, endpoint, face, linear, false);
    }

    public static void selectOrLink(final Player player, final PneumaticEndpointBlockEntity endpoint,
                                    final Direction face, final boolean linear, final boolean hidden) {
        final PneumaticEndpointBlockEntity selected = authoritativeEndpoint(endpoint);
        if (selected == null) {
            player.displayClientMessage(Component.translatable("message.railbrakes.link_failed"), true);
            return;
        }
        final PendingLink pending = PENDING.remove(player.getUUID());
        if (pending == null) {
            PENDING.put(player.getUUID(), new PendingLink(selected, face, linear, hidden));
            player.displayClientMessage(Component.translatable("message.railbrakes.link_start"), true);
            return;
        }
        final PneumaticEndpointBlockEntity first = authoritativeEndpoint(pending.endpoint());
        if (first == null) {
            PENDING.put(player.getUUID(), new PendingLink(selected, face, linear, hidden));
            player.displayClientMessage(Component.translatable("message.railbrakes.link_start"), true);
            return;
        }
        if (first == selected && pending.face() == face) {
            player.displayClientMessage(Component.translatable("message.railbrakes.link_cancelled"), true);
            return;
        }
        if (!sameRootLevel(first, selected)) {
            player.displayClientMessage(Component.translatable("message.railbrakes.link_wrong_dimension"), true);
            return;
        }

        disconnect(first, pending.face());
        disconnect(selected, face);
        final double initialDistance = endpointWorldPoint(first, pending.face())
                .distanceTo(endpointWorldPoint(selected, face));
        first.setLink(pending.face(), referenceFor(selected, initialDistance, pending.linear(), pending.hidden()));
        selected.setLink(face, referenceFor(first, initialDistance, pending.linear(), pending.hidden()));
        player.displayClientMessage(Component.translatable("message.railbrakes.link_complete"), true);
    }

    /** Resolves Sable plot block entities from the authoritative loaded chunk before mutating links. */
    public static @Nullable PneumaticEndpointBlockEntity authoritativeEndpoint(
            final PneumaticEndpointBlockEntity endpoint) {
        if (endpoint == null || endpoint.isRemoved() || endpoint.getLevel() == null) return null;
        final Level level = endpoint.getLevel();
        final SubLevel body = Sable.HELPER.getContaining(level, endpoint.getBlockPos());
        if (body == null) {
            final BlockEntity current = level.getBlockEntity(endpoint.getBlockPos());
            if (current instanceof PneumaticEndpointBlockEntity pneumatic && !pneumatic.isRemoved()) {
                registerEndpoint(pneumatic);
                return pneumatic;
            }
            return endpoint;
        }
        final var plot = body.getPlot();
        if (plot == null) return null;
        final var chunk = plot.getChunk(
                plot.toLocal(new net.minecraft.world.level.ChunkPos(endpoint.getBlockPos())));
        if (chunk == null) return null;
        final BlockEntity current = chunk.getBlockEntity(endpoint.getBlockPos());
        if (!(current instanceof PneumaticEndpointBlockEntity pneumatic) || pneumatic.isRemoved()) return null;
        registerEndpoint(pneumatic);
        return pneumatic;
    }

    public static void unlinkAll(final PneumaticEndpointBlockEntity endpoint) {
        for (final Direction direction : Direction.values()) disconnect(endpoint, direction);
    }

    public static boolean cutAt(final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        if (endpoint.getLink(face) == null) return false;
        disconnect(endpoint, face);
        return true;
    }

    /** Called from the network tick: a hose fails once it reaches four times its installed length. */
    public static void breakStretchedLinks(final Level logicalLevel) {
        for (final PneumaticEndpointBlockEntity endpoint : snapshotEndpoints()) {
            if (endpoint.isRemoved() || endpoint.getLevel() == null
                    || endpoint.getLevel().isClientSide() != logicalLevel.isClientSide()) continue;
            for (final Direction face : Direction.values()) {
                final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.getLink(face);
                if (reference == null || reference.initialDistance() <= 0) continue;
                final PneumaticEndpointBlockEntity other = endpoint.resolve(reference);
                if (other == null || !isController(endpoint, other)) continue;
                final Direction otherFace = reverseFace(other, endpoint);
                if (otherFace == null) continue;
                final double distance = endpointWorldPoint(endpoint, face).distanceTo(endpointWorldPoint(other, otherFace));
                // A hose may stretch substantially while vehicles move.  Break it only
                // after reaching four times the distance at which it was connected.
                if (distance > reference.initialDistance() * 4.0) disconnect(endpoint, face);
            }
        }
    }

    private static void disconnect(final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.getLink(face);
        if (reference == null) return;
        final PneumaticEndpointBlockEntity other = endpoint.resolve(reference);
        if(endpoint instanceof BpConnectorBlockEntity c)BpHose.detach(c);
        if(other instanceof BpConnectorBlockEntity c)BpHose.detach(c);
        endpoint.removeLink(face);
        if (other == null) return;
        for (final Direction otherFace : Direction.values()) {
            final PneumaticEndpointBlockEntity.EndpointReference reverse = other.getLink(otherFace);
            if (reverse != null && reverse.matches(endpoint)) other.removeLink(otherFace);
        }
    }

    public static List<AirBrakeBlockEntity> findAirEndpoints(final PneumaticEndpointBlockEntity start,
                                                               final Direction startFace) {
        final List<AirBrakeBlockEntity> results = new ArrayList<>();
        final ArrayDeque<Traversal> queue = new ArrayDeque<>();
        final Set<Traversal> visited = new HashSet<>();
        // A port can be connected by a manually placed hose or by a directly adjacent
        // air-system module.  The latter is what lets L_AIR_MV -> SG -> CP -> C_AIR
        // behave as one continuous brake-pipe run without extra cable blocks.
        enqueueConnections(start, startFace, null, queue);
        while (!queue.isEmpty() && visited.size() < MAX_LINK_HOPS) {
            final Traversal traversal = queue.removeFirst();
            if (!visited.add(traversal)) continue;
            final PneumaticEndpointBlockEntity current = traversal.endpoint();
            if (current instanceof AirBrakeBlockEntity air) {
                if (!results.contains(air)) results.add(air);
                continue;
            }
            // Manual links may use any registered pneumatic port.  Direct automatic
            // connections are limited to the two longitudinal faces.
            for (final Direction outgoingFace : current.getLinkedFaces()) {
                enqueueConnections(current, outgoingFace, traversal.incomingFace(), queue);
            }
            final Direction front = PneumaticEndpointBlock.getFront(current.getBlockState());
            enqueueConnections(current, front, traversal.incomingFace(), queue);
            enqueueConnections(current, front.getOpposite(), traversal.incomingFace(), queue);
        }
        return results;
    }

    /** Enqueues both kinds of edge that may leave one endpoint face. */
    private static void enqueueConnections(final PneumaticEndpointBlockEntity current,
                                           final Direction outgoingFace,
                                           @Nullable final Direction incomingFace,
                                           final ArrayDeque<Traversal> queue) {
        if (!PneumaticEndpointBlock.isPneumaticPort(current.getBlockState(), outgoingFace)) return;
        if (incomingFace == null) {
            if (!current.isPneumaticPortOpen(outgoingFace)) return;
        } else if (!current.allowsPneumaticTransit(incomingFace, outgoingFace)) {
            return;
        }

        final PneumaticEndpointBlockEntity.EndpointReference reference = current.getLink(outgoingFace);
        if (reference != null) {
            final PneumaticEndpointBlockEntity next = current.resolve(reference);
            final Direction nextIncomingFace = next == null ? null : reverseFace(next, current);
            if (next != null && nextIncomingFace != null
                    && canTraverseLink(current, outgoingFace, next, nextIncomingFace)) {
                queue.addLast(new Traversal(next, nextIncomingFace));
            }
        }

        final PneumaticEndpointBlockEntity adjacent = automaticNeighbour(current, outgoingFace);
        if (adjacent != null && canTraverseAdjacent(current, outgoingFace, adjacent)) {
            queue.addLast(new Traversal(adjacent, outgoingFace.getOpposite()));
        }
        queue.addAll(pipeNeighbours(current, outgoingFace));
    }

    /** Follows a contiguous in-vehicle brake pipe to every pneumatic endpoint it reaches. */
    private static List<Traversal> pipeNeighbours(final PneumaticEndpointBlockEntity endpoint,
                                                  final Direction face) {
        final Level level = endpoint.getLevel();
        final BlockPos firstPipe = PneumaticEndpointBlock.connectedNeighbourPos(endpoint, face);
        if (level == null || !(level.getBlockState(firstPipe).getBlock() instanceof BrakePipeBlock)) return List.of();

        final List<Traversal> results = new ArrayList<>();
        final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        final Set<BlockPos> visited = new HashSet<>();
        queue.add(firstPipe);
        while (!queue.isEmpty() && visited.size() < MAX_PIPE_NODES) {
            final BlockPos pipePos = queue.removeFirst();
            if (!visited.add(pipePos)) continue;
            for (final Direction direction : Direction.values()) {
                final BlockPos neighbourPos = pipePos.relative(direction);
                if (level.getBlockState(neighbourPos).getBlock() instanceof BrakePipeBlock) {
                    if (!visited.contains(neighbourPos)) queue.addLast(neighbourPos);
                    continue;
                }
                final BlockEntity blockEntity = level.getBlockEntity(neighbourPos);
                if (!(blockEntity instanceof PneumaticEndpointBlockEntity neighbour) || neighbour == endpoint) continue;
                final Direction incomingFace = direction.getOpposite();
                if (PneumaticEndpointBlock.isPneumaticPort(neighbour.getBlockState(), incomingFace)
                        && neighbour.isPneumaticPortOpen(incomingFace)) {
                    results.add(new Traversal(neighbour, incomingFace));
                }
            }
        }
        return results;
    }

    /** Direct auto-open connections apply to every in-line air-system module. */
    private static @Nullable PneumaticEndpointBlockEntity automaticNeighbour(
            final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        if (!isAutomaticAirModule(endpoint) || endpoint.getLevel() == null) return null;
        final BlockPos adjacentPos = PneumaticEndpointBlock.connectedNeighbourPos(endpoint, face);
        final BlockEntity blockEntity = endpoint.getLevel().getBlockEntity(adjacentPos);
        if (!(blockEntity instanceof PneumaticEndpointBlockEntity adjacent)
                || adjacent == endpoint
                || !isAutomaticAirModule(adjacent)) return null;
        if (!PneumaticEndpointBlock.isPneumaticPort(adjacent.getBlockState(), face.getOpposite())) return null;
        return adjacent;
    }

    private static boolean isAutomaticAirModule(final PneumaticEndpointBlockEntity endpoint) {
        return endpoint instanceof AirBrakeBlockEntity
                || endpoint instanceof AirControlBlockEntity
                || endpoint instanceof PressureOutputBlockEntity
                || endpoint instanceof BpConnectorBlockEntity;
    }

    private static boolean canTraverseAdjacent(final PneumaticEndpointBlockEntity first,
                                               final Direction firstFace,
                                               final PneumaticEndpointBlockEntity second) {
        final Direction secondFace = firstFace.getOpposite();
        return first.isPneumaticPortOpen(firstFace)
                && second.isPneumaticPortOpen(secondFace);
    }

    public static @Nullable AirBrakeBlockEntity findAdjacentAir(final PneumaticEndpointBlockEntity endpoint,
                                                                  final Direction face) {
        final Level level = endpoint.getLevel();
        if (level == null) return null;
        final var blockEntity = level.getBlockEntity(PneumaticEndpointBlock.connectedNeighbourPos(endpoint, face));
        if (!(blockEntity instanceof AirBrakeBlockEntity air)) return null;
        final Direction targetFace = face.getOpposite();
        return endpoint.isPneumaticPortOpen(face) && air.isPneumaticPortOpen(targetFace) ? air : null;
    }

    private static boolean sameRootLevel(final PneumaticEndpointBlockEntity first,
                                         final PneumaticEndpointBlockEntity second) {
        final Level firstRoot = rootLevel(first);
        final Level secondRoot = rootLevel(second);
        if (firstRoot == secondRoot) return true;
        if (firstRoot instanceof ServerLevel firstServer && secondRoot instanceof ServerLevel secondServer) {
            return firstServer.getServer() == secondServer.getServer()
                    && firstServer.dimension().equals(secondServer.dimension());
        }
        return false;
    }

    private static @Nullable Level rootLevel(final PneumaticEndpointBlockEntity endpoint) {
        final Level level = endpoint.getLevel();
        if (level == null) return null;
        final SubLevel subLevel = Sable.HELPER.getContaining(level, endpoint.getBlockPos());
        return subLevel == null ? level : subLevel.getLevel();
    }

    private static PneumaticEndpointBlockEntity.EndpointReference referenceFor(final PneumaticEndpointBlockEntity endpoint,
                                                                                 final double initialDistance,
                                                                                 final boolean linear, final boolean hidden) {
        final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.endpointReference();
        return new PneumaticEndpointBlockEntity.EndpointReference(reference.pos(), reference.subLevelId(),
                initialDistance, linear, hidden);
    }

    private static Vec3 endpointWorldPoint(final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        final Vec3 localPoint = PneumaticEndpointBlock.cablePortPosition(endpoint, face);
        final SubLevel subLevel = endpoint.getLevel() == null ? null : Sable.HELPER.getContaining(endpoint.getLevel(), endpoint.getBlockPos());
        return subLevel == null ? localPoint : subLevel.logicalPose().transformPosition(localPoint);
    }

    private static boolean isController(final PneumaticEndpointBlockEntity first, final PneumaticEndpointBlockEntity second) {
        final String a = first.endpointReference().subLevelId() + ":" + first.getBlockPos().asLong();
        final String b = second.endpointReference().subLevelId() + ":" + second.getBlockPos().asLong();
        return a.compareTo(b) <= 0;
    }

    private static @Nullable Direction reverseFace(final PneumaticEndpointBlockEntity endpoint,
                                                    final PneumaticEndpointBlockEntity other) {
        for (final Direction direction : Direction.values()) {
            final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.getLink(direction);
            if (reference != null && reference.matches(other)) return direction;
        }
        return null;
    }

    private static boolean canTraverseLink(final PneumaticEndpointBlockEntity first, final Direction firstFace,
                                           final PneumaticEndpointBlockEntity second, final Direction secondFace) {
        return first.isPneumaticPortOpen(firstFace) && second.isPneumaticPortOpen(secondFace);
    }

    private record PendingLink(PneumaticEndpointBlockEntity endpoint, Direction face, boolean linear, boolean hidden) { }
    private record Traversal(PneumaticEndpointBlockEntity endpoint, Direction incomingFace) { }
}
