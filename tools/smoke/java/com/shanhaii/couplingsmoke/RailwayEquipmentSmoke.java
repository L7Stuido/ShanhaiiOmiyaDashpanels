package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.operations.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class RailwayEquipmentSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void continuous_pressure_cable_and_hud(GameTestHelper h) throws Exception {
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);
        var panel=CouplingExtensionsSmoke.panel(body,0);
        var bc=CouplingSmoke.module(panel,ReverserModules.BC_BP_PRESSURE_METER.get(),"pressure",0);
        var mr=CouplingSmoke.module(panel,ReverserModules.MR_AUI_PRESSURE_METER.get(),"reservoir",3);
        var manager=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level);
        var sourceIds=java.util.List.of("bc","bp","mr","aux");
        var modules=java.util.List.of(bc,bc,mr,mr);
        var targets=java.util.List.of("BC","BP","MR","AUI");
        var sources=new java.util.ArrayList<net.minecraft.world.level.block.entity.BlockEntity>();
        try {
            for(int i=0;i<sourceIds.size();i++){
                var local=new BlockPos(4+i,0,0);var world=body.getPlot().getEmbeddedLevelAccessor();
                world.setBlock(local,BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:"+sourceIds.get(i)+"_output")).defaultBlockState(),3);
                var source=world.getBlockEntity(local);sources.add(source);
                var n=source.saveWithoutMetadata(level.registryAccess());n.putDouble("pressure",125.125+i*100);source.loadWithComponents(n,level.registryAccess());
                String sourceChannel=sourceIds.get(i).toUpperCase(java.util.Locale.ROOT),sink=modules.get(i).getName()+" - "+targets.get(i);
                var result=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,source.getBlockPos(),panel.getBlockPos(),Direction.UP,sourceChannel,sink);
                check(edn.lakeopossmc.drivebysable.cable.CableNetworkManager.hasConnection(level,source.getBlockPos(),panel.getBlockPos(),Direction.UP,sourceChannel,sink),"real Drive cable created: "+result);
            }
            com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork.tick(level,manager);
            for(int i=0;i<sources.size();i++){
                var row=com.shanhaii.omiyadashpanels.cab.CabTelemetry.sample("pressure",modules.get(i));
                var reading=row.readings().get(i%2);
                check(reading.available()&&reading.unit().equals("kPa")&&Math.abs(reading.value()-(125.125+i*100))<1e-8,"old default pressure gauge receives fractional physical units: "+targets.get(i));
            }
            var before=com.shanhaii.omiyadashpanels.cab.CabTelemetry.sample("pressure",bc);
            var source=sources.getFirst();var n=source.saveWithoutMetadata(level.registryAccess());n.putDouble("pressure",125.375);source.loadWithComponents(n,level.registryAccess());
            com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork.tick(level,manager);
            edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.applySinkSignal(level,panel.getBlockPos(),"pressure - BC",5);
            var after=com.shanhaii.omiyadashpanels.cab.CabTelemetry.sample("pressure",bc);
            check(after.readings().getFirst().value()==125.375&&after.appearance().first()>before.appearance().first(),"sub-redstone-step change updates both numeric value and needle without integer overwrite");
            var saved=new net.minecraft.nbt.CompoundTag();bc.saveData(saved,level.registryAccess());
            var copy=ReverserModules.BC_BP_PRESSURE_METER.get().create(0,0);copy.setParentBE(panel);copy.loadData(saved,level.registryAccess());
            check(com.shanhaii.omiyadashpanels.cab.CabTelemetry.sample("copy",copy).readings().getFirst().value()==125.375,"continuous pressure survives module NBT synchronization");
            var reading=new com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore.Reading(.125375,"MPa",.4,"BC");
            check(Math.abs(com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge.resolvedReading(bc,"BC",reading).value()-125.375)<1e-8,"automatic pressure accepts physical unit conversion");
            check(com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge.resolvedReading(bc,"BC",new com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore.Reading(5,"",15,"BC"))==null,"raw redstone is never presented as kPa");
        } finally {
            for(int i=0;i<sources.size();i++)edn.lakeopossmc.drivebysable.cable.CableNetworkManager.removeAllFromSourceChannel(level,sources.get(i).getBlockPos(),sourceIds.get(i).toUpperCase(java.util.Locale.ROOT));
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void real_pneumatic_and_mechanical_contracts(GameTestHelper h)throws Exception{
        var first=CouplingSmoke.body(h,2);var second=CouplingSmoke.body(h,4);
        for(var body:java.util.List.of(first,second)){
            var world=body.getPlot().getEmbeddedLevelAccessor();
            world.setBlock(new BlockPos(2,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:automatic_coupler")).defaultBlockState(),3);
            world.setBlock(new BlockPos(3,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:bp_connector")).defaultBlockState(),3);
            world.setBlock(new BlockPos(4,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:c_air_ci")).defaultBlockState(),3);
        }
        var a=CouplingSmoke.module(CouplingExtensionsSmoke.panel(first,0),ReverserModules.COUPLING_SOCKET.get(),"end-a",0);
        var b=CouplingSmoke.module(CouplingExtensionsSmoke.panel(second,0),ReverserModules.COUPLING_SOCKET.get(),"end-b",0);
        for(var s:java.util.List.of(a,b)){s.endConfig(0).enabled.set(true);s.endConfig(0).coupler.set(new Vec3(2,0,0));s.endConfig(0).bp.set(new Vec3(3,0,0));s.endConfig(0).air.set(new Vec3(4,0,0));}
        var x=VehicleEnds.resolve(h.getLevel(),a.socketId());var y=VehicleEnds.resolve(h.getLevel(),b.socketId());
        check(x!=null&&y!=null&&x.equipment(x.config().bp)!=null,"actual RailBrakes endpoint resolved across Sable plot");
        PneumaticAutomation.valve(x,false);PneumaticAutomation.valve(y,false);
        PneumaticAutomation.connect(x,y);check(PneumaticAutomation.paired(x,y),"server API creates reciprocal cross-body pneumatic link");
        PneumaticAutomation.connect(x,y);check(PneumaticAutomation.paired(x,y),"replaying connect is idempotent");
        check(PneumaticAutomation.valve(x,true)&&PneumaticAutomation.valve(y,true),"server API opens both real cocks");
        try{PneumaticAutomation.disconnect(x,y);throw new AssertionError("opened cocks allowed hose removal");}catch(IllegalStateException expected){}
        PneumaticAutomation.valve(x,false);
        try{PneumaticAutomation.disconnect(x,y);throw new AssertionError("second open cock allowed partial hose removal");}catch(IllegalStateException expected){}
        check(PneumaticAutomation.paired(x,y),"rejected disconnect with only the second cock open is atomic");
        PneumaticAutomation.valve(x,false);PneumaticAutomation.valve(y,false);PneumaticAutomation.disconnect(x,y);
        check(!PneumaticAutomation.paired(x,y)&&!PneumaticAutomation.occupied(x,y),"disconnect clears both directions without editing pressure");
        var cx=(AutomaticCouplerBlockEntity)x.equipment(x.config().coupler);var cy=(AutomaticCouplerBlockEntity)y.equipment(y.config().coupler);
        check(cx!=null&&cy!=null,"actual SimuRail couplers present");cx.setCouplerPartner(cy.getBlockPos());
        var mechanical=MechanicalCoupling.get();check(mechanical!=null&&mechanical.paired(x,y),"official SimuRail partner identities recognized");
        check(!mechanical.secured(x,y),"partner identity alone cannot report secured mechanical constraint");
        mechanical.detach(x,y);check(!mechanical.paired(x,y)&&((CouplerInhibit)cx).sorr$inhibited()&&!cx.canCouplerConnect(),"mechanical detach inhibits immediate recoupling");
        var saved=cx.saveWithoutMetadata(h.getLevel().registryAccess());((CouplerInhibit)cx).sorr$inhibit(false);cx.loadWithComponents(saved,h.getLevel().registryAccess());
        check(((CouplerInhibit)cx).sorr$inhibited(),"uncoupling latch survives world reload");mechanical.prepare(x,y);check(!((CouplerInhibit)cx).sorr$inhibited(),"next explicit attach clears latch");
        var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel());
        container.removeSubLevel(first,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);container.removeSubLevel(second,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);h.succeed();
    }
}
