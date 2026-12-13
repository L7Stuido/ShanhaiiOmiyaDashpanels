package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ReverserCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(BuiltInRegistries.CREATIVE_MODE_TAB, ReverserAddon.MOD_ID);

    public static final Supplier<CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.shanhaii_omiya_dashpanels"))
            .icon(() -> new ItemStack(ReverserItems.MOD_ICON.get()))
            .displayItems((parameters, output) -> {
                output.accept(ReverserItems.ELECTRONIC_DISPLAY_3X10.get());
                output.accept(ReverserItems.ELECTRONIC_DISPLAY_4X3.get());
                output.accept(ReverserItems.ELECTRONIC_DISPLAY_5X4.get());
                output.accept(ReverserItems.SOUNDBOX.get());
                output.accept(ReverserItems.ATS_CONFIRM.get());
                output.accept(ReverserItems.ATS_STOP.get());
                output.accept(ReverserItems.ELECTRIC_CONTROLLER.get());
                output.accept(ReverserItems.M_BRAKE_CONTROLLER.get());
                output.accept(ReverserItems.M_THROTTLE_CONTROLLER.get());
                output.accept(ReverserItems.TRAIN_CONTROL.get());
                output.accept(com.shanhaii.omiyadashpanels.instrument.Workshop.block.get());
                output.accept(ReverserItems.COUPLING_SOCKET.get());
                output.accept(ReverserItems.DUAL_COUPLING_SOCKET.get());
                output.accept(ReverserItems.COUPLING_CABLE.get());
                output.accept(ReverserItems.SEAT_BINDING_CABLE.get());
                output.accept(ReverserItems.PARKING_MARKER.get());
                output.accept(ReverserItems.RED_ROTOR_LIGHT.get());
                output.accept(ReverserItems.EOT.get());
                output.accept(ReverserItems.TRANSPARENT_WALL_PANEL.get());
                output.accept(ReverserItems.ELCONTROLLER.get());
                output.accept(ReverserItems.REVERSER_CLUTCH.get());
                output.accept(ReverserItems.REVERSER_CONTROLLER.get());
                output.accept(ReverserItems.KEYED_REVERSER.get());
                output.accept(ReverserItems.KEYED_REVERSER_KEY.get());
                output.accept(ReverserItems.MULTIVALVE.get());
                output.accept(ReverserItems.MULTIVALVE_CONTROLLER.get());
                output.accept(ReverserItems.SINGLEVALVE.get());
                output.accept(ReverserItems.SINGLEVALVE_CONTROLLER.get());
                output.accept(ReverserItems.THROTTLE.get());
                output.accept(ReverserItems.SPEEDMETER.get());
                output.accept(ReverserItems.DUAL_SPEEDMETER.get());
                output.accept(ReverserItems.BC_BP_PRESSURE_METER.get());
                output.accept(ReverserItems.MR_AUI_PRESSURE_METER.get());
                output.accept(ReverserItems.VA_INDICATOR.get());
                output.accept(ReverserItems.VV_INDICATOR.get());
                output.accept(ReverserItems.AA_INDICATOR.get());
                output.accept(ReverserItems.BRAKEPISTON_RIGHT.get());
                output.accept(ReverserItems.MR_INDICATOR.get());
                output.accept(ReverserItems.BLACKSWITCH.get());
                output.accept(ReverserItems.ROUND_RED_LIGHT.get());
                output.accept(ReverserItems.ROUND_WHITE_LIGHT.get());
                output.accept(ReverserItems.BD_INDICATOR.get());
                output.accept(ReverserItems.BP_INDICATOR.get());
                output.accept(ReverserItems.DC_INDICATOR.get());
                output.accept(ReverserItems.EB_INDICATOR.get());
                output.accept(ReverserItems.FD_INDICATOR.get());
                output.accept(ReverserItems.HB_INDICATOR.get());
                output.accept(ReverserItems.AC_INDICATOR.get());
                output.accept(ReverserItems.BC_INDICATOR.get());
                output.accept(ReverserItems.TELEMETRY_CABLE.get());
            })
            .build());

    private ReverserCreativeTabs() {
    }

    public static void register(IEventBus bus) {
        TABS.register(bus);
    }
}
