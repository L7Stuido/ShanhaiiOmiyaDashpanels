package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("drive_validation_smoke")
@PrefixGameTestTemplate(false)
public final class DriveValidationSmoke {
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
    public static void cab_ats_timer_and_vehicle_migration(GameTestHelper h){
        var ats=new com.shanhaii.dashpanels.reverser.content.CabAtsProtection();
        var red=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("A",9);
        var green=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("A",0);
        ats.tick(true,red,false,false,true,false,false,true,false);
        check(ats.remaining()==0&&ats.cutTraction(),"stationary red takeover holds traction without a warning");
        ats.tick(true,green,true,false,true,false,false,false,false);
        ats.tick(true,red,true,false,true,false,false,false,false);
        check(ats.remaining()==40,"same-section downgrade starts a forty tick warning");
        for(int i=0;i<40;i++)ats.tick(true,red,true,false,true,i==3,false,false,false);
        check(ats.remaining()==100,"early confirm does not acknowledge the subsequent window");
        for(int i=1;i<=100;i++){
            var next=new jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal("R"+i,9);
            ats.tick(true,next,true,false,true,false,false,false,false);
            check(ats.tripped()==(i==100),"subsequent restrictive sections cannot extend the confirmation deadline");
        }
        var saved=ats.save();ats=new com.shanhaii.dashpanels.reverser.content.CabAtsProtection();ats.load(saved);
        check(ats.switchOff() && !ats.cutTraction() && !ats.tripped() && ats.remaining()==0,
                "switching off releases a tripped cab without an ATS reset");
        ats.tick(true,red,true,false,true,false,false,false,false);
        check(ats.remaining()==40 && ats.switchOff() && !ats.cutTraction(),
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
