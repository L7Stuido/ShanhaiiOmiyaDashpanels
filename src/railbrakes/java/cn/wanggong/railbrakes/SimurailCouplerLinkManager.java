package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.registry.ModItems;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-side pairing and pneumatic automation for RailBrakes endpoints on SimuRail cars. */
public final class SimurailCouplerLinkManager {
    private static final int SELECTION_LIFETIME_TICKS = 20 * 30;
    private static final Map<UUID, PendingConnector> PENDING = new HashMap<>();
    private static final Map<ServerLevel, Long> LAST_TICK = new WeakHashMap<>();
    private static final Api API = findApi();

    private record PendingConnector(ServerLevel level, BlockPos pos, UUID subLevelId, long expiresAt) { }

    private record Api(Class<?> couplerType, Method partner, Method hasJoint, Method partnerSubLevelId) { }

    private SimurailCouplerLinkManager() { }

    private static Api findApi() {
        if (!ModList.get().isLoaded("simurail")) return null;
        try {
            Class<?> couplerType = Class.forName(
                    "com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity");
            return new Api(couplerType, couplerType.getMethod("getCouplerPartner"),
                    couplerType.getMethod("hasCouplerJoint"), couplerType.getMethod("getCouplerPartnerSubLevelID"));
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError incompatible) {
            com.mojang.logging.LogUtils.getLogger().warn("RailBrakes SimuRail automatic coupler API is unavailable", incompatible);
            return null;
        }
    }

    public static boolean isSimurailCoupler(BlockEntity blockEntity) {
        return API != null && blockEntity != null && API.couplerType().isInstance(blockEntity);
    }

    public static void forgetPlayer(UUID player) {
        PENDING.remove(player);
    }

    private static Object invoke(Method method, BlockEntity coupler) {
        try {
            return method.invoke(coupler);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("SimuRail automatic coupler lookup failed", failure);
        }
    }

    private static BlockPos partner(BlockEntity coupler) {
        Object result = invoke(API.partner(), coupler);
        return result instanceof BlockPos pos ? pos : null;
    }

    private static boolean hasJoint(BlockEntity coupler) {
        return Boolean.TRUE.equals(invoke(API.hasJoint(), coupler));
    }

    private static UUID partnerSubLevelId(BlockEntity coupler) {
        return (UUID) invoke(API.partnerSubLevelId(), coupler);
    }

    public static boolean selectConnector(ServerPlayer player, BpConnectorBlockEntity connector) {
        if (API == null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.railbrakes.coupler_link.simurail_unavailable"), true);
            return false;
        }
        if (!holdsLinkWire(player) || connector.isRemoved() || connector.getLevel() != player.serverLevel()
                || !player.mayBuild() || player.isSpectator()
                || !player.serverLevel().mayInteract(player, connector.getBlockPos())
                || !withinReach(player, connector.getLevel(), connector.getBlockPos())) return false;
        if (connector.simurailCouplerReference() != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.railbrakes.coupler_link.already_paired"), true);
            return false;
        }
        SubLevel body = Sable.HELPER.getContaining(connector.getLevel(), connector.getBlockPos());
        PENDING.put(player.getUUID(), new PendingConnector(player.serverLevel(), connector.getBlockPos(),
                body == null ? null : body.getUniqueId(), player.serverLevel().getGameTime() + SELECTION_LIFETIME_TICKS));
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.railbrakes.coupler_link.select_coupler"), true);
        return true;
    }

    public static boolean pairWithCoupler(ServerPlayer player, BlockEntity coupler) {
        PendingConnector pending = PENDING.get(player.getUUID());
        if (pending == null || pending.level().getGameTime() > pending.expiresAt()) {
            PENDING.remove(player.getUUID());
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.railbrakes.coupler_link.select_connector_first"), true);
            return false;
        }
        if (!holdsLinkWire(player) || !isSimurailCoupler(coupler) || !player.mayBuild() || player.isSpectator()
                || coupler.getLevel() != player.serverLevel()
                || !player.serverLevel().mayInteract(player, coupler.getBlockPos())
                || !withinReach(player, coupler.getLevel(), coupler.getBlockPos())) return false;
        if (pending.level() != player.serverLevel()) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.railbrakes.link_wrong_dimension"), true);
            return false;
        }

