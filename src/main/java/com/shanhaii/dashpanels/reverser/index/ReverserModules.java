package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.ReverserControllerModule;
import com.shanhaii.dashpanels.reverser.content.SpeedometerModule;
import com.shanhaii.dashpanels.reverser.content.KeyedReverserModule;
import com.shanhaii.dashpanels.reverser.content.DualSpeedometerModule;
import com.shanhaii.dashpanels.reverser.content.DualPressureMeterModule;
import com.shanhaii.dashpanels.reverser.content.DualIndicatorModule;
import com.shanhaii.dashpanels.reverser.content.MultiValveModule;
import com.shanhaii.dashpanels.reverser.content.SingleValveModule;
import com.shanhaii.dashpanels.reverser.content.ThrottleModule;
import com.shanhaii.dashpanels.reverser.content.BrakePistonModule;
import com.shanhaii.dashpanels.reverser.content.MRIndicatorModule;
import com.shanhaii.dashpanels.reverser.content.BlackSwitchModule;
import com.shanhaii.dashpanels.reverser.content.StatusIndicatorModule;
import com.shanhaii.dashpanels.reverser.content.RoundLightModule;
import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import com.shanhaii.dashpanels.reverser.content.SoundboxModule;
import com.shanhaii.dashpanels.reverser.content.ATSButtonModule;
import com.shanhaii.dashpanels.reverser.content.EOTControllerModule;
import com.shanhaii.dashpanels.reverser.content.ElectricControllerModule;
import com.shanhaii.dashpanels.reverser.content.RedRotorLightModule;
import com.shanhaii.dashpanels.reverser.content.MNotchControllerModule;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.registry.ModulesRegistry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public class ReverserModules {
    public static final DeferredRegister<ModuleType<?>> MODULES =
            DeferredRegister.create(ModulesRegistry.MODULE_REGISTRY, ReverserAddon.MOD_ID);

    public static final Supplier<ModuleType<ReverserControllerModule>> REVERSER_CONTROLLER =
            MODULES.register("reverser_controller", () ->
                    new ModuleType<>(ReverserControllerModule::new, ReverserItems.REVERSER_CONTROLLER.get()));

    public static final Supplier<ModuleType<KeyedReverserModule>> KEYED_REVERSER =
            MODULES.register("keyed_reverser", () ->
                    new ModuleType<>(KeyedReverserModule::new, ReverserItems.KEYED_REVERSER.get()));

    public static final Supplier<ModuleType<MultiValveModule>> MULTIVALVE =
            MODULES.register("multivalve", () ->
                    new ModuleType<>(MultiValveModule::new, ReverserItems.MULTIVALVE.get()));

    public static final Supplier<ModuleType<SingleValveModule>> SINGLEVALVE =
            MODULES.register("singlevalve", () ->
                    new ModuleType<>(SingleValveModule::new, ReverserItems.SINGLEVALVE.get()));

    public static final Supplier<ModuleType<ThrottleModule>> THROTTLE =
            MODULES.register("throttle", () ->
                    new ModuleType<>(ThrottleModule::new, ReverserItems.THROTTLE.get()));

    public static final Supplier<ModuleType<SpeedometerModule>> SPEEDMETER =
            MODULES.register("speedmeter", () ->
                    new ModuleType<>(SpeedometerModule::new, ReverserItems.SPEEDMETER.get()));

    public static final Supplier<ModuleType<DualSpeedometerModule>> DUAL_SPEEDMETER =
            MODULES.register("dual_speedmeter", () ->
                    new ModuleType<>(DualSpeedometerModule::new, ReverserItems.DUAL_SPEEDMETER.get()));

    public static final Supplier<ModuleType<DualPressureMeterModule>> BC_BP_PRESSURE_METER =
            MODULES.register("bc_bp_pressure_meter", () ->
                    new ModuleType<>(DualPressureMeterModule::bcBp, ReverserItems.BC_BP_PRESSURE_METER.get()));

    public static final Supplier<ModuleType<DualPressureMeterModule>> MR_AUI_PRESSURE_METER =
            MODULES.register("mr_aui_pressure_meter", () ->
                    new ModuleType<>(DualPressureMeterModule::mrAui, ReverserItems.MR_AUI_PRESSURE_METER.get()));

    public static final Supplier<ModuleType<DualIndicatorModule>> VA_INDICATOR =
            MODULES.register("va_indicator", () ->
                    new ModuleType<>(DualIndicatorModule::va, ReverserItems.VA_INDICATOR.get()));

    public static final Supplier<ModuleType<DualIndicatorModule>> VV_INDICATOR =
            MODULES.register("vv_indicator", () ->
                    new ModuleType<>(DualIndicatorModule::vv, ReverserItems.VV_INDICATOR.get()));

    public static final Supplier<ModuleType<DualIndicatorModule>> AA_INDICATOR =
            MODULES.register("aa_indicator", () ->
                    new ModuleType<>(DualIndicatorModule::aa, ReverserItems.AA_INDICATOR.get()));

    public static final Supplier<ModuleType<BrakePistonModule>> BRAKEPISTON_RIGHT =
            MODULES.register("brakepiston_right", () ->
                    new ModuleType<>(BrakePistonModule::new, ReverserItems.BRAKEPISTON_RIGHT.get()));

    public static final Supplier<ModuleType<MRIndicatorModule>> MR_INDICATOR =
            MODULES.register("mr_indicator", () ->
                    new ModuleType<>(MRIndicatorModule::new, ReverserItems.MR_INDICATOR.get()));

    public static final Supplier<ModuleType<BlackSwitchModule>> BLACKSWITCH =
            MODULES.register("blackswitch", () ->
                    new ModuleType<>(BlackSwitchModule::new, ReverserItems.BLACKSWITCH.get()));

    public static final Supplier<ModuleType<RoundLightModule>> ROUND_RED_LIGHT =
            MODULES.register("round_red_light", () ->
                    new ModuleType<>(RoundLightModule::red, ReverserItems.ROUND_RED_LIGHT.get()));

    public static final Supplier<ModuleType<RoundLightModule>> ROUND_WHITE_LIGHT =
            MODULES.register("round_white_light", () ->
                    new ModuleType<>(RoundLightModule::white, ReverserItems.ROUND_WHITE_LIGHT.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> BD_INDICATOR =
            MODULES.register("bd_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::bd, ReverserItems.BD_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> BP_INDICATOR =
            MODULES.register("bp_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::bp, ReverserItems.BP_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> DC_INDICATOR =
            MODULES.register("dc_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::dc, ReverserItems.DC_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> EB_INDICATOR =
            MODULES.register("eb_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::eb, ReverserItems.EB_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> FD_INDICATOR =
            MODULES.register("fd_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::fd, ReverserItems.FD_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> HB_INDICATOR =
            MODULES.register("hb_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::hb, ReverserItems.HB_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> AC_INDICATOR =
            MODULES.register("ac_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::ac, ReverserItems.AC_INDICATOR.get()));

    public static final Supplier<ModuleType<StatusIndicatorModule>> BC_INDICATOR =
            MODULES.register("bc_indicator", () ->
                    new ModuleType<>(StatusIndicatorModule::bc, ReverserItems.BC_INDICATOR.get()));

    public static final Supplier<ModuleType<ElectronicDisplayModule>> ELECTRONIC_DISPLAY_3X10 =
            MODULES.register("electronic_display_3x10", () ->
                    new ModuleType<>((x, y) -> new ElectronicDisplayModule(x, y, 3, 10),
                            ReverserItems.ELECTRONIC_DISPLAY_3X10.get()));

    public static final Supplier<ModuleType<ElectronicDisplayModule>> ELECTRONIC_DISPLAY_4X3 =
            MODULES.register("electronic_display_4x3", () ->
                    new ModuleType<>((x, y) -> new ElectronicDisplayModule(x, y, 4, 3),
                            ReverserItems.ELECTRONIC_DISPLAY_4X3.get()));

    public static final Supplier<ModuleType<ElectronicDisplayModule>> ELECTRONIC_DISPLAY_5X4 =
            MODULES.register("electronic_display_5x4", () ->
                    new ModuleType<>((x, y) -> new ElectronicDisplayModule(x, y, 5, 4),
                            ReverserItems.ELECTRONIC_DISPLAY_5X4.get()));

    public static final Supplier<ModuleType<SoundboxModule>> SOUNDBOX =
            MODULES.register("soundbox", () ->
                    new ModuleType<>(SoundboxModule::new, ReverserItems.SOUNDBOX.get()));

    public static final Supplier<ModuleType<ATSButtonModule>> ATS_CONFIRM =
            MODULES.register("ats_confirm", () ->
                    new ModuleType<>(ATSButtonModule::confirmer, ReverserItems.ATS_CONFIRM.get()));

    public static final Supplier<ModuleType<ATSButtonModule>> ATS_STOP =
            MODULES.register("ats_stop", () ->
                    new ModuleType<>(ATSButtonModule::stop, ReverserItems.ATS_STOP.get()));

    public static final Supplier<ModuleType<ElectricControllerModule>> ELECTRIC_CONTROLLER =
            MODULES.register("electric_controller", () ->
                    new ModuleType<>(ElectricControllerModule::new, ReverserItems.ELECTRIC_CONTROLLER.get()));

    public static final Supplier<ModuleType<EOTControllerModule>> EOT =
            MODULES.register("eot", () ->
                    new ModuleType<>(EOTControllerModule::new, ReverserItems.EOT.get()));

    public static final Supplier<ModuleType<RedRotorLightModule>> RED_ROTOR_LIGHT =
            MODULES.register("red_rotor_light", () ->
                    new ModuleType<>(RedRotorLightModule::new, ReverserItems.RED_ROTOR_LIGHT.get()));

    public static final Supplier<ModuleType<MNotchControllerModule>> M_BRAKE_CONTROLLER =
            MODULES.register("m_brake_controller", () ->
                    new ModuleType<>(MNotchControllerModule::brake, ReverserItems.M_BRAKE_CONTROLLER.get()));

    public static final Supplier<ModuleType<MNotchControllerModule>> M_THROTTLE_CONTROLLER =
            MODULES.register("m_throttle_controller", () ->
                    new ModuleType<>(MNotchControllerModule::throttle, ReverserItems.M_THROTTLE_CONTROLLER.get()));

    public static final Supplier<ModuleType<com.shanhaii.dashpanels.reverser.content.DualCouplingSocketModule>> DUAL_COUPLING_SOCKET =
            MODULES.register("dual_coupling_socket", () -> new ModuleType<>(
                    com.shanhaii.dashpanels.reverser.content.DualCouplingSocketModule::new, ReverserItems.DUAL_COUPLING_SOCKET.get()));

    public static final Supplier<ModuleType<CouplingSocketModule>> COUPLING_SOCKET =
            MODULES.register("coupling_socket", () ->
                    new ModuleType<>(CouplingSocketModule::new, ReverserItems.COUPLING_SOCKET.get()));

    public static final Supplier<ModuleType<TrainControlModule>> TRAIN_CONTROL =
            MODULES.register("train_control", () ->
                    new ModuleType<>(TrainControlModule::new, ReverserItems.TRAIN_CONTROL.get()));

    public static void register(IEventBus bus) {
        MODULES.register(bus);
    }
}
