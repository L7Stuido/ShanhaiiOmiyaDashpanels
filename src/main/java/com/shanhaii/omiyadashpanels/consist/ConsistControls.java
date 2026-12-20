package com.shanhaii.omiyadashpanels.consist;

import cn.wanggong.railbrakes.compat.BlueprintReadiness;
import com.google.gson.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Server-thread placement transaction. Release works on either side of PlacementGuard.remove. */
public final class ConsistControls {
    private ConsistControls() {}

    static final class Ledger extends SavedData {
        final CompoundTag jobs;
        final Map<String,Object> barriers = new HashMap<>();
        final Set<UUID> watched = new HashSet<>();
        final Map<String,Set<String>> isolatedContacts = new HashMap<>();
        void indexContacts(CompoundTag job,boolean add) {
            for (var entry : job.getList("pairs",net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var row=(CompoundTag)entry;
                if (!row.hasUUID("isolateLeft")) continue;
                String a="body:"+row.getUUID("isolateLeft");
                String b="body:"+row.getUUID("isolateRight");
                if (add) {
                    isolatedContacts.computeIfAbsent(a,k->new HashSet<>()).add(b);
                    isolatedContacts.computeIfAbsent(b,k->new HashSet<>()).add(a);
                } else {
                    isolatedContacts.remove(a);
                    isolatedContacts.remove(b);
                }
            }
        }
        boolean observing;
        void watch(ServerLevel level,List<UUID> bodies) {
            var container = SubLevelContainer.getContainer(level);
            if (container == null) return;
            for (UUID id : bodies) if (container.getSubLevel(id) != null) watched.add(id);
            if (observing) return;
            observing = true;
            container.addObserver(new SubLevelObserver() {
                @Override public void onSubLevelRemoved(SubLevel body,SubLevelRemovalReason reason) {
                    UUID id = body.getUniqueId();
                    if (reason != SubLevelRemovalReason.REMOVED || !watched.remove(id)) return;
                    for (var link : CouplingNetworkSavedData.links(level)) {
                        if (id.equals(link.first().subLevelId()) || id.equals(link.second().subLevelId()))
                            CouplingNetworkSavedData.disconnect(level,link.first());
                    }
                    var seats = CabBindings.get(level);
                    for (var cab : seats.all()) if (id.equals(cab.body)) seats.remove(cab.seat);
                }
            });
        }
        Ledger() { jobs = new CompoundTag(); }
        Ledger(CompoundTag tag, HolderLookup.Provider registries) {
            jobs = tag.getCompound("jobs");
            for (String id:jobs.getAllKeys()) indexContacts(jobs.getCompound(id),true);
        }
        static Ledger get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(Ledger::new, Ledger::new), "omiya_consist_controls");
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.put("jobs", jobs.copy()); return tag;
        }
        void unlock(String id) {
            var token = barriers.remove(id);
            if (token != null) BlueprintReadiness.complete(token, BlueprintReadiness.Phase.PLACEMENT);
        }
    }

    static final class Car {
        final ServerSubLevel body;
        final String label;
        final boolean reverse;
        final List<Module> modules = new ArrayList<>();
        final List<Vec3> couplers = new ArrayList<>();
        final List<cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity> hoses = new ArrayList<>();
        Car(ServerSubLevel body, String label, boolean reverse) {
            this.body = body; this.label = label; this.reverse = reverse;
            for (var chunk : body.getPlot().getLoadedChunks()) for (var be : chunk.getChunk().getBlockEntities().values()) {
                if (be.isRemoved()) continue;
                if (BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString().equals("simurail:automatic_coupler"))
                    couplers.add(body.logicalPose().transformPosition(be.getBlockPos().getCenter()));
                if (be instanceof AbstractPanelBlockEntity panel) {
                    CouplingPanels.observe(panel);
                    modules.addAll(panel.getModules().values());
                }
                if (be instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity hose) hoses.add(hose);
            }
        }
        UUID id() { return body.getUniqueId(); }
        List<TrainControlModule> desks() {
            return modules.stream().filter(TrainControlModule.class::isInstance).map(TrainControlModule.class::cast).toList();
        }
    }

    static String string(JsonObject o,String key,String fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : fallback;
    }
    static boolean flag(JsonObject o,String key,boolean fallback) {
        return o.has(key) ? o.get(key).getAsBoolean() : fallback;
    }
    static UUID moduleId(Module m) { return ((ModuleIdentity)(Object)m).moduleId(); }
    static void require(boolean ok,String reason) { if (!ok) throw new IllegalArgumentException(reason); }
    static JsonObject result(String state,String message,CompoundTag job) {
        var out = new JsonObject();
        out.addProperty("state",state); out.addProperty("message",message);
        for (String k : List.of("vehicle","controller")) {
            if (job != null && job.hasUUID(k)) out.addProperty(k,job.getUUID(k).toString());
            else out.add(k,JsonNull.INSTANCE);
        }
        return out;
    }

    /** Filter only automatic contacts. An actual jumper plugged in later remains authoritative. */
    public static void filterElectricContacts(ServerLevel level,Map<String,Set<String>> graph) {
        var blocked=Ledger.get(level).isolatedContacts;
        if (!blocked.isEmpty()) graph.forEach((body,peers)->{
            var isolated=blocked.get(body);
            if (isolated!=null) peers.removeAll(isolated);
        });
    }

    public static JsonObject apply(ServerLevel level,List<UUID> bodies,JsonObject spec) {
        if (level == null || !level.getServer().isSameThread()) return result("failed","放车需要服务端主线程",null);
        CompoundTag job = null;
        var ledger = Ledger.get(level);
        try {
            require(spec != null && bodies != null && !bodies.isEmpty(), "放车清单为空");
            String id = string(spec,"job","").strip();
            require(!id.isEmpty() && id.length() <= 256,"缺少有效作业号");
            require(bodies.stream().noneMatch(Objects::isNull) && new HashSet<>(bodies).size() == bodies.size(),"车体 UUID 缺失或重复");
            var rows = spec.getAsJsonArray("cars");
            require(rows != null && rows.size() == bodies.size(),"车位数量与实车映射不一致");
            PlacementLinks.validate(spec,bodies.size());
            var cab = spec.has("cab") ? spec.getAsJsonObject("cab") : new JsonObject();
            int lead = cab.has("lead") ? cab.get("lead").getAsInt() : 0;
            require(lead >= 0 && lead < bodies.size(),"本务车位越界");
            String mode = string(cab,"mode","standby");
            require(Set.of("standby","manual","auto").contains(mode),"未知驾驶模式 "+mode);
            String mapping = bodies.toString();
            if (ledger.jobs.contains(id)) {
                var existing = ledger.jobs.getCompound(id);
                require(mapping.equals(existing.getString("bodies")) && spec.equals(JsonParser.parseString(existing.getString("spec"))),
                        "作业号已绑定其他配置或车体");
                job = existing;
                if (!job.getBoolean("released")) ledger.watch(level,bodies);
                if (job.contains("state")) return result(job.getString("state"),job.getString("message"),job);
            } else {
                for (String other : ledger.jobs.getAllKeys()) {
                    var claim = ledger.jobs.getCompound(other);
                    for (UUID body : bodies) require(!claim.contains(body.toString()),"车体已属于其他放车作业");
                }
                job = new CompoundTag(); job.putString("bodies",mapping); job.putString("spec",spec.toString());
                job.putBoolean("perJoint",spec.has("links"));
                for (var body : bodies) job.putBoolean(body.toString(),true);
                job.putLong("start",level.getGameTime());
                ledger.jobs.put(id,job); ledger.setDirty();
                ledger.watch(level,bodies);
            }
            var barrier = ledger.barriers.computeIfAbsent(id,k -> new Object());
            for (var body : bodies) BlueprintReadiness.begin(barrier,body,BlueprintReadiness.Phase.PLACEMENT);
            long now = level.getGameTime();
            if (job.contains("last") && job.getLong("last") == now) return result("waiting",job.getString("message"),job);
            require(now-job.getLong("start") <= 240 || !job.contains("last"), "出库超时 · "+job.getString("message"));
            job.putLong("last",now); ledger.setDirty();
            var cars = new ArrayList<Car>();
            for (int i=0;i<bodies.size();i++) {
                UUID body = bodies.get(i);
                var row = rows.get(i).getAsJsonObject();
                String label = (i+1)+" 车 "+string(row,"name",string(row,"id",""));
                String pending = BlueprintReadiness.placementDependencies(body);
                if (!pending.isEmpty()) return waitFor(job,label+" · "+pending);
                var container = SubLevelContainer.getContainer(level);
                if (container == null || !(container.getSubLevel(body) instanceof ServerSubLevel live)
                        || live.getPlot().getLoadedChunks().isEmpty()) return waitFor(job,label+" · 等待车体加载");
                cars.add(new Car(live,label,flag(row,"reverse",false)));
            }
            var selected = PlacementCab.select(level,cars,lead,cab,mode);
            job.putUUID("vehicle",bodies.get(lead));
            if (selected != null) job.putUUID("controller",moduleId(selected));
            int phase = job.getInt("phase");
            if (phase == 0) {
                for (var car : cars) PlacementCab.secure(level,car,job);
                job.putInt("phase",1);
                return waitFor(job,"停车手柄已设置，等待各台撤主发");
            }
            if (phase == 1) {
                for (var car : cars) for (var desk : car.desks()) {
                    if (desk.isTransmitter()) return waitFor(job,car.label+" · 等待本务开关断开");
                }
                int index = job.getInt("nextPair");
                if (index+1 < cars.size()) {
                    var pair=PlacementLinks.connect(level,cars.get(index),cars.get(index+1),index,spec,job);
                    job.putInt("nextPair",index+1);
                    return waitFor(job,PlacementLinks.summary(pair));
                }
                PlacementLinks.exposed(cars, spec, job);
                ledger.indexContacts(job,true);
                PlacementCab.activate(level,cars,lead,selected,cab,job);
                job.putInt("phase",2);
                return waitFor(job,"已设置出库开关，等待实际接线和总控回读");
            }
            for (var pair : PlacementLinks.journal(job,"pairs")) PlacementLinks.verify(level,(CompoundTag)pair);
            String pending = PlacementCab.pending(cars,lead,selected,cab,job);
            if (pending != null) return waitFor(job,pending);
            String message = PlacementCab.feedback(level,cars,selected,cab,job);
            job.putString("state","ready"); job.putString("message",message); ledger.unlock(id);
            return result("ready",message,job);
        } catch (RuntimeException ex) {
            String reason = Objects.toString(ex.getMessage(),ex.getClass().getSimpleName());
            if (job != null) { job.putString("state","failed"); job.putString("message",reason); ledger.setDirty(); }
            return result("failed",reason,job);
        }
    }
    private static JsonObject waitFor(CompoundTag job,String why) {
        job.putString("message",why); return result("waiting",why,job);
    }

    public static void release(ServerLevel level,List<UUID> bodies,JsonObject spec) {
        require(level != null && level.getServer().isSameThread() && spec != null && bodies != null,"清理需要服务端主线程和原作业参数");
        String id = string(spec,"job","").strip();
        var ledger = Ledger.get(level);
        if (!ledger.jobs.contains(id)) {
            // The coordinator can abort after placing only part of the train, before apply.
            ledger.watch(level,bodies);
            return;
        }
        var job = ledger.jobs.getCompound(id);
        require(bodies.toString().equals(job.getString("bodies")) && spec.equals(JsonParser.parseString(job.getString("spec"))),
                "清理作业号与车位或配置不符");
        if (job.getBoolean("released")) return;
        ledger.watch(level,bodies);
        PlacementLinks.undo(level,job);
        PlacementCab.undo(level,bodies,job);
        ledger.indexContacts(job,false);
        ledger.unlock(id);
        // Remove ownership but keep a tombstone so an old request cannot re-initialize a replacement.
        var tombstone = new CompoundTag();
        tombstone.putString("bodies",job.getString("bodies")); tombstone.putString("spec",job.getString("spec"));
        tombstone.putBoolean("released",true);
        tombstone.putString("state","failed"); tombstone.putString("message","该放车作业已撤销");
        ledger.jobs.put(id,tombstone); ledger.setDirty();
    }
}
