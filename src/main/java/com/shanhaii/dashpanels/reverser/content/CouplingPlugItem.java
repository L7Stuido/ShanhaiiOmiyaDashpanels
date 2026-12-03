package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** A held cable end is a server-owned reservation, never an independently duplicable cable. */
public final class CouplingPlugItem extends Item {
    public CouplingPlugItem(Properties properties) { super(properties.stacksTo(1)); }
    public record Held(UUID owner, UUID token, CouplingEndpointReference anchor,
                       CouplingEndpointReference home, double length) { }
    public static final class Reservations extends SavedData {
        private final Map<UUID, Held> held = new HashMap<>();
        public static Reservations get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(
                    new Factory<>(Reservations::new, Reservations::load), "reverser_addon_held_coupling_plugs");
        }
        private static Reservations load(CompoundTag tag, HolderLookup.Provider registries) {
            Reservations data = new Reservations();
            Set<UUID> anchors = new HashSet<>();
            for (Tag value : tag.getList("held", Tag.TAG_COMPOUND)) {
                var nbt = (CompoundTag) value;
                var a = CouplingEndpointReference.load(nbt.getCompound("anchor"));
                var h = CouplingEndpointReference.load(nbt.getCompound("home"));
                double length = nbt.getDouble("length");
                if (a == null || h == null || !nbt.hasUUID("owner") || !nbt.hasUUID("token")
                        || !a.dimension().equals(h.dimension()) || !Double.isFinite(length) || length <= 0 || length > 32
                        || !anchors.add(a.socketId())) continue;
                UUID owner = nbt.getUUID("owner");
                data.held.putIfAbsent(owner, new Held(owner, nbt.getUUID("token"), a, h, length));
            }
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Held held : this.held.values()) {
                CompoundTag entry = new CompoundTag(), a = new CompoundTag(), h = new CompoundTag();
                entry.putUUID("owner", held.owner); entry.putUUID("token", held.token);
                held.anchor.save(a, registries); held.home.save(h, registries);
                entry.put("anchor", a); entry.put("home", h); entry.putDouble("length", held.length); list.add(entry);
            }
            tag.put("held", list); return tag;
        }
    }
    public static boolean isReserved(ServerLevel level, CouplingEndpointReference ref) {
        return Reservations.get(level).held.values().stream().anyMatch(h -> h.anchor.sameSocket(ref));
    }
    /** Explicit cutting/removal invalidates the token; stale item copies disappear on inventory tick. */
    public static void cancelAt(ServerLevel level, CouplingEndpointReference ref) {
        Reservations data = Reservations.get(level);
        for (Held held : List.copyOf(data.held.values())) if (held.anchor.sameSocket(ref)) {
            data.held.remove(held.owner); data.setDirty();
            var anchor = CouplingNetworkSavedData.resolvePort(level, held.anchor);
            if (anchor != null) anchor.setHolder(null);
        }
    }
    public static void removeAt(ServerLevel level, net.minecraft.core.BlockPos pos) {
        Reservations data = Reservations.get(level);
        for (Held held : List.copyOf(data.held.values()))
            if (held.anchor.dimension().equals(level.dimension().location().toString()) && held.anchor.pos().equals(pos))
                cancelAt(level, held.anchor);
    }
    public static boolean hasHeldPlug(Player player) { return player.getMainHandItem().is(ReverserItems.COUPLING_PLUG.get()); }
    private static boolean validItem(ItemStack stack, Held held) {
        if (!stack.is(ReverserItems.COUPLING_PLUG.get())) return false;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.hasUUID("token") && tag.getUUID("token").equals(held.token);
    }
    private static boolean allowed(CouplingPort port, Player player) {
        return player instanceof ServerPlayer server && server.getServer().isSameThread()
                && player.isAlive() && !player.isSpectator() && player.mayBuild()
                && CouplingPanels.root(port.module()) == server.serverLevel()
                && player.getEyePosition().distanceTo(port.worldPoint()) <= player.blockInteractionRange() + .5
                && CouplingNetworkSavedData.resolvePort(server.serverLevel(), port.reference()) != null;
    }
    public static boolean take(CouplingPort port, Player player) {
        if (!allowed(port, player) || !player.getMainHandItem().isEmpty()) return false;
        ServerLevel level = ((ServerPlayer) player).serverLevel();
        Reservations data = Reservations.get(level);
        if (data.held.containsKey(player.getUUID()) || isReserved(level, port.reference())) return false;
        var link = CouplingNetworkSavedData.links(level).stream().filter(l -> l.contains(port.reference())).findFirst().orElse(null);
        if (link == null) return false;
        var anchorRef = link.first().sameSocket(port.reference()) ? link.second() : link.first();
        var anchor = CouplingNetworkSavedData.resolvePort(level, anchorRef);
        if (anchor == null || !anchor.isCoverOpen()) return false;
        Held held = new Held(player.getUUID(), UUID.randomUUID(), anchor.reference(), port.reference(), link.installedLength());
        CouplingNetworkSavedData.disconnect(level, port.reference());
        data.held.put(player.getUUID(), held); data.setDirty();
        anchor.setHolder(player.getUUID());
        ItemStack stack = new ItemStack(ReverserItems.COUPLING_PLUG.get());
        CompoundTag tag = new CompoundTag(); tag.putUUID("token", held.token);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(port.module().color() + 1));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        message(player, "plug_taken"); return true;
    }
    public static boolean insert(CouplingPort port, Player player) {
        if (!allowed(port, player)) return false;
        ServerLevel level = ((ServerPlayer) player).serverLevel();
        Reservations data = Reservations.get(level);
        Held held = data.held.get(player.getUUID());
        if (held == null || !validItem(player.getMainHandItem(), held)) return false;
        if (!port.isCoverOpen() || held.anchor.sameSocket(port.reference()) || isReserved(level, port.reference())) {
            message(player, "coupling_failed"); return false;
        }
        data.held.remove(player.getUUID());
        // Try without surrendering the reservation if validation fails.
        if (!CouplingNetworkSavedData.restore(level, held.anchor, port.reference(), held.length)) {
            data.held.put(player.getUUID(), held); message(player, "coupling_failed"); return false;
        }
        var anchor = CouplingNetworkSavedData.resolvePort(level, held.anchor);
        if (anchor != null) anchor.setHolder(null);
        data.setDirty(); player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        message(player, "coupling_complete"); return true;
    }
    public static void tick(ServerLevel level) {
        Reservations data = Reservations.get(level);
        for (Held held : List.copyOf(data.held.values())) {
            if (!held.anchor.dimension().equals(level.dimension().location().toString())) continue;
            var anchor = CouplingNetworkSavedData.resolvePort(level, held.anchor);
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(held.owner);
            boolean active = anchor != null && anchor.isCoverOpen() && player != null && player.isAlive()
                    && player.serverLevel() == level && !player.isSpectator() && player.mayBuild()
                    && validItem(player.getMainHandItem(), held)
                    && player.getEyePosition().distanceTo(anchor.worldPoint()) <= Math.min(128, held.length * 4);
            if (active) { anchor.setHolder(held.owner); continue; }
            // Unloaded endpoints may become available again; retain only the return reservation.
            if (anchor == null) {
                if (CouplingPanels.loaded(level).stream().anyMatch(p -> p.getBlockPos().equals(held.anchor.pos()))) {
                    data.held.remove(held.owner); data.setDirty();
                }
                continue;
            }
            data.held.remove(held.owner); data.setDirty(); anchor.setHolder(null);
            var home = CouplingNetworkSavedData.resolvePort(level, held.home);
            if (home != null && home.isCoverOpen()) CouplingNetworkSavedData.restore(level, held.anchor, home.reference(), held.length);
            if (player != null && validItem(player.getMainHandItem(), held)) {
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); message(player, "plug_returned");
            }
        }
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values())
            if (module instanceof CouplingSocketModule socket) for (var port : socket.ports())
                if (port.holder() != null && !isReserved(level, port.reference())) port.setHolder(null);
    }
    @Override public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!(level instanceof ServerLevel server) || !(entity instanceof Player player)) return;
        Held held = Reservations.get(server).held.get(player.getUUID());
        if (held == null || !validItem(stack, held)) stack.setCount(0);
    }
    private static void message(Player player, String key) {
        player.displayClientMessage(Component.translatable("message.reverser_addon." + key), true);
    }
}
