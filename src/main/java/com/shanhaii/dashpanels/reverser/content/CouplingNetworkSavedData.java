package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import java.util.*;

/** Persistent links; unavailable endpoints suspend control without deleting saved wiring. */
public final class CouplingNetworkSavedData extends SavedData {
    public static final double MAX_INSTALL_DISTANCE = 32;
    private final List<Link> links = new ArrayList<>();
    private CouplingNetworkSavedData() { }
    public static CouplingNetworkSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(CouplingNetworkSavedData::new, CouplingNetworkSavedData::load),
                "reverser_addon_coupling_network");
    }
    public static boolean connect(ServerLevel level, CouplingEndpointReference a, CouplingEndpointReference b) {
        return connectInternal(level, a, b, 0, false) == Result.COMPLETE;
    }
    /** Blueprint restoration preserves the original cable length and normal break limit. */
    public static boolean restore(ServerLevel level, CouplingEndpointReference a, CouplingEndpointReference b, double length) {
        if (!Double.isFinite(length) || length <= 0 || length > MAX_INSTALL_DISTANCE) return false;
        return connectInternal(level, a, b, length, false) == Result.COMPLETE;
    }
    enum Result { COMPLETE, FAILED, UNAVAILABLE, SAME_PANEL, CLOSED, DISTANCE, BUSY }

    static Result install(ServerLevel level, CouplingEndpointReference a, CouplingEndpointReference b) {
        return connectInternal(level, a, b, 0, true);
    }

    private static Result connectInternal(ServerLevel level, CouplingEndpointReference a,
            CouplingEndpointReference b, double length, boolean manual) {
        if (a == null || b == null || !level.getServer().isSameThread() || a.sameSocket(b)
                || !a.dimension().equals(b.dimension()) || !a.dimension().equals(level.dimension().location().toString()))
            return Result.FAILED;
        CouplingPort first = resolvePort(level, a), second = resolvePort(level, b);
        if (first == null || second == null) return Result.UNAVAILABLE;
        // Factory parking leads and explicitly stowed plugs may still use the two ports of one socket.
        if (manual && first.module() == second.module()) return Result.SAME_PANEL;
        if (!first.isCoverOpen() || !second.isCoverOpen()) return Result.CLOSED;
        double distance = first.worldPoint().distanceTo(second.worldPoint());
        if (!Double.isFinite(distance) || distance > (length > 0 ? Math.min(128, length * 4) : MAX_INSTALL_DISTANCE))
            return Result.DISTANCE;
        CouplingNetworkSavedData data = get(level);
        if (data.links.stream().anyMatch(link -> link.contains(a) || link.contains(b))
                || CouplingPlugItem.isReserved(level, a) || CouplingPlugItem.isReserved(level, b)) return Result.BUSY;
        double slack=first.module().cableSlack(first.index());
        if(slack<0)slack=second.module().cableSlack(second.index());
        data.links.add(new Link(CouplingEndpointReference.of(first), CouplingEndpointReference.of(second), length > 0 ? length : Math.max(1, distance), slack));
        first.module().setCableSlack(first.index(),slack);
        second.module().setCableSlack(second.index(),slack);
        first.setLinkFromNetwork(CouplingEndpointReference.of(second));
        second.setLinkFromNetwork(CouplingEndpointReference.of(first));
        data.setDirty();
        return Result.COMPLETE;
    }
    public static void disconnect(ServerLevel level, CouplingEndpointReference endpoint) {
        CouplingNetworkSavedData data = get(level);
        for (Iterator<Link> it = data.links.iterator(); it.hasNext();) {
            Link link = it.next();
            if (!link.contains(endpoint)) continue;
            clear(level, link); it.remove(); data.setDirty();
        }
    }
    public static void disconnectAt(ServerLevel level, BlockPos pos) {
        CouplingNetworkSavedData data = get(level);
        String dimension = level.dimension().location().toString();
        for (Iterator<Link> it = data.links.iterator(); it.hasNext();) {
            Link link = it.next();
            if (!(link.first.dimension().equals(dimension) && link.first.pos().equals(pos))
                    && !(link.second.dimension().equals(dimension) && link.second.pos().equals(pos))) continue;
            clear(level, link); it.remove(); data.setDirty();
        }
    }
    private static void clear(ServerLevel level, Link link) {
        CouplingPort a = resolvePort(level.getServer(), link.first), b = resolvePort(level.getServer(), link.second);
        if (a != null) a.setLinkFromNetwork(null);
        if (b != null) b.setLinkFromNetwork(null);
    }
    public static void tick(ServerLevel level) {
        CouplingNetworkSavedData data = get(level);
        for (int i = data.links.size() - 1; i >= 0; i--) {
            Link link = data.links.get(i);
            if (!link.first.dimension().equals(level.dimension().location().toString())) continue;
            CouplingPort a = resolvePort(level.getServer(), link.first), b = resolvePort(level.getServer(), link.second);
            // A loaded panel missing its socket is a deletion; unloaded chunks/bodies are not.
            boolean invalid = missingFromLoadedPanel(level, link.first, a) || missingFromLoadedPanel(level, link.second, b);
            if (a != null && !a.isCoverOpen() || b != null && !b.isCoverOpen()) invalid = true;
            if (a != null && b != null) {
                double distance = a.worldPoint().distanceTo(b.worldPoint());
                if (!Double.isFinite(distance) || distance > Math.min(128, link.installedLength * 4)) invalid = true;
            }
            if (invalid) {
                clear(level, link); data.links.remove(i); data.setDirty(); continue;
            }
            CouplingEndpointReference ar = a == null ? link.first : CouplingEndpointReference.of(a);
            CouplingEndpointReference br = b == null ? link.second : CouplingEndpointReference.of(b);
            if (!ar.equals(link.first) || !br.equals(link.second)) {
                link = new Link(ar, br, link.installedLength, link.slack); data.links.set(i, link); data.setDirty();
            }
            if (a != null) { a.setLinkFromNetwork(br); a.module().setCableSlack(a.index(),link.slack); }
            if (b != null) { b.setLinkFromNetwork(ar); b.module().setCableSlack(b.index(),link.slack); }
        }
        // Remote deletion while unloaded must not leave a ghost plug.
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values()) {
            if (module instanceof CouplingSocketModule socket) for (var port : socket.ports()) {
                if (port.linkedEndpoint() != null && data.links.stream().noneMatch(link -> link.contains(port.reference())))
                    port.setLinkFromNetwork(null);
            }
        }
        CouplingPlugItem.tick(level);
    }
    private static boolean missingFromLoadedPanel(ServerLevel level, CouplingEndpointReference ref, CouplingPort found) {
        if (found != null || TelemetryNetworkSavedData.isPendingAssembly(level, ref.pos())) return false;
        return CouplingPanels.loaded(level).stream().anyMatch(panel -> panel.getBlockPos().equals(ref.pos())
                && panel.getModules().values().stream().filter(CouplingSocketModule.class::isInstance)
                .map(CouplingSocketModule.class::cast).flatMap(socket -> socket.ports().stream())
                .noneMatch(port -> port.socketId().equals(ref.socketId())));
    }
    public static CouplingSocketModule resolve(MinecraftServer server, CouplingEndpointReference ref) {
        var port = resolvePort(server, ref); return port == null ? null : port.module();
    }
    public static CouplingSocketModule resolve(Level level, CouplingEndpointReference ref) {
        var port = resolvePort(level, ref); return port == null ? null : port.module();
    }
    public static CouplingPort resolvePort(MinecraftServer server, CouplingEndpointReference ref) {
        if (ref == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(ref.dimension())) return resolvePort(level, ref);
        }
        return null;
    }
    public static CouplingPort resolvePort(Level level, CouplingEndpointReference ref) {
        if (ref == null || !level.dimension().location().toString().equals(ref.dimension())) return null;
        // A just-loaded plot may receive a click before its first panel tick.
        if (SableDashpanelsAccess.findBlockEntity(level, ref.pos()) instanceof AbstractPanelBlockEntity panel
                && !panel.isRemoved() && CouplingPanels.root(panel) == level) {
            for (var module : panel.getModules().values()) {
                if (!(module instanceof CouplingSocketModule socket)) continue;
                var body = CouplingPanels.body(socket);
                if (!Objects.equals(ref.subLevelId(), body == null ? null : body.getUniqueId())) continue;
                for (var port : socket.ports()) if (port.socketId().equals(ref.socketId())) return port;
            }
        }
        // Assembly can move a panel. Retain the existing unique-ID migration path.
        CouplingPort result = null;
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values()) {
            if (module instanceof CouplingSocketModule socket) for (var port : socket.ports()) {
                if (!port.socketId().equals(ref.socketId())) continue;
                if (result != null && !result.equals(port)) return null;
                result = port;
            }
        }
        return result;
    }
    public static List<Link> links(ServerLevel level) {
        String dimension = level.dimension().location().toString();
        return get(level).links.stream().filter(link -> link.first.dimension().equals(dimension)).toList();
    }
    public static void remapMovedBlock(ServerLevel origin, ServerLevel result, BlockPos oldPos,
                                       SubLevelAssemblyHelper.AssemblyTransform transform) {
        CouplingNetworkSavedData data = get(origin);
        for (int i = 0; i < data.links.size(); i++) {
            Link old = data.links.get(i);
            var a = remap(old.first, origin, result, oldPos, transform);
            var b = remap(old.second, origin, result, oldPos, transform);
            if (a != old.first || b != old.second) {
                data.links.set(i, new Link(a, b, old.installedLength, old.slack)); data.setDirty();
            }
        }
    }
    private static CouplingEndpointReference remap(CouplingEndpointReference ref, ServerLevel origin, ServerLevel result,
                                                   BlockPos oldPos, SubLevelAssemblyHelper.AssemblyTransform transform) {
        if (!ref.dimension().equals(origin.dimension().location().toString()) || !ref.pos().equals(oldPos)) return ref;
        BlockPos moved = transform.apply(oldPos);
        var sub = dev.ryanhcode.sable.Sable.HELPER.getContaining(result, moved);
        return new CouplingEndpointReference(result.dimension().location().toString(), moved, ref.module(),
                sub == null ? null : sub.getUniqueId(), ref.socketId());
    }
    private static CouplingNetworkSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CouplingNetworkSavedData data = new CouplingNetworkSavedData();
        Set<UUID> occupied = new HashSet<>();
        for (Tag element : tag.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            var a = CouplingEndpointReference.load(entry.getCompound("a"));
            var b = CouplingEndpointReference.load(entry.getCompound("b"));
            double length = entry.getDouble("length");
            if (a == null || b == null || a.sameSocket(b) || !a.dimension().equals(b.dimension())
                    || occupied.contains(a.socketId()) || occupied.contains(b.socketId())
                    || !Double.isFinite(length) || length <= 0 || length > MAX_INSTALL_DISTANCE) continue;
            occupied.add(a.socketId()); occupied.add(b.socketId());
            data.links.add(new Link(a, b, length, entry.contains("slack")?CableCurve.sanitize(entry.getDouble("slack")):CableCurve.AUTOMATIC));
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Link link : links) {
            CompoundTag entry = new CompoundTag(), a = new CompoundTag(), b = new CompoundTag();
            link.first.save(a, registries); link.second.save(b, registries);
            entry.put("a", a); entry.put("b", b); entry.putDouble("length", link.installedLength); entry.putDouble("slack",link.slack); list.add(entry);
        }
        tag.put("links", list); return tag;
    }
    /** Compare-and-set rejects edits from an old GUI after rewiring or another player's edit. */
    public static boolean adjustSlack(ServerLevel level, CouplingPort port, UUID peer, double expected, double value) {
        if(!level.getServer().isSameThread() || !Double.isFinite(value) || value<0 || value>CableCurve.MAX_SLACK)return false;
        var data=get(level);
        for(int i=0;i<data.links.size();i++){
            var link=data.links.get(i);
            if(!link.contains(port.reference()))continue;
            var other=link.first.sameSocket(port.reference())?link.second:link.first;
            if(!other.socketId().equals(peer)||Double.compare(link.slack,expected)!=0)return false;
            data.links.set(i,new Link(link.first,link.second,link.installedLength,value));data.setDirty();
            port.module().setCableSlack(port.index(),value);
            var target=resolvePort(level,other);
            if(target!=null)target.module().setCableSlack(target.index(),value);
            return true;
        }
        return false;
    }
    public record Link(CouplingEndpointReference first, CouplingEndpointReference second, double installedLength, double slack) {
        public Link(CouplingEndpointReference first,CouplingEndpointReference second,double installedLength){this(first,second,installedLength,CableCurve.AUTOMATIC);}
        public boolean contains(CouplingEndpointReference endpoint) {
            return first.sameSocket(endpoint) || second.sameSocket(endpoint);
        }
    }
}
