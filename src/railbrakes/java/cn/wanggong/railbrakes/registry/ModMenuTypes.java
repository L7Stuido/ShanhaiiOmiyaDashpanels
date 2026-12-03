package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import cn.wanggong.railbrakes.menu.BpConnectorMenu;
import cn.wanggong.railbrakes.menu.AirBrakeConfigMenu;
import cn.wanggong.railbrakes.menu.EotDetectorMenu;
import cn.wanggong.railbrakes.menu.WhistlePitchMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenuTypes {
    public static final DeferredRegister<MenuType<?>> REGISTRY =
            DeferredRegister.create(Registries.MENU, RailBrakes.MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<BpConnectorMenu>> BP_CONNECTOR_CONFIG =
            REGISTRY.register("bp_connector_config", () -> IMenuTypeExtension.create(BpConnectorMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<AirBrakeConfigMenu>> AIR_BRAKE_CONFIG =
            REGISTRY.register("air_brake_config", () -> IMenuTypeExtension.create(AirBrakeConfigMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<EotDetectorMenu>> EOT_DETECTOR_CONFIG =
            REGISTRY.register("eot_detector_config", () -> IMenuTypeExtension.create(EotDetectorMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<WhistlePitchMenu>> WHISTLE_PITCH =
            REGISTRY.register("whistle_pitch", () -> IMenuTypeExtension.create(WhistlePitchMenu::new));

    private ModMenuTypes() { }
}
