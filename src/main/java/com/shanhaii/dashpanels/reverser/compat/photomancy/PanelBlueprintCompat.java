package com.shanhaii.dashpanels.reverser.compat.photomancy;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.crew.CabinPlan;
import dev.rew1nd.sableschematicapi.api.blueprint.*;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.content.modules.key_switch.BoundModule;
import moth.boxxed.panels.index.PanelDataComponents;
import moth.boxxed.panels.util.ShortUUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import java.util.*;

/** Optional Photomancy API integration. This class is only loaded after the mod check. */
public final class PanelBlueprintCompat implements SableBlueprintEvent, SableBlueprintBlockMapper {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PanelBlueprintCompat.class);
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("reverser_addon", "panel_connections");
    private static boolean registered;
    public static void register() {
        if (registered) return;
        registered = true;
        var bridge = new PanelBlueprintCompat();
        for (var block : BuiltInRegistries.BLOCK) if (block instanceof AbstractPanelBlock)
            SableBlueprintMapperRegistry.register(block, bridge);
        SableBlueprintEventRegistry.register(bridge);
        DriveBlueprintRecovery.register();
    }
    @Override public ResourceLocation id() { return ID; }

    @Override public CompoundTag save(BlueprintBlockSaveContext context, CompoundTag tag) {
        if (tag == null) return null;
        CompoundTag copy = tag.copy();
        // All module config stays in native NBT, including future panel/seat/HUD configuration.
        // Only references and runtime claims are changed by this mapper.
        visitItems(copy, item -> {
            var stack = ItemStack.parseOptional(context.registryAccess(), item);
            var bound = stack.get(PanelDataComponents.BOUND_MODULE.get());
            if (bound != null) context.blockRef(bound.pos()).ifPresent(ref -> item.put("sorr_blueprint_key_ref", writeRef(ref)));
        });
        for(var module:moduleTags(copy)){
            var config=module.getCompound("config");var refs=new CompoundTag();
            for(String end:List.of("end_a","end_b"))if(config.getCompound(end+"_automatic").getBoolean("value"))for(String part:List.of("coupler","bp","air","supplies")){
                String key=end+"_"+part;var value=config.getCompound(key);
                try{var offset=com.shanhaii.omiyadashpanels.operations.VehicleEndConfig.offset(new net.minecraft.world.phys.Vec3(value.getDouble("x"),value.getDouble("y"),value.getDouble("z")));
                    context.blockRef(context.storagePos().offset(offset)).ifPresent(ref->refs.put(key,writeRef(ref)));
                }catch(IllegalArgumentException invalid){}
            }
            module.put("sorr_end_refs",refs);
        }
        return copy;
    }
    private static List<CompoundTag> moduleTags(CompoundTag tag){var list=new ArrayList<CompoundTag>();for(Tag n:tag.getList("modules",Tag.TAG_COMPOUND))list.add((CompoundTag)n);
        for(int i=0;i<Math.min(4096,tag.getInt("modules_size"));i++)if(tag.contains("module_"+i,Tag.TAG_COMPOUND))list.add(tag.getCompound("module_"+i));return list;}
    @Override public void beforeLoadBlockEntity(BlueprintBlockPlaceContext context, CompoundTag tag) {
        remapPanelTag(context.session(), context.placedStoragePos(), tag);
        visitItems(tag, item -> {
            var stack = ItemStack.parseOptional(context.level().registryAccess(), item);
            var bound = stack.get(PanelDataComponents.BOUND_MODULE.get());
            if (bound == null) return;
            BlockPos target = item.contains("sorr_blueprint_key_ref")
                    ? context.session().mapBlock(readRef(item.getCompound("sorr_blueprint_key_ref"))) : null;
            if (target == null) stack.remove(PanelDataComponents.BOUND_MODULE.get());
            else stack.set(PanelDataComponents.BOUND_MODULE.get(), new BoundModule(target, mappedKey(context.session(), bound.uuid())));
            CompoundTag replacement = (CompoundTag) stack.save(context.level().registryAccess());
            item.getAllKeys().stream().toList().forEach(item::remove); item.merge(replacement);
        });
    }
    public static void remapPanelTag(BlueprintPlaceSession session, BlockPos target, CompoundTag tag) {
        if (tag.contains("network", Tag.TAG_STRING)) {
            try { tag.putString("network", session.allocateMappedUuid(UUID.fromString(tag.getString("network"))).toString()); }
            catch (IllegalArgumentException invalid) { tag.remove("network"); }
        }
        List<CompoundTag> modules = new ArrayList<>();
        for (Tag entry : tag.getList("modules", Tag.TAG_COMPOUND)) modules.add((CompoundTag) entry);
        for (int i = 0; i < Math.min(4096, tag.getInt("modules_size")); i++)
            if (tag.contains("module_" + i, Tag.TAG_COMPOUND)) modules.add(tag.getCompound("module_" + i));
        for (CompoundTag module : modules) {
            var config=module.getCompound("config");var refs=module.getCompound("sorr_end_refs");
            for(String end:List.of("end_a","end_b"))if(config.getCompound(end+"_automatic").getBoolean("value"))for(String part:List.of("coupler","bp","air","supplies")){
                String key=end+"_"+part;BlockPos mapped=refs.contains(key)?session.mapBlock(readRef(refs.getCompound(key))):null;
                if(mapped==null){config.getCompound(end+"_automatic").putBoolean("value",false);continue;}
                var delta=mapped.subtract(target);var value=config.getCompound(key);value.putDouble("x",delta.getX());value.putDouble("y",delta.getY());value.putDouble("z",delta.getZ());
            }
            module.remove("sorr_end_refs");
            if (isTrainControlModuleTag(module)) {
                // A source blueprint may use an older module discriminator
                // (`id`, `module_type`, or `moduleId`).  Reset runtime state
                // for all recognized forms so a copied cab cannot wake up as
                // an active transmitter before its new bindings are restored.
                module.putBoolean("transmitter", false);
                module.putBoolean("auto_mode", false);
                module.putInt("status", TrainControlModule.WAITING);
                module.putInt("discovered", 0);
                module.putInt("controlled", 0);
                module.putInt("rejected", 0);
                module.putBoolean("previously_receiving", false);
                module.putBoolean("last_travel_reverse", false);
                module.remove("ats");
                module.putBoolean("emergency_latched", false);
                module.putBoolean("acknowledge_high", false);
                module.putBoolean("record_requested", false);
                module.remove("record_status");
                module.putBoolean("require_selector_reset", false);
            }
            for (String key : List.of("socket_id", "socket_b_id", "sorr_module_id"))
                if (module.hasUUID(key)) module.putUUID(key, session.allocateMappedUuid(module.getUUID(key)));
            for (String key : List.of("coupling_link", "coupling_link_b", "plug_holder_0", "plug_holder_1")) module.remove(key);
            if (module.getString("type").equals("reverser_addon:dual_coupling_socket")) module.putBoolean("jumper_initialized", true);
            if (module.contains("key_id")) mappedKey(session, ShortUUID.fromTag("key_id", module)).put("key_id", module);
        }
    }
    private static boolean isTrainControlModuleTag(CompoundTag module) {
        for (String key : List.of("type", "id", "module_type", "moduleId", "module_id")) {
            if (!module.contains(key, Tag.TAG_STRING)) continue;
            String value = module.getString(key).toLowerCase(Locale.ROOT);
            if (value.equals("train_control") || value.endsWith(":train_control")
                    || value.endsWith("/train_control")) return true;
        }
        // Some early panel versions omitted the discriminator while retaining
        // the unique total-controller state fields.
        return module.contains("physical_traction", Tag.TAG_COMPOUND)
                && module.contains("transmitter") && module.contains("auto_mode");
    }
    private static ShortUUID mappedKey(BlueprintPlaceSession session, ShortUUID source) {
        UUID mapped = session.allocateMappedUuid(new UUID(0x534f52524b455900L, source.getBits()));
        return ShortUUID.fromInt((int) mapped.getLeastSignificantBits());
    }
    private static void visitItems(Tag root, java.util.function.Consumer<CompoundTag> visitor) {
        if (root instanceof CompoundTag tag) {
            if (tag.contains("id", Tag.TAG_STRING) && tag.contains("count", Tag.TAG_INT)) { visitor.accept(tag); return; }
            for (String key : tag.getAllKeys().stream().toList()) visitItems(tag.get(key), visitor);
        } else if (root instanceof ListTag list) for (Tag entry : list) visitItems(entry, visitor);
    }
    @Override public void onSaveAfterBlocks(BlueprintSaveSession session, CompoundTag data) {
        data.putInt("schema", 2);
        Map<UUID, CompoundTag> sockets = new HashMap<>();
        Set<BlueprintBlockRef> selected = new HashSet<>();
        ListTag cabins = new ListTag();
        for (var block : session.savedBlocks().blocks()) {
            selected.add(block.ref());
            String layout = CabinPlan.capture(block.blockEntity());
            if (!layout.isEmpty()) {
                var cabin = writeRef(block.ref());
                cabin.putString("layout",layout);
                cabins.add(cabin);
            }
            if (block.blockEntity() instanceof AbstractPanelBlockEntity panel)
                for (var module : panel.getModules().values()) if (module instanceof CouplingSocketModule socket)
                    for (var port : socket.ports()) {
                        CompoundTag ref = writeRef(block.ref()); ref.putUUID("socket", port.socketId()); sockets.put(port.socketId(), ref);
                    }
        }
        if (!cabins.isEmpty()) data.put("passenger_cabins",cabins);
        ListTag cables = new ListTag(); int external = 0;
        for (var link : CouplingNetworkSavedData.links(session.level())) {
            var a = sockets.get(link.first().socketId()); var b = sockets.get(link.second().socketId());
            if (a == null && b == null) continue;
            if (a == null || b == null) { external++; continue; }
            CompoundTag entry = new CompoundTag(); entry.put("a", a.copy()); entry.put("b", b.copy());
            entry.putDouble("length", link.installedLength()); cables.add(entry);
        }
        data.put("cables", cables);
        ListTag telemetry = new ListTag();
        String dimension = session.level().dimension().location().toString();
        CompoundTag network = TelemetryNetworkSavedData.get(session.level()).save(new CompoundTag(), session.level().registryAccess());
        for (Tag value : network.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            if (!entry.getString("source_dimension").equals(dimension) || !entry.getString("panel_dimension").equals(dimension)) continue;
            var a = session.blockRef(BlockPos.of(entry.getLong("source_pos"))).orElse(null);
            var b = session.blockRef(BlockPos.of(entry.getLong("panel_pos"))).orElse(null);
            if (a == null || b == null || !selected.contains(a) || !selected.contains(b)) {
                if (selected.contains(a) || selected.contains(b)) external++;
                continue;
            }
            CompoundTag saved = new CompoundTag(); saved.put("a", writeRef(a)); saved.put("b", writeRef(b));
            saved.putString("source_type", entry.getString("source_type")); saved.putString("module", entry.getString("module"));
            telemetry.add(saved);
        }
        data.put("telemetry", telemetry);
        ListTag cabs = new ListTag();
        for (var cab : CabBindings.get(session.level()).all()) {
            var seat = session.blockRef(cab.seat).orElse(null);
            if (seat == null || !selected.contains(seat)) continue;
            CompoundTag n = new CompoundTag(); n.put("seat", writeRef(seat)); n.putUUID("id", cab.id);
            if(cab.seatIndex>0)n.putInt("seatIndex",cab.seatIndex);
            if(cab.master!=null)session.blockRef(cab.master).filter(selected::contains).ifPresent(ref->n.put("master",writeRef(ref)));
            if(cab.forward!=null)n.putString("forward",cab.forward.getName());
            ListTag targets = new ListTag();
            for (var panel : cab.panels) {
                var ref = session.blockRef(panel.pos()).orElse(null);
                if (ref == null || !selected.contains(ref)) { external++; continue; }
                CompoundTag p = writeRef(ref); p.putUUID("id", panel.id()); targets.add(p);
            }
            n.put("panels", targets); n.put("layout", CabBindings.saveLayout(cab.layout));
            var personal=new CompoundTag();cab.personalLayouts.forEach((player,layout)->personal.put(player.toString(),CabBindings.saveLayout(cab.layoutFor(player))));
            n.put("personal",personal);cabs.add(n);
        }
        data.put("cabs", cabs); data.putInt("external_skipped", external);
        LOG.info("Panel blueprint saved: {} cables, {} telemetry links, {} external links excluded", cables.size(), telemetry.size(), external);
    }
    @Override public void onPlaceAfterBlocks(BlueprintPlaceSession session, CompoundTag data) {
        com.shanhaii.dashpanels.reverser.compat.SableBrakeRuntime.invalidate(session.level());
        DriveBlueprintRecovery.enqueue(session);
        for(var block:session.placedBlocks().blocks())if(block.blockEntity() instanceof AbstractPanelBlockEntity)
            cn.wanggong.railbrakes.compat.BlueprintReadiness.begin(session,block.placedSubLevelUuid(),cn.wanggong.railbrakes.compat.BlueprintReadiness.Phase.PANELS);
        Runnable restore = () -> {
            try { restoreConnections(session, data); }
            finally { cn.wanggong.railbrakes.compat.BlueprintReadiness.complete(session,cn.wanggong.railbrakes.compat.BlueprintReadiness.Phase.PANELS); }
        };
        // 1.0.29 adds commit callbacks; 1.0.27's public final placement phase is supported too.
        try { session.getClass().getMethod("deferUntilCommitted", Runnable.class).invoke(session, restore); }
        catch (NoSuchMethodException oldApi) { restore.run(); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot commit panel blueprint connections", failure); }
    }
    public static void restoreConnections(BlueprintPlaceSession session, CompoundTag data) {
        Map<BlueprintBlockRef, AbstractPanelBlockEntity> panels = new HashMap<>();
        for (var block : session.placedBlocks().blocks()) if (block.blockEntity() instanceof AbstractPanelBlockEntity panel) {
            panels.put(block.ref(), panel); CouplingPanels.observe(panel);
            // Native module NBT is loaded before this callback.  Re-apply the
            // placement reset to the live object as a second line of defence
            // when a legacy tag did not match a known discriminator.
            for (var module : panel.getModules().values())
                if (module instanceof TrainControlModule controller) controller.resetAfterBlueprintPlacement();
        }
        // Resolve only model parents present in this placement. All route points remain car-local.
        var placedCabins = new HashMap<BlueprintBlockRef,net.minecraft.world.level.block.entity.BlockEntity>();
        if (data.contains("passenger_cabins",Tag.TAG_LIST)) {
            for (var block : session.placedBlocks().blocks()) {
                if (CabinPlan.isWorkshop(block.blockEntity())) placedCabins.put(block.ref(),block.blockEntity());
            }
        }
        for (Tag value : data.getList("passenger_cabins", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag)value;
            if (!entry.contains("body",Tag.TAG_INT) || !entry.contains("pos",Tag.TAG_LONG)) continue;
            var owner = placedCabins.get(readRef(entry));
            if (owner==null) continue;
            try {
                CabinPlan.restore(owner,entry.getString("layout"));
            } catch (IllegalArgumentException | com.google.gson.JsonParseException invalid) {
                LOG.warn("Could not restore passenger layout at {}",owner.getBlockPos(),invalid);
            }
        }
        int restored = 0, failed = 0;
        for (Tag value : data.getList("cables", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            var a = port(session, panels, entry.getCompound("a")); var b = port(session, panels, entry.getCompound("b"));
            if (a == null || b == null) { failed++; continue; }
            if (a.linkedEndpoint() != null && a.linkedEndpoint().sameSocket(b.reference())) continue;
            if (CouplingNetworkSavedData.restore(session.level(), a.reference(), b.reference(), entry.getDouble("length"))) restored++;
            else failed++;
        }
        for (Tag value : data.getList("telemetry", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            BlockPos source = session.mapBlock(readRef(entry.getCompound("a")));
            var panel = panels.get(readRef(entry.getCompound("b")));
            var type = ResourceLocation.tryParse(entry.getString("source_type"));
            if (source == null || panel == null || type == null || panel.getModule(entry.getString("module")) == null) { failed++; continue; }
            TelemetryNetworkSavedData.connect(session.level(), type, session.level(), source, panel.getBlockPos(), entry.getString("module")); restored++;
        }
        for (Tag value : data.getList("cabs", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) value;
            BlockPos seat = session.mapBlock(readRef(n.getCompound("seat")));
            if (seat == null || !n.hasUUID("id")
                    || (!CabBindings.isSeat(session.level(), seat) && !isPlacedSeat(session, seat))) {
                failed++; continue;
            }
            var cab = new CabBindings.Cab(session.allocateMappedUuid(n.getUUID("id")), seat);
            cab.seatIndex=n.getInt("seatIndex");
            if(n.contains("master",Tag.TAG_COMPOUND))cab.master=session.mapBlock(readRef(n.getCompound("master")));
            cab.forward=net.minecraft.core.Direction.byName(n.getString("forward"));
            Map<String, String> widgetPrefixes = new HashMap<>();
            Map<String, AbstractPanelBlockEntity> widgetPanels = new HashMap<>();
            for (Tag p : n.getList("panels", Tag.TAG_COMPOUND)) {
                CompoundTag target = (CompoundTag) p; BlockPos pos = session.mapBlock(readRef(target));
                if (pos == null || !target.hasUUID("id") || !panels.containsKey(readRef(target))) { failed++; continue; }
                UUID id = session.allocateMappedUuid(target.getUUID("id"));
                cab.panels.add(new CabBindings.Panel(id, pos)); widgetPrefixes.put(target.getUUID("id") + "/", id + "/");
                widgetPanels.put(target.getUUID("id")+"/",panels.get(readRef(target)));
            }
            cab.layout.putAll(remapLayout(session,n.getCompound("layout"),widgetPrefixes,widgetPanels));
            var personal=n.getCompound("personal");for(String player:personal.getAllKeys())try{
                // Player identities remain player identities; only panel/module references are rekeyed.
                cab.personalLayouts.put(UUID.fromString(player),remapLayout(session,personal.getCompound(player),widgetPrefixes,widgetPanels));
            }catch(IllegalArgumentException invalidPlayer){}
            CabBindings.get(session.level()).restore(cab); restored++;
        }
        for (var panel : panels.values()) { panel.setChanged(); panel.blockChanged(); }
        LOG.info("Panel blueprint restored {} connections; {} unavailable/rejected", restored, failed);
        if (failed > 0) throw new IllegalStateException("Panel blueprint: " + failed + " connections could not be restored; see log");
    }
    private static boolean isPlacedSeat(BlueprintPlaceSession session, BlockPos position) {
        for (var block : session.placedBlocks().blocks()) {
            BlockPos mapped = session.mapBlock(block.ref());
            if (!position.equals(mapped)) continue;
            if (block.state().getBlock() instanceof SeatBlock) return true;
            // A new Sable plot may not be visible to VehicleSeats yet. Only restore the
            // binding here. Live input still requires the occupied driver seat.
            var parent = block.blockEntity();
            if (CabinPlan.isWorkshop(parent) && parent.saveWithoutMetadata(session.level().registryAccess())
                    .getCompound("OmiyaAssemblyMounts").getInt("DriverSeat") > 0) return true;
        }
        return false;
    }
    private static Map<String,CabBindings.Widget> remapLayout(BlueprintPlaceSession session,CompoundTag layout,
            Map<String,String> prefixes,Map<String,AbstractPanelBlockEntity> panels){
        var result=new LinkedHashMap<String,CabBindings.Widget>();
        CabBindings.loadLayout(layout).forEach((key,w)->{
            if(key.startsWith("system/")){result.put(key,w);return;}
            for(var entry:prefixes.entrySet())if(key.startsWith(entry.getKey())){
                var panel=panels.get(entry.getKey());String suffix=key.substring(entry.getKey().length());UUID mapped=null;
                try{mapped=session.allocateMappedUuid(UUID.fromString(suffix));}
                catch(IllegalArgumentException legacy){var module=panel.getModule(suffix);if(module instanceof ModuleIdentity id)mapped=id.moduleId();}
                UUID id=mapped;
                // Orphans and references outside the capture cannot become new dangling UUIDs.
                if(id!=null&&panel.getModules().values().stream().anyMatch(m->m instanceof ModuleIdentity identity&&id.equals(identity.moduleId())))
                    result.put(entry.getValue()+id,w);
                break;
            }
        });return result;
    }
    private static CouplingPort port(BlueprintPlaceSession session, Map<BlueprintBlockRef, AbstractPanelBlockEntity> panels, CompoundTag tag) {
        if (!tag.hasUUID("socket")) return null;
        var panel = panels.get(readRef(tag)); if (panel == null) return null;
        UUID id = session.allocateMappedUuid(tag.getUUID("socket")); if (id == null) return null;
        for (var module : panel.getModules().values()) if (module instanceof CouplingSocketModule socket)
            for (var port : socket.ports()) if (port.socketId().equals(id)) return port;
        return null;
    }
    private static CompoundTag writeRef(BlueprintBlockRef ref) {
        CompoundTag tag = new CompoundTag(); tag.putInt("body", ref.subLevelId()); tag.putLong("pos", ref.localPos().asLong()); return tag;
    }
    private static BlueprintBlockRef readRef(CompoundTag tag) { return new BlueprintBlockRef(tag.getInt("body"), BlockPos.of(tag.getLong("pos"))); }
}
