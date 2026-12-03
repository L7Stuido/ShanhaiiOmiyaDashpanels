package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.compat.photomancy.PanelBlueprintCompat;
import dev.rew1nd.sableschematicapi.blueprint.*;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.*;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class PhotomancySmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void all_simulation_modes_blueprint_generations(GameTestHelper h){
        var source=CouplingSmoke.body(h,2);var controller=CouplingSmoke.module(panel(source,0),ReverserModules.TRAIN_CONTROL.get(),"mode-test",0);
        var all=new ArrayList<dev.ryanhcode.sable.sublevel.ServerSubLevel>();all.add(source);
        var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel());
        try{
            var origin=new Vec3(source.logicalPose().position().x(),source.logicalPose().position().y(),source.logicalPose().position().z());
            int offset=0;
            for(var mode:com.shanhaii.dashpanels.reverser.traction.TractionSettings.Mode.values()){
                controller.traction(controller.traction().withMode(mode));
                var current=source;
                for(int generation=0;generation<2;generation++){
                    var blueprint=SableBlueprint.load(SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(current.getUniqueId())).save());
                    var result=SableBlueprintPlacer.place(h.getLevel(),blueprint,origin.add(0,0,10+(offset++)*10));
                    current=(dev.ryanhcode.sable.sublevel.ServerSubLevel)container.getSubLevel(result.subLevelUuidMap().values().iterator().next());all.add(current);
                    final var copyBody=current;
                    var copied=CouplingPanels.loaded(h.getLevel()).stream().flatMap(p->p.getModules().values().stream())
                            .filter(m->m instanceof TrainControlModule&&CouplingPanels.body(m)==copyBody).map(m->(TrainControlModule)m).findFirst().orElseThrow();
                    check(copied.traction().equals(controller.traction()),"actual Photomancy mode "+mode+" generation "+generation);
                }
            }
        }finally{for(var body:all)container.removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void photomancy_export_and_two_copies(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("sable_schematic_api")) { helper.succeed(); return; }
        runRoundTrip(helper);
    }
    private static void runRoundTrip(GameTestHelper helper) {
        var level = helper.getLevel(); var aBody = CouplingSmoke.body(helper, 2); var bBody = CouplingSmoke.body(helper, 5);
        var aPanel = panel(aBody, 0); var bPanel = panel(bBody, 0);
        var dual = CouplingSmoke.module(aPanel, ReverserModules.DUAL_COUPLING_SOCKET.get(), "jumper", 0);
        dual.tick(level, dual.getParentPos(), aPanel.getBlockState());
        var b = CouplingSmoke.module(bPanel, ReverserModules.COUPLING_SOCKET.get(), "remote", 0);
        CouplingNetworkSavedData.disconnect(level, dual.port(0).reference());
        check(CouplingNetworkSavedData.connect(level, dual.port(1).reference(), b.port(0).reference()), "source cross-body link created");
        dual.offsetConfig().set(new Vec3(.125, .0625, 0)); dual.rotationConfig().set(new Vec3(0, 15, 0));
        ((SocketColorValue) dual.getConfig().getValues().stream().filter(v -> v instanceof SocketColorValue).findFirst().orElseThrow()).set(15);
        ((ModuleConfigValue.Vec3Value) dual.getConfig().getValues().stream().filter(v -> v.getId().equals("socket_b_offset")).findFirst().orElseThrow()).set(new Vec3(.5, .1, .2));
        var panelTransform=new PanelTransform(new Vec3(.25,-.125,.5),new Vec3(15,30,-5),new Vec3(.3,.4,.5));
        ((PanelTransformAccess)aPanel).panelTransform(panelTransform);
        dual.endConfig(0).enabled.set(true);
        for(var value:List.of(dual.endConfig(0).coupler,dual.endConfig(0).bp,dual.endConfig(0).air,dual.endConfig(0).supplies))value.set(new Vec3(1,0,0));
        CompoundTag sourceConfig = new CompoundTag(); dual.saveData(sourceConfig, level.registryAccess());
        var gauge = CouplingSmoke.module(panel(aBody, 1), ReverserModules.SPEEDMETER.get(), "speed", 0);
        gauge.offsetConfig().set(new Vec3(.3, .1, .2));
        var recorder=CouplingSmoke.module(gauge.parentBlockEntity,ReverserModules.TRAIN_CONTROL.get(),"recorder",10);
        var mappings=new ArrayList<>(com.shanhaii.dashpanels.reverser.traction.ControllerInputMapping.defaults());
        mappings.set(0,new com.shanhaii.dashpanels.reverser.traction.ControllerInputMapping("switch","custom","custom_mu",-1e10,1e14));
        recorder.vehicleParameters(new TrainControlModule.VehicleParameters("T970","Blueprint Express","driver","blue","power","brake","reverse","ats",99999,100,"recorder",mappings));
        recorder.traction(new com.shanhaii.dashpanels.reverser.traction.TractionSettings(true,90000,5000,6000,900,50,2,2));
        ((com.shanhaii.omiyadashpanels.controls.ModuleBindings)(Object)recorder).controls$bindings().get("open_gui").set(71);
        var power=CouplingSmoke.module(gauge.parentBlockEntity,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",16);
        var electric=CouplingSmoke.module(gauge.parentBlockEntity,ReverserModules.ELECTRIC_CONTROLLER.get(),"electric",20);
        CouplingControls.command(power,4);CouplingControls.command(electric,5);
        var recordingTag=new CompoundTag();recorder.saveData(recordingTag,level.registryAccess());
        recordingTag.putBoolean("record_requested",true);recordingTag.putString("record_status","original recording");recorder.loadData(recordingTag,level.registryAccess());
        var seatLocal = new net.minecraft.core.BlockPos(2, 0, 0);
        aBody.getPlot().getEmbeddedLevelAccessor().setBlock(seatLocal, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:white_seat")).defaultBlockState(), 3);
        var seatPos = aPanel.getBlockPos().offset(2, 0, 0);
        var bindings = com.shanhaii.omiyadashpanels.cab.CabBindings.get(level);
        bindings.remove(seatPos);
        check(bindings.bind(level, seatPos, gauge.getParentPos()), "blueprint cab source bound");
        var sourceCab = bindings.at(seatPos);
        sourceCab.forward=net.minecraft.core.Direction.WEST;
        var sourceWidget = new com.shanhaii.omiyadashpanels.cab.CabBindings.Widget(-.28, -.19, 1.3, true, 3, "pressure", 8, .6, 2, "{value} {unit}");
        sourceCab.layout.put("system/parking", sourceWidget);
        sourceCab.layout.put(sourceCab.panels.getFirst().id() + "/" + ((ModuleIdentity)gauge).moduleId(), sourceWidget);
        UUID driver=UUID.randomUUID();String liveKey=sourceCab.panels.getFirst().id()+"/"+((ModuleIdentity)gauge).moduleId();
        String ghost=sourceCab.panels.getFirst().id()+"/"+UUID.randomUUID();
        sourceCab.layout.put(ghost,sourceWidget);
        var personalWidget=sourceWidget.position(.45,.35).scaled(.8).visibility(false);
        sourceCab.personalLayouts.put(driver,new LinkedHashMap<>(Map.of(liveKey,personalWidget,ghost,sourceWidget)));
        sourceCab.dismissedWidgets.put(driver,new HashSet<>(Set.of(ghost)));
        Vec3 origin = new Vec3(aBody.logicalPose().position().x(), aBody.logicalPose().position().y(), aBody.logicalPose().position().z());
        var captured = SableBlueprintExporter.exportSelected(level, origin, List.of(aBody.getUniqueId(), bBody.getUniqueId()));
        var blueprint = SableBlueprint.load(captured.save()); // Real blueprint NBT encode/decode.
        check(blueprint.subLevels().size() == 2, "real exporter captured both bodies");
        check(blueprint.globalExtraData().getCompound(PanelBlueprintCompat.ID.toString()).getList("cables", 10).size() == 1, "sidecar has one internal cable");
        var partial = SableBlueprintExporter.exportSelected(level, origin, List.of(aBody.getUniqueId()));
        var partialData = partial.globalExtraData().getCompound(PanelBlueprintCompat.ID.toString());
        check(partialData.getList("cables", 10).isEmpty() && partialData.getInt("external_skipped") == 1, "partial capture never links a copy to the original remote car");
        Set<UUID> allSocketIds = new HashSet<>(List.of(dual.socketId(0), dual.socketId(1), b.socketId()));
        Set<UUID> copiedBodies = new HashSet<>();
        SableBlueprint secondGeneration=null;
        for (int copy = 0; copy < 3; copy++) {
            var result = SableBlueprintPlacer.place(level, copy==2?secondGeneration:blueprint, origin.add(0, 0, 10 + copy * 10));
            check(result.placedSubLevels() == 2, "real placer recreated two bodies");
            copiedBodies.addAll(result.subLevelUuidMap().values());
            var modules = CouplingPanels.loaded(level).stream().flatMap(p -> p.getModules().values().stream())
                    .filter(m -> CouplingPanels.body(m) != null && result.subLevelUuidMap().containsValue(CouplingPanels.body(m).getUniqueId())).toList();
            var copyDual = (CouplingSocketModule) modules.stream().filter(DualCouplingSocketModule.class::isInstance).findFirst().orElseThrow();
            var copyRemote = (CouplingSocketModule) modules.stream().filter(m -> m instanceof CouplingSocketModule && !(m instanceof DualCouplingSocketModule)).findFirst().orElseThrow();
            check(allSocketIds.add(copyDual.socketId(0)) && allSocketIds.add(copyDual.socketId(1)) && allSocketIds.add(copyRemote.socketId()), "each placement gets new identities");
            check(copyDual.linkedEndpoint(0) == null && copyDual.linkedEndpoint(1).sameSocket(copyRemote.port(0).reference()), "only captured connection restored; parked cable not resurrected");
            check(copyRemote.linkedEndpoint().sameSocket(copyDual.port(1).reference()), "restored connection is reciprocal");
            CompoundTag actual = new CompoundTag(); copyDual.saveData(actual, level.registryAccess());
            check(actual.getCompound("config").equals(sourceConfig.getCompound("config")), "all wrench configuration retained exactly");
            var copyGauge = (SpeedometerModule) modules.stream().filter(m -> m.getName().equals("speed")).findFirst().orElseThrow();
            check(((PanelTransformAccess)copyDual.parentBlockEntity).panelTransform().equals(panelTransform), "whole panel transform retained");
            check(copyDual.endConfig(0).enabled.get() && copyDual.endConfig(0).air.get().equals(new Vec3(1,0,0)), "equipment references remap to copied physical body");
            check(!((ModuleIdentity)copyGauge).moduleId().equals(((ModuleIdentity)gauge).moduleId()), "module identity rekeyed");
            var copyRecorder=(TrainControlModule)modules.stream().filter(TrainControlModule.class::isInstance).findFirst().orElseThrow();
            check(!((ModuleIdentity)(Object)copyRecorder).moduleId().equals(((ModuleIdentity)(Object)recorder).moduleId()),"blueprint recording controller has independent identity");
            var copiedRecordingTag=new CompoundTag();copyRecorder.saveData(copiedRecordingTag,level.registryAccess());
            check(!copyRecorder.recordingRequested()&&copiedRecordingTag.getString("record_status").isEmpty(),"blueprint cannot copy live recording state");
            check(copyRecorder.vehicleParameters().equals(recorder.vehicleParameters())&&copyRecorder.traction().equals(recorder.traction()),"all new vehicle/automation/sound settings survive actual blueprint placement");
            check(((com.shanhaii.omiyadashpanels.telemetry.InstrumentMappings)(Object)copyRecorder).mappings$channels().get("switch").maximum()==1e14,"custom unlimited mapping is active after placement");
            var reloaded=ReverserModules.TRAIN_CONTROL.get().create(0,0);reloaded.setParentBE(copyRecorder.parentBlockEntity);reloaded.loadData(copiedRecordingTag,level.registryAccess());
            check(reloaded.vehicleParameters().equals(copyRecorder.vehicleParameters())&&reloaded.traction().equals(copyRecorder.traction()),"placed controller survives native NBT reload");
            check(((com.shanhaii.omiyadashpanels.controls.ModuleBindings)(Object)copyRecorder).controls$bindings().get("open_gui").get()==71,"blueprint preserves GUI binding");
            check(((MNotchControllerModule)modules.stream().filter(m->m.getName().equals("power")).findFirst().orElseThrow()).getPosition()==4,"five-notch M throttle survives blueprint without rescaling");
            check(((ElectricControllerModule)modules.stream().filter(m->m.getName().equals("electric")).findFirst().orElseThrow()).getPosition()==5,"five-notch electric controller survives blueprint without rescaling");
            check(copyGauge.offsetConfig().get().equals(gauge.offsetConfig().get()), "non-socket instrument configuration preserved");
            var copyCab = bindings.all().stream().filter(c -> c.panels.stream().anyMatch(p -> p.pos().equals(copyGauge.getParentPos()))).findFirst().orElseThrow();
            check(!copyCab.id.equals(sourceCab.id) && !copyCab.panels.getFirst().id().equals(sourceCab.panels.getFirst().id()), "blueprint cab and HUD identities rekeyed");
            check(copyCab.forward==sourceCab.forward,"calibrated local cab direction survives blueprint");
            check(sourceWidget.equals(copyCab.layout.get(copyCab.panels.getFirst().id() + "/" + ((ModuleIdentity)copyGauge).moduleId())), "shared HUD position, scale and hidden state remapped to copied instruments");
            check(sourceWidget.equals(copyCab.layout.get("system/parking")), "independent navigation widget retained");
            String copiedKey=copyCab.panels.getFirst().id()+"/"+((ModuleIdentity)copyGauge).moduleId();
            check(copyCab.layout.size()==2&&copyCab.layoutFor(driver).size()==2,"blueprints discard orphan HUD references instead of manufacturing dangling identities");
            check(personalWidget.equals(copyCab.layoutFor(driver).get(copiedKey)),"personal HUD layout rekeys live instruments for the same player");
            var reloadBindings=com.shanhaii.omiyadashpanels.cab.CabBindings.load(bindings.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            check(reloadBindings.at(copyCab.seat).layoutFor(driver).equals(copyCab.layoutFor(driver)),"copied personal layout survives saved-data reload");
            check(com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(copyRecorder)==copyCab,"copied total controller discovers copied cab rather than source");
            check(com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.handles(copyRecorder).stream().anyMatch(handle->handle.name().equals("power")&&handle.positionValue()==4),"copied controller discovers copied throttle notch");
            check(com.shanhaii.omiyadashpanels.cab.CabBindings.isSeat(level, copyCab.seat), "cab resolves copied seat");
            if(copy==0)secondGeneration=SableBlueprint.load(SableBlueprintExporter.exportSelected(level,origin.add(0,0,10),List.copyOf(result.subLevelUuidMap().values())).save());
            CouplingNetworkSavedData.disconnect(level, copyDual.port(1).reference());
        }
        check(dual.linkedEndpoint(1).sameSocket(b.port(0).reference()), "copying and disconnecting copies leave original wiring intact");
        check(sourceCab.layout.containsKey(ghost)&&personalWidget.equals(sourceCab.layoutFor(driver).get(liveKey)),"blueprint cleanup never mutates source layout");
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        for (var cab : bindings.all()) if (copiedBodies.contains(cab.body) || aBody.getUniqueId().equals(cab.body)) bindings.remove(cab.seat);
        for (UUID id : copiedBodies) container.removeSubLevel(container.getSubLevel(id), dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        CouplingNetworkSavedData.disconnect(level, dual.port(1).reference());
        container.removeSubLevel(aBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        container.removeSubLevel(bBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }
}