        BpConnectorBlockEntity connector = findPendingConnector(pending);
        if (connector == null || connector.simurailCouplerReference() != null) {
            PENDING.remove(player.getUUID());
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.railbrakes.coupler_link.connector_unavailable"), true);
            return false;
        }
        SubLevel body = Sable.HELPER.getContaining(coupler.getLevel(), coupler.getBlockPos());
        var reference = new BpConnectorBlockEntity.SimurailCouplerReference(coupler.getBlockPos(),
                body == null ? null : body.getUniqueId());
        for (BpConnectorBlockEntity other : PneumaticLinkManager.getBpConnectors(player.serverLevel())) {
            if (other != connector && other.getLevel() == player.serverLevel()
                    && reference.equals(other.simurailCouplerReference())) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "message.railbrakes.coupler_link.coupler_already_paired"), true);
                return false;
            }
        }

        connector.setSimurailCouplerReference(reference);
        PENDING.remove(player.getUUID());
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.railbrakes.coupler_link.paired"), true);
        return true;
    }

    private static BpConnectorBlockEntity findPendingConnector(PendingConnector pending) {
        for (BpConnectorBlockEntity connector : PneumaticLinkManager.getBpConnectors(pending.level())) {
            if (connector.getLevel() != pending.level() || !connector.getBlockPos().equals(pending.pos())) continue;
            SubLevel body = Sable.HELPER.getContaining(connector.getLevel(), connector.getBlockPos());
            UUID bodyId = body == null ? null : body.getUniqueId();
            if (java.util.Objects.equals(bodyId, pending.subLevelId())) return connector;
        }
        return null;
    }

    private static boolean holdsLinkWire(Player player) {
        return player.getMainHandItem().is(ModItems.COUPLER_LINK_WIRE.get())
                || player.getOffhandItem().is(ModItems.COUPLER_LINK_WIRE.get());
    }

    private static boolean withinReach(Player player, Level level, BlockPos pos) {
        Vec3 worldPos = pos.getCenter();
        SubLevel body = Sable.HELPER.getContaining(level, pos);
        if (body != null) worldPos = body.logicalPose().transformPosition(worldPos);
        double range = player.blockInteractionRange() + 0.5;
        return player.getEyePosition().distanceToSqr(worldPos) <= range * range;
    }

    private static BlockEntity resolveCoupler(ServerLevel level,
                                               BpConnectorBlockEntity.SimurailCouplerReference reference) {
        if (reference.subLevelId() == null) return level.getBlockEntity(reference.pos());
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !(container.getSubLevel(reference.subLevelId()) instanceof ServerSubLevel body)) return null;
        LevelPlot plot = body.getPlot();
        if (plot == null) return null;
        var chunk = plot.getChunk(plot.toLocal(new net.minecraft.world.level.ChunkPos(reference.pos())));
        return chunk == null ? null : chunk.getBlockEntity(reference.pos());
    }

    private static List<BpConnectorBlockEntity> connectors(ServerLevel level) {
        return PneumaticLinkManager.getBpConnectors(level).stream()
                .filter(connector -> connector.getLevel() == level && !connector.isRemoved())
                .toList();
    }

    private static BpConnectorBlockEntity linkedPeer(BpConnectorBlockEntity connector,
                                                      List<BpConnectorBlockEntity> connectors) {
        var reference = connector.getLink(PneumaticEndpointBlock.getFront(connector.getBlockState()));
        if (reference == null) return null;
        for (BpConnectorBlockEntity candidate : connectors) {
            if (candidate != connector && reference.matches(candidate)) return candidate;
        }
        return null;
    }

    private static boolean physicallyConnected(BlockEntity first, BlockEntity second,
                                                BpConnectorBlockEntity.SimurailCouplerReference firstReference,
                                                BpConnectorBlockEntity.SimurailCouplerReference secondReference) {
        if (first == null || second == null || !isSimurailCoupler(first) || !isSimurailCoupler(second)) return false;
        return secondReference.pos().equals(partner(first)) && firstReference.pos().equals(partner(second))
                && java.util.Objects.equals(secondReference.subLevelId(), partnerSubLevelId(first))
                && java.util.Objects.equals(firstReference.subLevelId(), partnerSubLevelId(second))
                && (hasJoint(first) || hasJoint(second));
    }

    public static void tick(ServerLevel level) {
        if (API == null) return;
        long gameTime = level.getGameTime();
        Long lastTick = LAST_TICK.put(level, gameTime);
        if (lastTick != null && lastTick == gameTime || gameTime % 4 != 0) return;

        List<BpConnectorBlockEntity> connectors = connectors(level);
        Map<BpConnectorBlockEntity, BlockEntity> couplers = new IdentityHashMap<>();
        Map<BlockPos, List<Integer>> byCoupler = new HashMap<>();
        Map<BlockPos, List<BpConnectorBlockEntity>> byConnector = new HashMap<>();
        for (int index = 0; index < connectors.size(); index++) {
            BpConnectorBlockEntity connector = connectors.get(index);
            byConnector.computeIfAbsent(connector.getBlockPos(), pos -> new ArrayList<>(1)).add(connector);
            var reference = connector.simurailCouplerReference();
            if (reference == null) continue;
            BlockEntity coupler = resolveCoupler(level, reference);
            if (isSimurailCoupler(coupler) && coupler.getLevel() == level) {
                couplers.put(connector, coupler);
                byCoupler.computeIfAbsent(reference.pos(), pos -> new ArrayList<>(1)).add(index);
            }
        }

        for (BpConnectorBlockEntity connector : connectors) {
            if (!connector.automaticCouplingLinked()) continue;
            var hose = connector.getLink(PneumaticEndpointBlock.getFront(connector.getBlockState()));
            if (hose == null) continue;
            BpConnectorBlockEntity peer = linkedPeer(connector, byConnector.getOrDefault(hose.pos(), List.of()));
            if (peer == null) continue;
            var connectorReference = connector.simurailCouplerReference();
            var peerReference = peer.simurailCouplerReference();
            if (!connector.simurailCouplingEnabled() || !peer.simurailCouplingEnabled()
                    || connectorReference == null || peerReference == null) {
                disconnectAutomaticLink(connector, peer);
                continue;
            }
            BlockEntity connectorCoupler = couplers.get(connector);
            BlockEntity peerCoupler = couplers.get(peer);
            if (connectorCoupler != null && peerCoupler != null
                    && !physicallyConnected(connectorCoupler, peerCoupler, connectorReference, peerReference))
                disconnectAutomaticLink(connector, peer);
        }

        for (int firstIndex = 0; firstIndex < connectors.size(); firstIndex++) {
            BpConnectorBlockEntity first = connectors.get(firstIndex);
            var firstReference = first.simurailCouplerReference();
            if (!first.simurailCouplingEnabled() || firstReference == null || !couplers.containsKey(first)) continue;
            // Positions narrow the search only. Recheck both body UUIDs and the live mechanical joint.
            var partnerPos = partner(couplers.get(first));
            if (partnerPos == null) continue;
            for (int secondIndex : byCoupler.getOrDefault(partnerPos, List.of())) {
                if (secondIndex <= firstIndex) continue;
                BpConnectorBlockEntity second = connectors.get(secondIndex);
                var secondReference = second.simurailCouplerReference();
                if (!second.simurailCouplingEnabled() || secondReference == null || !couplers.containsKey(second)
                        || !physicallyConnected(couplers.get(first), couplers.get(second), firstReference, secondReference)) continue;
                connectAutomatically(first, second);
            }
        }
    }

    private static void connectAutomatically(BpConnectorBlockEntity first, BpConnectorBlockEntity second) {
        var firstFace = PneumaticEndpointBlock.getFront(first.getBlockState());
        var secondFace = PneumaticEndpointBlock.getFront(second.getBlockState());
        var a = first.getLink(firstFace);
        var b = second.getLink(secondFace);
        // The caller has verified both mechanical UUIDs and the joint. A replacement can
        // occupy the old plot while the surviving end still references the previous UUID.
        // Never reclaim a manual hose, nor infer a disconnect from an unloaded partner.
        if (a != null && !first.automaticCouplingLinked() || b != null && !second.automaticCouplingLinked()) return;
        if (a != null && b != null && a.matches(second) && b.matches(first)
                && first.hoseJoined() && second.hoseJoined()) return;
        double distance = cn.wanggong.railbrakes.BpHose.anchor(first, 1)
                .distanceTo(cn.wanggong.railbrakes.BpHose.anchor(second, 1));
        if (distance > first.hoseLength() + second.hoseLength()) return;

        clearAutomaticEnd(first);
        clearAutomaticEnd(second);
        var firstReference = first.endpointReference();
        var secondReference = second.endpointReference();
        first.setHoseJoined(true);
        second.setHoseJoined(true);
        first.setLink(firstFace, new PneumaticEndpointBlockEntity.EndpointReference(
                secondReference.pos(), secondReference.subLevelId(), distance, false, false));
        second.setLink(secondFace, new PneumaticEndpointBlockEntity.EndpointReference(
                firstReference.pos(), firstReference.subLevelId(), distance, false, false));
        first.setAutomaticCouplingLinked(true);
        second.setAutomaticCouplingLinked(true);
        // Operate only at the coupling edge. A subsequent manual isolation must stick.
        automaticValve(first, true);
        automaticValve(second, true);
    }

    private static void automaticValve(BpConnectorBlockEntity connector, boolean open) {
        var state = connector.getBlockState();
        var property = cn.wanggong.railbrakes.block.BpConnectorBlock.OPEN;
        if (state.hasProperty(property) && state.getValue(property) != open)
            connector.getLevel().setBlock(connector.getBlockPos(), state.setValue(property, open), 3);
    }

    private static void disconnectAutomaticLink(BpConnectorBlockEntity first, BpConnectorBlockEntity second) {
        disconnectAutomaticEnd(first, second);
        disconnectAutomaticEnd(second, first);
    }

    private static void disconnectAutomaticEnd(BpConnectorBlockEntity connector, BpConnectorBlockEntity peer) {
        if (!connector.automaticCouplingLinked()) return;
        var reference = connector.getLink(PneumaticEndpointBlock.getFront(connector.getBlockState()));
        if (reference == null || reference.matches(peer)) clearAutomaticEnd(connector);
    }

    private static void clearAutomaticEnd(BpConnectorBlockEntity connector) {
        if (!connector.automaticCouplingLinked()) return;
        automaticValve(connector, false);
        BpHose.detach(connector);
        connector.setHoseJoined(false);
        connector.removeLink(PneumaticEndpointBlock.getFront(connector.getBlockState()));
        connector.setAutomaticCouplingLinked(false);
    }

    private static void disconnectAutomaticLink(BpConnectorBlockEntity connector,
                                                 List<BpConnectorBlockEntity> connectors) {
        BpConnectorBlockEntity peer = linkedPeer(connector, connectors);
        if (peer == null) clearAutomaticEnd(connector);
        else disconnectAutomaticLink(connector, peer);
    }

    public static boolean setEnabled(Player player, BpConnectorBlockEntity connector, boolean enabled) {
        if (connector.isRemoved() || connector.getLevel() != player.level() || !player.mayBuild()
                || player.isSpectator() || !player.isAlive() || !player.mayInteract(connector.getLevel(), connector.getBlockPos()))
            return false;
        if (enabled && connector.simurailCouplerReference() == null) return false;
        connector.setSimurailCouplingEnabled(enabled);
        if (!enabled) disconnectAutomaticLink(connector, connectors((ServerLevel) connector.getLevel()));
        return true;
    }

    public static boolean removePairing(Player player, BpConnectorBlockEntity connector) {
        if (connector.isRemoved() || connector.getLevel() != player.level() || !player.mayBuild()
                || player.isSpectator() || !player.isAlive() || !player.mayInteract(connector.getLevel(), connector.getBlockPos())
                || connector.simurailCouplerReference() == null) return false;
        connector.setSimurailCouplingEnabled(false);
        disconnectAutomaticLink(connector, connectors((ServerLevel) connector.getLevel()));
        connector.clearSimurailCouplerReference();
        return true;
    }
}
