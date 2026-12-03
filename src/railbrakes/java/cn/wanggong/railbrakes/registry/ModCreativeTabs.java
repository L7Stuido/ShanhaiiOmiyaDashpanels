package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> REGISTRY = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, RailBrakes.MOD_ID);
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> RAIL_BRAKES = REGISTRY.register("rail_brakes",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.railbrakes.rail_brakes"))
                    .icon(() -> ModItems.MOD_ICON.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.BRAKE_PIPE.get());
                        output.accept(ModItems.STRAIGHT_BRAKE_PIPE.get());
                        output.accept(ModItems.HIDDEN_BRAKE_PIPE.get());
                        output.accept(ModItems.L_AIR_SV.get());
                        output.accept(ModItems.L_AIR_MV.get());
                        output.accept(ModItems.L_AUTO_MV.get());
                        output.accept(ModItems.SMALL_L_AIR.get());
                        output.accept(ModItems.L_AIR_SG.get());
                        output.accept(ModItems.L_AIR_CP.get());
                        output.accept(ModItems.C_AIR_CI.get());
                        output.accept(ModItems.C_AIR_EV.get());
                        output.accept(ModItems.MR_OUTPUT.get());
                        output.accept(ModItems.BC_OUTPUT.get());
                        output.accept(ModItems.IBC_OUTPUT.get());
                        output.accept(ModItems.BP_OUTPUT.get());
                        output.accept(ModItems.AUX_OUTPUT.get());
                        output.accept(ModItems.AUTOMATIC_NOTCH_CONTROLLER.get());
                        output.accept(ModItems.HB.get());
                        output.accept(ModItems.ATS_S.get());
                        output.accept(ModItems.ATS_SOUTPUT.get());
                        output.accept(ModItems.EOT_DETECTOR.get());
                        output.accept(ModItems.S_WHISLE.get());
                        output.accept(ModItems.L_WHISLE.get());
                        output.accept(ModItems.HORN.get());
                        output.accept(ModItems.STEAMHORN.get());
                        output.accept(ModItems.BP_CONNECTOR.get());
                        output.accept(ModItems.FULL_COPYCAT_BP_CONNECTOR.get());
                        output.accept(ModItems.HALF_COPYCAT_BP_CONNECTOR.get());
                        output.accept(ModItems.MEDIUM_BP_CONNECTOR.get());
                        output.accept(ModItems.FULL_COPYCAT_MEDIUM_BP_CONNECTOR.get());
                        output.accept(ModItems.HALF_COPYCAT_MEDIUM_BP_CONNECTOR.get());
                        output.accept(ModItems.SHORT_BP_CONNECTOR.get());
                        output.accept(ModItems.FULL_COPYCAT_SHORT_BP_CONNECTOR.get());
                        output.accept(ModItems.HALF_COPYCAT_SHORT_BP_CONNECTOR.get());
                        output.accept(ModItems.CABLE_CUTTER.get());
                        output.accept(ModItems.COUPLER_LINK_WIRE.get());
                    })
                    .build());

    private ModCreativeTabs() { }
}
