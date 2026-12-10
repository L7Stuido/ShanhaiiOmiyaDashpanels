package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.lang.reflect.Method;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("drive_validation_smoke")
@PrefixGameTestTemplate(false)
public final class DriveValidationSmoke {
    @GameTest(template = "empty", timeoutTicks = 750)
    public static void full_consist_charge_finishes_and_stays_quiet(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var north = BlockStateProperties.HORIZONTAL_FACING;
        var carBlock = ModBlocks.C_AIR_CI.get().defaultBlockState().setValue(north, Direction.NORTH);
        level.setBlockAndUpdate(pos, ModBlocks.L_AUTO_MV.get().defaultBlockState().setValue(north, Direction.NORTH));
        level.setBlockAndUpdate(pos.south(), carBlock);
        level.setBlockAndUpdate(pos.south(2), carBlock);
        level.setBlockAndUpdate(pos.west(2), carBlock);
        level.setBlockAndUpdate(pos.east(2), ModBlocks.L_AIR_SG.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(2).above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        var head = (AirBrakeBlockEntity) level.getBlockEntity(pos);
        var middle = (AirBrakeBlockEntity) level.getBlockEntity(pos.south());
        var tail = (AirBrakeBlockEntity) level.getBlockEntity(pos.south(2));
        var isolated = (AirBrakeBlockEntity) level.getBlockEntity(pos.west(2));
        head.applyBaseState(850, 499.9, .2, 500);
        middle.applyBaseState(0, 499.6, .3, 0);
        tail.applyBaseState(0, 499, .8, 0);
        isolated.applyBaseState(0, 420, 64, 0);
        h.runAfterDelay(4, () -> {
            check(AirBrakeNetwork.roleSignal(head) >= 8 && AirBrakeNetwork.autoCommand(head) == 0, "active lead requests full release");
            check(tail.getBpPressure() > 499 && tail.getBpPressure() < 499.5, "tail charges gradually");
            check(head.getPneumaticAudioState() == AirBrakeBlockEntity.PneumaticAudioState.MV_RELEASE, "audible while still charging");
        });
        Runnable charged = () -> {
            for (var node : java.util.List.of(head, middle, tail)) {
                check(node.getBpPressure() == 500 && node.getBcPressure() == 0, "fully released BP/BC: " + node.getBpPressure() + "/" + node.getBcPressure());
            }
            check(head.getMrPressure() < 850 && head.getAuxiliaryPressure() == 500, "final charge draws on MR");
            check(head.getPneumaticAudioState() == AirBrakeBlockEntity.PneumaticAudioState.NONE, "full release is silent");
            check(isolated.getBpPressure() == 420, "isolated BP unchanged");
        };
        h.runAfterDelay(165, charged);
        h.runAfterDelay(195, () -> {
            charged.run();
            level.setBlockAndUpdate(pos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        h.runAfterDelay(198, () -> {
            check(head.isEmergency() && head.getBpPressure() < 500 && head.getBcPressure() > 0, "emergency still works after charging");
            level.removeBlock(pos.above(), false);
        });
        h.runAfterDelay(550, charged);
        h.runAfterDelay(560, () -> {
            head.applyBaseState(449, 499.9, .2, 500);
            middle.applyBaseState(0, 499.9, .1, 0);
            tail.applyBaseState(0, 499.9, .1, 0);
        });
        h.runAfterDelay(564, () -> {
            check(tail.getBpPressure() < 500 && head.getMrPressure() == 449, "no top-off with insufficient MR");
            head.applyBaseState(830, 499.9, .2, 500);
            var cock = ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(north, Direction.SOUTH)
                    .setValue(cn.wanggong.railbrakes.block.BpConnectorBlock.OPEN, true);
            level.setBlockAndUpdate(pos.south(3), cock);
        });
        h.runAfterDelay(569, () -> {
            check(tail.isEmergency() && tail.getBpPressure() < 490, "open tail cock vents the component");
            System.out.println("RAILBRAKES_RELEASE_VERIFIED head/middle/tail=500/500/500 BC=0 audio=NONE repeatCharge=true isolated=420");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void acceleration_and_branched_signals(GameTestHelper helper) throws Exception {
        SignalLogicAssertions.main(new String[0]);
        TractionSmoke.longitudinal_limits_and_brake(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void bc_deceleration_and_adhesion(GameTestHelper helper) throws Exception {
        RailwayTractionSmoke.half_and_none_preserve_native_stress_physics(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void physical_force_injection(GameTestHelper helper) throws Exception {
        RailwayTractionSmoke.same_body_pressure_cab_and_faults(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void automatic_control_adapters(GameTestHelper helper) throws Exception {
        var body = CouplingSmoke.body(helper, 2);
        var panel = CouplingExtensionsSmoke.panel(body, 0);
        Module reverser = CouplingSmoke.module(panel, ReverserModules.REVERSER_CONTROLLER.get(), "direction-control", 0);
        Module brake = CouplingSmoke.module(panel, ReverserModules.SINGLEVALVE.get(), "single-brake", 3);

        check((boolean) invoke("isReverser", reverser), "automatic driving accepts the total-controller reverser");
        check((int) invoke("reverserSign", reverser) == -1, "reverse controller sign matches the physical backend");
        check((boolean) invoke("commandReverser", reverser, 1), "automatic driving can command the direction controller");
        check((int) invoke("reverserSign", reverser) == 1, "forward command is reflected by the physical sign");
        check(AutomaticDriving.isBrake(brake), "single-valve brake is eligible for automatic brake selection");

        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel()).removeSubLevel(body,
            dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void ats_master_cable(GameTestHelper h) {
        var level = h.getLevel();
        var body = CouplingSmoke.body(h,2);
        try {
            var source = CouplingSmoke.module(CouplingExtensionsSmoke.panel(body,0), ReverserModules.BLACKSWITCH.get(),"ATS master",0);
            var desk = CouplingSmoke.module(CouplingExtensionsSmoke.panel(body,1),ReverserModules.TRAIN_CONTROL.get(),"cab",0);
            String sourceName = source.getName()+" - signal";
            String sinkName = desk.getName()+" - ats_enable";
            var face = net.minecraft.core.Direction.UP;
            var cables = edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level);
            check(edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,source.getParentPos(),desk.getParentPos(),
                    face,sourceName,sinkName).name().equals("OK"),"Drive connects the ATS level input");
            desk.refreshSwitch(level);
            check(!desk.atsEnabled(),"unpowered cable defaults off");
            com.shanhaii.dashpanels.reverser.content.CouplingControls.command(source,true);
            cables.setSource(level,source.getParentPos(),sourceName,15);
            desk.refreshSwitch(level);
            check(desk.atsEnabled(),"physical switch enables ATS");
            cables.removeConnectionInternal(level,source.getParentPos(),desk.getParentPos(),face,sourceName,sinkName);
            desk.refreshSwitch(level);
            check(!desk.atsEnabled(),"unplugging a powered switch turns ATS off");
        } finally {
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,
                    dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void startup_valve_service_detents(GameTestHelper h) throws Throwable {
        var body=CouplingSmoke.body(h,2);
        try {
            var panel=CouplingExtensionsSmoke.panel(body,0);
            var desk=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"master",0);
            var multi=CouplingSmoke.module(panel,ReverserModules.MULTIVALVE.get(),"auto valve",3);
            var single=CouplingSmoke.module(panel,ReverserModules.SINGLEVALVE.get(),"independent valve",6);
            multi.setItem(0,com.shanhaii.dashpanels.reverser.index.ReverserItems.MULTIVALVE_CONTROLLER.get().getDefaultInstance());
            single.setItem(0,com.shanhaii.dashpanels.reverser.index.ReverserItems.SINGLEVALVE_CONTROLLER.get().getDefaultInstance());
            var observe=com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.class.getDeclaredMethod("observeBrakeHandles",
                    com.shanhaii.dashpanels.reverser.content.TrainControlModule.class,java.util.List.class);
            observe.setAccessible(true);
            for (Module handle:java.util.List.of(multi,single)) {
                var lookup=java.lang.invoke.MethodHandles.privateLookupIn(handle.getClass(),java.lang.invoke.MethodHandles.lookup());
                var set=lookup.findVirtual(handle.getClass(),"applyClientInteractionState",
                        java.lang.invoke.MethodType.methodType(void.class,int.class,boolean.class,boolean.class));
                var one=java.util.List.of(handle);
                set.invoke(handle,1,true,false);
                check(!(boolean)observe.invoke(null,desk,one),"an already-held service detent needs a fresh application");
                set.invoke(handle,2,true,false);
                check(!(boolean)observe.invoke(null,desk,one),"lap does not complete startup");
                set.invoke(handle,0,true,false);
                check(!(boolean)observe.invoke(null,desk,one),"valve emergency detent is distinct from service");
                set.invoke(handle,1,true,false);
                check((boolean)observe.invoke(null,desk,one),"entering the service detent counts");
                check(!(boolean)observe.invoke(null,desk,one),"a held valve counts once");
            }
        } finally {
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,
                    dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void advisory_yellow_startup_and_target_speed(GameTestHelper h) {
        var ats=new com.shanhaii.dashpanels.reverser.content.CabAtsProtection();
        var caution=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("Y",6);
        var shunt=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("Y",6,"parked");
        ats.tick(true,caution,true,false,true,true,false,false,false,true,20);
        check(ats.needsStartupBrake() && ats.description().contains("黄灯警告") && !ats.cutTraction(),"first sample cannot acknowledge startup or yellow");
        for(int tick=0;tick<200;tick++)ats.tick(true,caution,true,false,true,false,false,false,false);
        check(!ats.cutTraction() && !ats.tripped(),"unconfirmed ordinary yellow remains advisory");
        ats.tick(true,caution,true,false,true,true,false,false,false);
        check(ats.needsStartupBrake() && !ats.description().contains("黄灯警告"),"confirmation alone only clears yellow");
        ats.tick(true,caution,true,false,true,true,false,false,false,true,20);
        check(ats.description().contains("启动检查"),"simultaneous brake and confirm cannot complete startup");
        ats.tick(true,caution,true,false,true,true,false,false,false);
        check(!ats.description().contains("启动检查") && !ats.description().contains("黄灯警告"),"subsequent confirm completes startup without retrigger");
        ats.tick(true,shunt,true,false,true,false,false,false,false,false,5.1);
        check(ats.cutTraction() && !ats.tripped(),"target-specific shunt withholds traction above five km/h");
        ats.tick(true,shunt,true,false,true,false,false,false,false,false,4);
        check(!ats.cutTraction() && !ats.description().contains("黄灯警告"),"shunting resumes below limit");
        ats.tick(true,caution,true,false,true,false,false,false,false);
        check(ats.description().contains("黄灯警告"),"ordinary yellow on same rail retriggers when shunt authority ends");
        ats.switchOff();
        ats.tick(true,caution,false,false,true,false,false,true,false);
        check(ats.needsStartupBrake(),"each new startup requires a fresh application");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void cab_ats_timer_and_vehicle_migration(GameTestHelper h){
        var ats=new com.shanhaii.dashpanels.reverser.content.CabAtsProtection();
        var red=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("A",9);
        var green=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("A",0);
        ats.tick(true,red,false,false,true,false,false,true,false);
        check(ats.remaining()==0&&ats.cutTraction(),"stationary red takeover holds traction without a warning");
        ats.tick(true,green,true,false,true,false,false,false,false);
        ats.tick(true,red,true,false,true,false,false,false,false);
        check(ats.remaining()>0 && ats.remaining()<=100,"immediate five-second warning");
        ats.tick(true,red,true,false,true,true,false,false,false);
        check(ats.remaining()==0 && !ats.tripped(),"confirm during the first second");
        ats.tick(true,red,false,false,true,false,true,true,false);
        ats.tick(true,green,true,false,true,false,false,false,false);
        ats.tick(true,red,true,false,true,false,false,false,false);
        var expired=ats.save();expired.putLong("deadline",System.currentTimeMillis()-1);ats.load(expired);
        ats.tick(true,red,true,false,true,false,false,false,false);
        check(ats.tripped(),"five real seconds without acknowledgement trip the cab");
        var saved=ats.save();ats=new com.shanhaii.dashpanels.reverser.content.CabAtsProtection();ats.load(saved);
        check(ats.switchOff() && !ats.cutTraction() && !ats.tripped() && ats.remaining()==0,
                "switching off releases a tripped cab without an ATS reset");
        ats.tick(true,red,true,false,true,false,false,false,false);
        check(ats.remaining()>0 && ats.switchOff() && !ats.cutTraction(),
                "rearming starts a fresh warning and power off cancels it");
        ats.load(saved);
        ats.tick(true,red,false,false,true,true,false,true,false);
        check(ats.tripped(),"ATS confirmation cannot reset a persisted trip");
        ats.tick(true,red,false,false,true,false,true,true,true);
        check(ats.tripped()&&ats.description().contains("外部紧急"),"external emergency vetoes reset");
        ats.tick(true,red,false,false,true,false,true,true,false);
        check(!ats.tripped()&&ats.cutTraction(),"one safe reset clears the trip while still respecting red");
        ats.tick(true,null,false,true,false,false,false,true,false);
        check(ats.cutTraction(),"bypass cannot replace missing physical position");

        var old=com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters.DEFAULT.save();
        old.remove("internal_ats");var entries=old.getList("inputs",10);
        entries.remove(7);entries.remove(6);entries.remove(5);entries.getCompound(2).putString("type","pressure");
        entries.getCompound(2).putString("source","BC");entries.getCompound(2).putDouble("maximum",400);
        var p=com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters.load(old);
        check(p.inputs().size()==8&&!p.internalAts()&&p.inputs().get(2).maximum()==400
                &&p.inputs().get(2).source().equals("BC")&&p.inputs().get(5).channel().equals("ats_confirm")
                &&p.inputs().get(6).channel().equals("ats_reset")&&p.inputs().get(7).channel().equals("ats_enable"),
                "old cable mappings survive named migration with the added ATS level input");
        old.putBoolean("internal_ats",true);
        p=com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters.load(old);
        var packet=new com.shanhaii.dashpanels.reverser.traction.TractionPackets.Edit(java.util.UUID.randomUUID(),17,true,false,
                com.shanhaii.dashpanels.reverser.traction.TractionSettings.DEFAULT,p);
        var codec=com.shanhaii.dashpanels.reverser.traction.TractionPackets.Edit.CODEC;
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),h.getLevel().registryAccess());
        try{codec.encode(buf,packet);check(packet.equals(codec.decode(buf))&&buf.readableBytes()==0,"vehicle edit round trip");}
        finally{buf.release();}
        check(com.shanhaii.omiyadashpanels.operations.CabNavigation.estimatedArrival(86300,100,10,72)==87020,
                "ETA adds ten physical seconds as 720 operational seconds across midnight");
        h.succeed();
    }

    private static Object invoke(String name, Module module, Object... arguments) throws Exception {
        Method method = arguments.length == 0
            ? AutomaticDriving.class.getDeclaredMethod(name, Module.class)
            : AutomaticDriving.class.getDeclaredMethod(name, Module.class, int.class);
        method.setAccessible(true);
        return arguments.length == 0 ? method.invoke(null, module) : method.invoke(null, module, arguments[0]);
    }
}
