package com.shanhaii.couplingsmoke;

import com.crystaelix.simurail.addon.AutomaticCouplerOffset;
import com.crystaelix.simurail.addon.CouplerEquipment;
import com.crystaelix.simurail.content.SimurailCouplers;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.operations.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("cab_scope_smoke") @PrefixGameTestTemplate(false)
public class ElectricCouplerSmoke {
    private static final CouplerEquipment ELECTRIC=new CouplerEquipment("","",0,0,0,true);
    record Car(ServerSubLevel body,AutomaticCouplerBlockEntity hook,VehicleEnds.End end,CabScopeSmoke.End cab) {}
    private static Car car(GameTestHelper h,int x,Direction facing){
        var body=CouplingSmoke.body(h,x);
        var level=body.getPlot().getEmbeddedLevelAccessor();
        // Support each device and keep it on the same Sable body across physics ticks.
        for(int support=0;support<=5;support++)
            level.setBlock(new BlockPos(support,-1,0),net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState(),3);
        var local=new BlockPos(4,0,0);
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:automatic_coupler"));
        level.setBlock(local,block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,facing),3);
        var hook=(AutomaticCouplerBlockEntity)level.getBlockEntity(local);
        hook.setCouplerType(SimurailCouplers.KNUCKLE);
        ((AutomaticCouplerOffset)hook).simurail$equipment(ELECTRIC);
        var cab=CabScopeSmoke.end(h.getLevel(),body,0,Direction.NORTH);
        var panel=cab.panel();
        var socket=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"end",10);
        level.setBlock(new BlockPos(5,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:bp_connector")).defaultBlockState(),3);
        socket.endConfig(0).bp.set(new Vec3(5,0,0));
        socket.endConfig(0).enabled.set(true);socket.endConfig(0).coupler.set(new Vec3(4,0,0));
        return new Car(body,hook,VehicleEnds.resolve(h.getLevel(),socket.socketId()),cab);
    }
    private static int size(ServerLevel level,Car car){
        TrainControlNetwork.tick(level);return TrainControlNetwork.view(level,car.cab.controller()).vehicles();
    }
    @GameTest(template="empty",timeoutTicks=160,batch="electric_couplers")
    public static void contact_and_parallel_cable(GameTestHelper h){
        var level=h.getLevel();
        var a=car(h,2,Direction.EAST);var b=car(h,3,Direction.WEST);
        var mechanical=MechanicalCoupling.get();
        var first=(AutomaticCouplerOffset)a.hook;var second=(AutomaticCouplerOffset)b.hook;
        check(mechanical.bothElectric(a.end,b.end)&&!mechanical.conducting(a.end,b.end),"equipped but not paired");
        mechanical.prepare(a.end,b.end);
        check(first.simurail$tongueOpen()&&second.simurail$tongueOpen(),"both free knuckles open before automatic approach");
        a.hook.setCouplerPartner(b.hook.getBlockPos());
        check(mechanical.paired(a.end,b.end)&&!mechanical.conducting(a.end,b.end),"partner alone cannot carry signals");
        h.startSequence().thenWaitUntil(()->h.assertTrue(mechanical.conducting(a.end,b.end)&&size(level,a)==2,"waiting for a physical joint and live electrical graph"))
                .thenExecute(()->{
            mechanical.prepare(a.end,b.end);
            check(!first.simurail$tongueOpen()&&!second.simurail$tongueOpen(),"coupled jaws stay latched");
            check(a.end.port().linkedEndpoint()==null&&b.end.port().linkedEndpoint()==null,"contact creates no cable or socket state");
            CabScopeSmoke.mode(level,h.absolutePos(new BlockPos(1,2,4)),a.cab.controller(),15);
            CouplingControls.command(a.cab.reverser(),1);
            TrainControlNetwork.tick(level);
            CouplingControls.command(a.cab.power(),3);TrainControlNetwork.tick(level);
            check(b.cab.controller().status()==TrainControlModule.RECEIVING && b.cab.power().getPosition()==3,"traction copied across electric-only coupling");
            var isolate=h.absolutePos(new BlockPos(1,2,5));
            CabScopeSmoke.channel(level,isolate,b.cab.controller(),"isolate",15);TrainControlNetwork.tick(level);
            check(b.cab.controller().status()==TrainControlModule.ISOLATED,"electric receiver can isolate");
            CabScopeSmoke.channel(level,isolate,b.cab.controller(),"isolate",0);TrainControlNetwork.tick(level);
            var step=new RailwayOperations.Step(RailwayOperations.Action.ATTACH,"fixture",0,0,"","",null,null,null,
                    .5,0,0,10,a.end.id(),b.end.id());
            var route=new RailwayOperations.Route(java.util.UUID.randomUUID(),"test",1,java.util.List.of(step),true);
            var run=new RailwayOperations.Run(java.util.UUID.randomUUID(),java.util.UUID.randomUUID(),"T",route,0);
            run.vehicle=a.end.body();run.operationStage="MU_CONNECT";
            var response=AutomaticCoupling.tick(level,RailwayOperations.get(level.getServer()),run,step);
            check(run.operationStage.equals("HOSE_CONNECT") && response.reason().contains("BP") && a.end.port().linkedEndpoint()==null,
                    "electric shunting skips cable inventory and still requires a BP hose: "+run.operationStage+" / "+response.reason());
            var saved=b.hook.saveWithoutMetadata(level.registryAccess());
            second.simurail$equipment(CouplerEquipment.DEFAULT);
            check(!mechanical.bothElectric(a.end,b.end)&&!mechanical.conducting(a.end,b.end)&&size(level,a)==1,"one mechanical endpoint removes contact");
            run.operationStage="MU_CONNECT";
            response=AutomaticCoupling.tick(level,RailwayOperations.get(level.getServer()),run,step);
            check(run.operationStage.equals("MU_CONNECT") && response.reason().contains("缺少重联线"),"mixed ends require an actual cable");
            b.hook.loadWithComponents(saved,level.registryAccess());
            check(mechanical.bothElectric(a.end,b.end),"contact configuration restored from saved coupler");
            a.end.port().module().openAutomatically();b.end.port().module().openAutomatically();
            check(CouplingNetworkSavedData.connect(level,a.end.port().reference(),b.end.port().reference()),"explicit cable connected");
        }).thenWaitUntil(()->h.assertTrue(mechanical.conducting(a.end,b.end),"restored joint conducts")).thenExecute(()->{
            check(size(level,a)==2,"contact and cable count two cars once");
            CouplingNetworkSavedData.disconnect(level,a.end.port().reference());
            check(size(level,a)==2,"unplugging cable preserves electric coupler");
            check(CouplingNetworkSavedData.connect(level,a.end.port().reference(),b.end.port().reference()),"parallel cable reinstalled");
            mechanical.detach(a.end,b.end);
            check(!mechanical.conducting(a.end,b.end)&&size(level,a)==2,"uncoupling preserves independent parallel cable");
            CouplingNetworkSavedData.disconnect(level,a.end.port().reference());
            check(size(level,a)==1,"last path removed");
            mechanical.prepare(a.end,b.end);
            a.hook.setCouplerPartner(b.hook.getBlockPos());
        }).thenWaitUntil(()->h.assertTrue(mechanical.conducting(a.end,b.end)&&size(level,a)==2,"reconnected before endpoint removal")).thenExecute(()->{
            b.hook.setRemoved();
            check(!mechanical.conducting(a.end,b.end)&&size(level,a)==1,"removed endpoint cannot leave a phantom electrical link");
            var container=SubLevelContainer.getContainer(level);
            for(var car:new Car[]{a,b}){
                com.shanhaii.omiyadashpanels.cab.CabBindings.get(level).remove(car.cab.cab().seat);
                container.removeSubLevel(car.body,SubLevelRemovalReason.REMOVED);
            }
            System.out.println("CAB_ELECTRIC_COUPLER_VERIFIED");
        }).thenSucceed();
    }
}
