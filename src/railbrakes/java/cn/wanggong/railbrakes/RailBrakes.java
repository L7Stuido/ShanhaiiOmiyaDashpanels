package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModBlocks;
import cn.wanggong.railbrakes.registry.ModItems;
import cn.wanggong.railbrakes.registry.ModCreativeTabs;
import cn.wanggong.railbrakes.registry.ModSounds;
import cn.wanggong.railbrakes.registry.ModMenuTypes;
import cn.wanggong.railbrakes.compat.SablePhotomancyBlueprintCompat;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod(RailBrakes.MOD_ID)
public final class RailBrakes {
    public static final String MOD_ID = "railbrakes";

    public RailBrakes(IEventBus modBus) {
        ModBlocks.REGISTRY.register(modBus);
        ModItems.REGISTRY.register(modBus);
        ModBlockEntities.REGISTRY.register(modBus);
        ModCreativeTabs.REGISTRY.register(modBus);
        ModSounds.REGISTRY.register(modBus);
        ModMenuTypes.REGISTRY.register(modBus);
        SableEventPlatform.INSTANCE.onPhysicsTick(AirBrakeNetwork::physicsTick);
        modBus.addListener((final FMLCommonSetupEvent event) ->
                event.enqueueWork(SablePhotomancyBlueprintCompat::initialize));
    }
}
