package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import dev.rew1nd.sableschematicapi.blueprint.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class DbsBlueprintSmoke {
    @GameTest(template="empty",timeoutTicks=180,batch="dbs_blueprint")
    public static void brake_cable_blueprint_roundtrip(GameTestHelper h){
        var source=CouplingSmoke.body(h,2);
        var bodies=new ArrayList<ServerSubLevel>(List.of(source));
        RailBrakesIntegrationSmoke.retain(source);
        for(int x=0;x<=7;x++)source.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(x,-1,0),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        var panel=CouplingExtensionsSmoke.panel(source,0);
        var brake=CouplingSmoke.module(panel,ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",0);
        CouplingSmoke.module(panel,ReverserModules.BC_BP_PRESSURE_METER.get(),"gauge",5);
        var air=(AirBrakeBlockEntity)RailBrakesIntegrationSmoke.put(source,4,"railbrakes:l_auto_mv");
        RailBrakesIntegrationSmoke.put(source,6,"railbrakes:l_air_sg");
        source.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(7,0,0),net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState(),3);
        air.applyBaseState(850,500,0,500);
        CouplingControls.command(brake,8);
        var level=h.getLevel();
        // Names and a real block-face sink, as used by a player's stripped cables.
        check(CableNetworkManager.createConnection(level,panel.getBlockPos(),air.getBlockPos(),Direction.UP,"brake","").isSuccess(),"source brake cable");
        check(CableNetworkManager.createConnection(level,air.getBlockPos(),panel.getBlockPos(),Direction.UP,"BC","gauge - BC").isSuccess(),"source gauge cable");
        var origin=new Vec3(source.logicalPose().position().x(),source.logicalPose().position().y(),source.logicalPose().position().z());
        var blueprint=SableBlueprint.load(SableBlueprintExporter.exportSelected(level,origin,List.of(source.getUniqueId())).save());
        check(blueprint.globalExtraData().getCompound("sable_schematic_api:drivebysable/cables").getList("connections",Tag.TAG_COMPOUND).size()==2,"DBS exporter retains both directions");
        var placed=SableBlueprintPlacer.place(level,blueprint,origin.add(0,0,20));
        var copy=(ServerSubLevel)SubLevelContainer.getContainer(level).getSubLevel(placed.subLevelUuidMap().get(source.getUniqueId()));
        bodies.add(copy);RailBrakesIntegrationSmoke.retain(copy);
        // Deterministically exercise the reported state: native restoration left no cables.
        for(var be:RailBrakesIntegrationSmoke.entities(copy))if(be instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity p&&p.getModule("brake")!=null)
            for(var target:RailBrakesIntegrationSmoke.entities(copy))if(target instanceof AirBrakeBlockEntity){
                CableNetworkManager.get(level).removeConnectionInternal(level,p.getBlockPos(),target.getBlockPos(),Direction.UP,"brake","");
                CableNetworkManager.get(level).removeConnectionInternal(level,target.getBlockPos(),p.getBlockPos(),Direction.UP,"BC","gauge - BC");
            }
        h.runAfterDelay(6,()->{
            try{
                var copyPanel=RailBrakesIntegrationSmoke.entities(copy).stream().filter(moth.boxxed.panels.api.panel.AbstractPanelBlockEntity.class::isInstance).map(moth.boxxed.panels.api.panel.AbstractPanelBlockEntity.class::cast).filter(p->p.getModule("brake")!=null).findFirst().orElseThrow();
                var copyAir=RailBrakesIntegrationSmoke.entities(copy).stream().filter(AirBrakeBlockEntity.class::isInstance).map(AirBrakeBlockEntity.class::cast).findFirst().orElseThrow();
                check(CableNetworkManager.hasConnection(level,copyPanel.getBlockPos(),copyAir.getBlockPos(),Direction.UP,"brake",""),"placed brake command cable survives commit");
                check(CableNetworkManager.hasConnection(level,copyAir.getBlockPos(),copyPanel.getBlockPos(),Direction.UP,"BC","gauge - BC"),"placed pressure cable survives commit");
                check(cn.wanggong.railbrakes.compat.BlueprintReadiness.pending(copy.getUniqueId()).isEmpty(),"DBS restoration barrier released");
                copyAir.applyBaseState(850,500,0,500);
                // Reproduce a committed blueprint whose native ticker/onLoad registrations
                // were lost. Merely restoring cable records must not count as a working brake.
                try{
                    var remove=net.minecraft.world.level.chunk.LevelChunk.class.getDeclaredMethod("removeBlockEntityTicker",BlockPos.class);remove.setAccessible(true);
                    for(var holder:copy.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()){
                        if(be instanceof AirBrakeBlockEntity a)cn.wanggong.railbrakes.AirBrakeNetwork.unregister(a);
                        if(be instanceof cn.wanggong.railbrakes.blockentity.AirControlBlockEntity c)cn.wanggong.railbrakes.AirControlNetwork.unregister(c);
                        if(be instanceof cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity||be instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity)remove.invoke(holder.getChunk(),be.getBlockPos());
                    }
                }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
                CouplingControls.command(copyPanel.getModule("brake"),0);
                h.runAfterDelay(10,()->{
                    try{
                        check(copyAir.autoSignal()==15,"copied handle reaches actual automatic brake input: "+copyAir.autoSignal());
                        check(copyAir.getBcPressure()>0&&copyAir.getBpPressure()<500,"actual pressure response after operating copied handle: BP="+copyAir.getBpPressure()+" BC="+copyAir.getBcPressure()+" role="+cn.wanggong.railbrakes.AirBrakeNetwork.roleSignal(copyAir));
                        check(copyAir.getUpdateTag(level.registryAccess()).getCompound("railbrakes:live_inputs").getInt("auto")==15,"client snapshot carries actual DBS brake input");
                        check(!copyAir.saveWithoutMetadata(level.registryAccess()).contains("railbrakes:live_inputs"),"runtime commands never saved into a blueprint");
                        com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork.tick(level,CableNetworkManager.get(level));
                        var reading=((com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore)copyPanel.getModule("gauge")).readings$values().get("BC");
                        check(reading!=null&&Math.abs(reading.value()-copyAir.getBcPressure())<.000001,"copied gauge receives continuous BC");
                        check(air.autoSignal()==0,"copy handle cannot command original host");
                        System.out.println("DBS_BRAKE_RESPONSE BP="+copyAir.getBpPressure()+" BC="+copyAir.getBcPressure()+" gauge="+reading.value());
                        var saved=SableBlueprint.load(SableBlueprintExporter.exportSelected(level,origin.add(0,0,20),List.of(copy.getUniqueId())).save());
                        check(saved.globalExtraData().getCompound("sable_schematic_api:drivebysable/cables").getList("connections",Tag.TAG_COMPOUND).size()==2,"recovered links survive re-export");
                        var next=SableBlueprintPlacer.place(level,saved,origin.add(0,0,40));
                        var second=(ServerSubLevel)SubLevelContainer.getContainer(level).getSubLevel(next.subLevelUuidMap().get(copy.getUniqueId()));
                        bodies.add(second);RailBrakesIntegrationSmoke.retain(second);
                        h.runAfterDelay(6,()->{
                            try{
                                var p=RailBrakesIntegrationSmoke.entities(second).stream().filter(moth.boxxed.panels.api.panel.AbstractPanelBlockEntity.class::isInstance).map(moth.boxxed.panels.api.panel.AbstractPanelBlockEntity.class::cast).filter(v->v.getModule("brake")!=null).findFirst().orElseThrow();
                                var a=RailBrakesIntegrationSmoke.entities(second).stream().filter(AirBrakeBlockEntity.class::isInstance).map(AirBrakeBlockEntity.class::cast).findFirst().orElseThrow();
                                check(CableNetworkManager.hasConnection(level,p.getBlockPos(),a.getBlockPos(),Direction.UP,"brake","")&&CableNetworkManager.hasConnection(level,a.getBlockPos(),p.getBlockPos(),Direction.UP,"BC","gauge - BC"),"both DBS links survive second generation");
                                check(!CableNetworkManager.hasConnection(level,p.getBlockPos(),copyAir.getBlockPos(),Direction.UP,"brake",""),"second generation never points to previous body");
                                // A later intentional disconnection must stay disconnected after recovery completes.
                                CableNetworkManager.get(level).removeConnectionInternal(level,p.getBlockPos(),a.getBlockPos(),Direction.UP,"brake","");
                                h.runAfterDelay(5,()->{
                                    try{check(!CableNetworkManager.hasConnection(level,p.getBlockPos(),a.getBlockPos(),Direction.UP,"brake",""),"completed recovery cannot resurrect manually deleted cables");}
                                    catch(AssertionError ex){h.fail(ex.getMessage());return;}finally{RailBrakesIntegrationSmoke.remove(h,bodies);}
                                    h.succeed();
                                });
                            }catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
                        });
                    }catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
                });
                System.out.println("DBS_BLUEPRINT live source state="+level.getBlockState(copyPanel.getBlockPos())+" air="+level.getBlockState(copyAir.getBlockPos()));
            }catch(AssertionError ex){RailBrakesIntegrationSmoke.remove(h,bodies);h.fail(ex.getMessage());}
        });
    }
}
