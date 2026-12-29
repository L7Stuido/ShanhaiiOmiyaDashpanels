package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Persistent cab configuration, independent of transient player input ownership. */
public final class CabBindings extends SavedData {
    public static final int MAX_PANELS = 32, MAX_WIDGETS = 512;
    public record Panel(UUID id, BlockPos pos) {}
    public record Widget(double x,double y,double scale,boolean hidden,int layer,String group,int anchor,double opacity,int decimals,String format) {
        public Widget(double x,double y,double scale,boolean hidden){this(x,y,scale,hidden,0,"",0,1,1,"{channel} {value} {unit}");}
        public Widget {x=finite(x,-1,1,.02);y=finite(y,-1,1,.15);scale=finite(scale,.25,3,1);opacity=finite(opacity,.1,1,1);
            layer=Math.clamp(layer,-128,128);anchor=Math.clamp(anchor,0,8);decimals=Math.clamp(decimals,0,3);
            group=group==null?"":group.substring(0,Math.min(32,group.length()));format=format==null?"{channel} {value} {unit}":format.substring(0,Math.min(128,format.length()));}
        private static double finite(double n,double min,double max,double fallback){return Double.isFinite(n)?Math.clamp(n,min,max):fallback;}
        public Widget position(double px,double py){return new Widget(px,py,scale,hidden,layer,group,anchor,opacity,decimals,format);}
        public Widget scaled(double value){return new Widget(x,y,value,hidden,layer,group,anchor,opacity,decimals,format);}
        public Widget visibility(boolean hide){return new Widget(x,y,scale,hide,layer,group,anchor,opacity,decimals,format);}
        public CompoundTag save(){var n=new CompoundTag();n.putInt("schema",3);n.putDouble("x",x);n.putDouble("y",y);n.putDouble("scale",scale);n.putBoolean("hidden",hidden);
            n.putInt("layer",layer);n.putString("group",group);n.putInt("anchor",anchor);n.putDouble("opacity",opacity);n.putInt("decimals",decimals);n.putString("format",format);return n;}
        public static Widget load(CompoundTag n){return n.getInt("schema")<2?new Widget(n.getDouble("x"),n.getDouble("y"),n.getDouble("scale"),n.getBoolean("hidden")):
            new Widget(n.getDouble("x"),n.getDouble("y"),n.getDouble("scale"),n.getBoolean("hidden"),n.getInt("layer"),n.getString("group"),n.getInt("anchor"),n.getDouble("opacity"),n.getInt("decimals"),n.getString("format"));}
    }
    public static final class Cab {
        public final UUID id;
        public final BlockPos seat;
        public int seatIndex;
        public BlockPos master;
        public boolean occupiedBy(ServerPlayer player) {
            return seat.equals(occupiedSeat(player)) && (seatIndex==0 || seatIndex==occupiedIndex(player));
        }
        public UUID body;
        public Direction forward;
        private Direction normal;
        public void drivingEnd(boolean rear) {
            if (normal == null) normal = forward;
            if (normal != null) forward = rear ? normal.getOpposite() : normal;
            if (!rear) normal = null;
        }
        public Direction savedDirection() { return normal == null ? forward : normal; }
        public final List<Panel> panels = new ArrayList<>();
        public final Map<String, Widget> layout = new LinkedHashMap<>();
        public final Map<UUID, Map<String, Widget>> personalLayouts = new LinkedHashMap<>();
        public final Map<UUID, Set<String>> dismissedWidgets = new LinkedHashMap<>();
        public final Set<UUID> editors = new HashSet<>();
        public long layoutRevision;
        public Map<String,Widget> layoutFor(UUID player) { var result=new LinkedHashMap<>(layout);result.putAll(personalLayouts.getOrDefault(player,Map.of()));dismissedWidgets.getOrDefault(player,Set.of()).forEach(result::remove);return Map.copyOf(result); }
        public void replaceLayout(UUID player,Map<String,Widget> widgets,boolean shared,Set<String> live){
            if(shared){
                var deleted=new HashSet<>(layout.keySet());deleted.removeAll(widgets.keySet());deleted.removeAll(live);
                deleted.removeIf(k->k.startsWith("system/"));
                // Personal drafts used to contain merged shared entries. Do not resurrect deleted orphans.
                personalLayouts.values().forEach(v->deleted.forEach(v::remove));
                dismissedWidgets.values().forEach(v->v.removeAll(deleted));
                layout.clear();layout.putAll(widgets);layoutRevision++;
            }else{
                var dismissed=new HashSet<>(layout.keySet());dismissed.removeAll(widgets.keySet());dismissed.removeAll(live);
                dismissed.removeIf(k->k.startsWith("system/"));
                if(dismissed.isEmpty())dismissedWidgets.remove(player);else dismissedWidgets.put(player,dismissed);
                personalLayouts.put(player,new LinkedHashMap<>(widgets));
            }
        }
        public boolean canEditShared(ServerPlayer player) { return player.hasPermissions(2)||editors.contains(player.getUUID()); }
        public Cab(UUID id, BlockPos seat) { this.id = id; this.seat = seat.immutable(); }
    }
    private record Seat(BlockPos pos,int index) {}
    private final Map<Seat, Cab> cabs = new LinkedHashMap<>();
    public static int occupiedIndex(ServerPlayer player) {
        var seat=player.getVehicle();
        return seat==null?0:seat.getPersistentData().getInt("OmiyaSeatIndex");
    }
    private ServerLevel owner;
    private boolean reconciled;
    public static CabBindings get(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(new Factory<>(CabBindings::new, CabBindings::load), "reverser_addon_cabs");
        data.owner = level;
        if (!data.reconciled) data.reconcile();
        return data;
    }
    static UUID bodyId(ServerLevel level, BlockPos pos) {
        var body = SableCompanion.INSTANCE.getContaining(level, pos); return body == null ? null : body.getUniqueId();
    }
    private boolean matchesBody(Cab cab) { return owner == null || Objects.equals(cab.body, bodyId(owner, cab.seat)); }
    private static boolean sameStoredBody(Cab first, Cab second) {
        return Objects.equals(first.body, second.body);
    }
    /**
     * A blueprint can restore CabBindings before Sable has finished exposing
     * the seat's plot chunk.  In that window the new Cab has no body UUID and
     * the traction backend would reject it forever.  Refresh resolved seats
     * lazily once the body becomes visible, while preserving the previous UUID
     * during an ordinary chunk unload.
     */
    private void refreshBodies() {
        if (owner == null) return;
        boolean changed = false;
        for (Cab cab : cabs.values()) {
            UUID resolved = bodyId(owner, cab.seat);
            if (resolved != null && !resolved.equals(cab.body)) {
                cab.body = resolved;
                changed = true;
            }
        }
        if (changed) setDirty();
    }
    public Collection<Cab> all() { refreshBodies(); return cabs.values().stream().filter(this::matchesBody).toList(); }
    /** Keep a bound panel under cab authority even while its seat chunk is unloaded. */
    public Set<BlockPos> boundPanelPositions(UUID body) {
        refreshBodies();
        Set<BlockPos> positions = new HashSet<>();
        for (Cab cab : cabs.values()) {
            if (body.equals(cab.body)) for (Panel panel : cab.panels) positions.add(panel.pos());
        }
        return positions;
    }
    public Cab at(BlockPos seat) { return at(seat,0); }
    public Cab at(BlockPos seat,int index) {
        refreshBodies();
        var cab=cabs.get(new Seat(seat,index));
        if(cab==null && index!=0) cab=cabs.get(new Seat(seat,0));
        return cab!=null && matchesBody(cab)?cab:null;
    }
    public void restore(Cab cab) {
        if (cab == null) return;
        if (owner != null) {
            UUID body = bodyId(owner, cab.seat);
            // An unloaded Sable seat also reports null; keep the persisted body
            // id until the assembly is available again.
            if (body != null) cab.body = body;
        }
        Set<BlockPos> claimed = new HashSet<>();
        cabs.values().stream().filter(other -> other != cab && (!other.seat.equals(cab.seat) || other.seatIndex!=cab.seatIndex) && sameStoredBody(cab, other))
                .flatMap(other -> other.panels.stream()).map(Panel::pos).forEach(claimed::add);
        sanitize(cab, claimed);
        cabs.put(new Seat(cab.seat,cab.seatIndex), cab); reconciled = true; setDirty();
    }
    /** Remove duplicate or cross-cab panel entries after a blueprint/world load. */
    private void reconcile() {
        Map<UUID, Set<BlockPos>> claimedByBody = new HashMap<>();
        boolean changed = false;
        for (Cab cab : cabs.values()) {
            // Loading is not an assembly operation. A different body here may
            // have recycled an old plot; only explicit restore/remap may adopt it.
            Set<BlockPos> claimed = claimedByBody.computeIfAbsent(cab.body, ignored -> new HashSet<>());
            List<Panel> before = List.copyOf(cab.panels);
            sanitize(cab, claimed);
            if (!before.equals(cab.panels)) changed = true;
            cab.panels.forEach(panel -> claimed.add(panel.pos()));
        }
        reconciled = true;
        if (changed) setDirty();
    }
    private static void sanitize(Cab cab, Set<BlockPos> claimed) {
        Set<BlockPos> own = new HashSet<>();
        List<Panel> filtered = new ArrayList<>();
        for (Panel panel : cab.panels) {
            if (panel == null || panel.id() == null || panel.pos() == null || filtered.size() >= MAX_PANELS) continue;
            BlockPos pos = panel.pos().immutable();
            if (!own.add(pos) || claimed.contains(pos)) continue;
            filtered.add(new Panel(panel.id(), pos));
        }
        cab.panels.clear();
        cab.panels.addAll(filtered);
    }
    public static boolean isSeat(ServerLevel level, BlockPos pos) {
        return pos != null && (isCreateSeat(level, pos) || WorkshopSeats.isDriverSeat(level, pos));
    }
    private static boolean isCreateSeat(ServerLevel level, BlockPos pos) {
        var body = SableCompanion.INSTANCE.getContaining(level, pos);
        if (body instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub) {
            if (sub.getPlot() == null) return false;
            var chunk = sub.getPlot().getChunk(sub.getPlot().toLocal(new net.minecraft.world.level.ChunkPos(pos)));
            return chunk != null && chunk.getBlockState(pos).getBlock() instanceof SeatBlock;
        }
        return level.hasChunkAt(pos) && level.getBlockState(pos).getBlock() instanceof SeatBlock;
    }
    public static BlockPos occupiedSeat(ServerPlayer player) {
        if (player.getVehicle() == null) return null;
        if (!(player.getVehicle() instanceof SeatEntity seat)) return WorkshopSeats.occupiedCab(player);
        BlockPos pos = seat.blockPosition();
        // SimuRail Plus stores the original seat block when its visible seat is offset.
        try {
            Object anchor = seat.getClass().getMethod("simurail$getSeatBlockPos").invoke(seat);
            if (anchor instanceof BlockPos original) pos = original;
        } catch (NoSuchMethodException absent) {
        } catch (ReflectiveOperationException failure) { return null; }
        return isCreateSeat(player.serverLevel(), pos) ? pos.immutable() : null;
    }
    public boolean bind(ServerLevel level, BlockPos seat, BlockPos panel) {
        if (!isSeat(level, seat) || !(SableDashpanelsAccess.findBlockEntity(level, panel) instanceof AbstractPanelBlockEntity)) return false;
        if (SableCompanion.INSTANCE.getContaining(level, seat) != SableCompanion.INSTANCE.getContaining(level, panel)) return false;
        if (seat.distSqr(panel) > 64 * 64) return false;
        Cab cab = at(seat);
        if (cab==null && cabs.keySet().stream().anyMatch(k->k.pos.equals(seat))) return false;
        if (cab == null) { cab = new Cab(UUID.randomUUID(), seat); restore(cab); }
        if (cab.panels.stream().anyMatch(p -> p.pos.equals(panel))) return true;
        // A panel belongs to one driving end. Allowing the same panel to be
        // attached to both ends makes the HUD and manual authority race.
        Cab boundCab = cab;
        Cab targetCab = cab;
        if (cabs.values().stream()
                .filter(other -> sameStoredBody(targetCab, other))
                .anyMatch(other -> other != boundCab && other.panels.stream().anyMatch(p -> p.pos.equals(panel)))) return false;
        if (cab.panels.size() >= MAX_PANELS) return false;
        cab.panels.add(new Panel(UUID.randomUUID(), panel.immutable())); setDirty(); return true;
    }
    public boolean disconnect(Cab cab, UUID panelId) {
        if (cab == null || panelId == null) return false;
        boolean changed = cab.panels.removeIf(panel -> panel.id.equals(panelId));
        if (changed) setDirty();
        return changed;
    }
    public void remove(BlockPos pos) {
        boolean changed = cabs.keySet().removeIf(key->key.pos.equals(pos));
        for (Cab cab : cabs.values()) changed |= cab.panels.removeIf(p -> p.pos.equals(pos));
        if (changed) setDirty();
    }
    public static void remapAssembly(ServerLevel origin, SubLevelAssemblyHelper.AssemblyTransform transform, Iterable<BlockPos> moved) {
        Set<BlockPos> positions = new HashSet<>(); moved.forEach(p -> positions.add(p.immutable()));
        SeatBindingCableItem.forgetMoved(origin, positions);
        var source = get(origin); var destination = get(transform.getLevel());
        record Remap(Cab original, Cab next, CabBindings target) {}
        List<Remap> remaps = new ArrayList<>();
        for (Cab cab : List.copyOf(source.cabs.values())) {
            boolean seatMoved = positions.contains(cab.seat);
            if (!seatMoved && cab.panels.stream().noneMatch(p -> positions.contains(p.pos))) continue;
            Cab next = new Cab(cab.id, seatMoved ? transform.apply(cab.seat) : cab.seat);
            next.seatIndex=cab.seatIndex;
            if(cab.master!=null) next.master=seatMoved?transform.apply(cab.master):cab.master;
            next.body = seatMoved ? bodyId(transform.getLevel(), next.seat) : cab.body;
            next.forward=cab.forward;
            if(seatMoved&&cab.forward!=null){var delta=transform.apply(cab.seat.relative(cab.forward)).subtract(transform.apply(cab.seat));
                next.forward=Direction.getNearest(delta.getX(),delta.getY(),delta.getZ());}
            for (Panel p : cab.panels) {
                boolean panelMoved = positions.contains(p.pos);
                if (origin != transform.getLevel() && seatMoved != panelMoved) continue;
                BlockPos nextPanel = panelMoved ? transform.apply(p.pos) : p.pos;
                // Moving just one endpoint is valid inside the same body, but
                // must not leave a cross-body link after a split/partial assembly.
                ServerLevel nextLevel = seatMoved ? transform.getLevel() : origin;
                if (!Objects.equals(next.body, bodyId(nextLevel, nextPanel))) continue;
                next.panels.add(new Panel(p.id, nextPanel));
            }
            next.layout.putAll(cab.layout);next.personalLayouts.putAll(cab.personalLayouts);next.dismissedWidgets.putAll(cab.dismissedWidgets);next.editors.addAll(cab.editors);next.layoutRevision=cab.layoutRevision;
            remaps.add(new Remap(cab, next, seatMoved ? destination : source));
        }
        // Remove every old key before inserting any new one: target coordinates
        // can overlap another moved seat's old position in a translation/rotation.
        for (Remap remap : remaps) source.cabs.remove(new Seat(remap.original.seat,remap.original.seatIndex));
        if (!remaps.isEmpty()) source.setDirty();
        for (Remap remap : remaps) remap.target.restore(remap.next);
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Cab cab : cabs.values()) {
            CompoundTag n = new CompoundTag(); n.putUUID("id", cab.id); n.putLong("seat", cab.seat.asLong());
            if(cab.seatIndex>0)n.putInt("seatIndex",cab.seatIndex);
            if(cab.master!=null)n.putLong("master",cab.master.asLong());
            if (cab.body != null) n.putUUID("body", cab.body);
            if(cab.forward!=null)n.putString("forward",cab.savedDirection().getName());
            ListTag panels = new ListTag(); for (Panel p : cab.panels) {
                CompoundTag v = new CompoundTag(); v.putUUID("id", p.id); v.putLong("pos", p.pos.asLong()); panels.add(v);
            }
            n.put("panels", panels); n.put("layout", saveLayout(cab.layout));
            var personal=new CompoundTag();cab.personalLayouts.forEach((id,v)->personal.put(id.toString(),saveLayout(v)));n.put("personal",personal);
            var dismissed=new CompoundTag();cab.dismissedWidgets.forEach((id,keys)->{var entries=new ListTag();keys.forEach(k->entries.add(StringTag.valueOf(k)));dismissed.put(id.toString(),entries);});n.put("dismissed",dismissed);
            var editors=new ListTag();cab.editors.forEach(id->editors.add(StringTag.valueOf(id.toString())));n.put("editors",editors);
            n.putLong("layout_revision",cab.layoutRevision);list.add(n);
        }
        tag.putInt("schema", 2); tag.put("cabs", list); return tag;
    }
    public static CompoundTag saveLayout(Map<String, Widget> layout) {
        CompoundTag tag = new CompoundTag(); layout.forEach((key, value) -> tag.put(key, value.save())); return tag;
    }
    public static Map<String, Widget> loadLayout(CompoundTag tag) {
        Map<String, Widget> result = new LinkedHashMap<>();
        tag.getAllKeys().stream().filter(k -> k.length() <= 180).sorted().limit(MAX_WIDGETS)
                .forEach(k -> {
                    CompoundTag saved = tag.getCompound(k);
                    Widget widget = Widget.load(saved);
                    if (k.equals("system/train_dynamics") && saved.getInt("schema") < 3)
                        widget = widget.scaled(widget.scale() * .52);
                    result.put(k, widget);
                });
        return result;
    }
    public static CabBindings load(CompoundTag tag, HolderLookup.Provider registries) {
        CabBindings result = new CabBindings();
        for (Tag value : tag.getList("cabs", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) value; if (!n.hasUUID("id")) continue;
            Cab cab = new Cab(n.getUUID("id"), BlockPos.of(n.getLong("seat")));
            cab.seatIndex=n.getInt("seatIndex");
            if(n.contains("master",Tag.TAG_LONG))cab.master=BlockPos.of(n.getLong("master"));
            if (n.hasUUID("body")) cab.body = n.getUUID("body");
            cab.forward=Direction.byName(n.getString("forward"));
            for (Tag v : n.getList("panels", Tag.TAG_COMPOUND)) {
                CompoundTag p = (CompoundTag) v;
                if (p.hasUUID("id") && cab.panels.size() < MAX_PANELS) cab.panels.add(new Panel(p.getUUID("id"), BlockPos.of(p.getLong("pos"))));
            }
            cab.layout.putAll(loadLayout(n.getCompound("layout")));
            var personal=n.getCompound("personal");for(String id:personal.getAllKeys())try{cab.personalLayouts.put(UUID.fromString(id),loadLayout(personal.getCompound(id)));}catch(IllegalArgumentException ignored){}
            var dismissed=n.getCompound("dismissed");for(String id:dismissed.getAllKeys())try{var keys=new HashSet<String>();for(Tag k:dismissed.getList(id,Tag.TAG_STRING))if(k.getAsString().length()<=180&&keys.size()<MAX_WIDGETS)keys.add(k.getAsString());cab.dismissedWidgets.put(UUID.fromString(id),keys);}catch(IllegalArgumentException ignored){}
            for(Tag id:n.getList("editors",Tag.TAG_STRING))try{cab.editors.add(UUID.fromString(id.getAsString()));}catch(IllegalArgumentException ignored){}
            cab.layoutRevision=n.getLong("layout_revision");result.cabs.put(new Seat(cab.seat,cab.seatIndex), cab);
        }
        return result;
    }
}
