package jp.omiyalab.omiyasignals;

import com.mojang.logging.LogUtils;
import jp.omiyalab.omiyasignals.chunk.PhysicalTrainChunkLoader;
import jp.omiyalab.omiyasignals.block.OmiyaBlocks;
import jp.omiyalab.omiyasignals.network.OmiyaNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(OmiyaSignals.MOD_ID)
public class OmiyaSignals {
    public static final String MOD_ID = "omiyasignals";
    public static final Logger LOGGER = LogUtils.getLogger();

    public OmiyaSignals(IEventBus modBus, ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT,
                jp.omiyalab.omiyasignals.config.GogglesConfig.SPEC);
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
            jp.omiyalab.omiyasignals.client.GogglesOverlay.register(modBus, container);
        modBus.addListener(PhysicalTrainChunkLoader::register);
        modBus.addListener(OmiyaNetwork::register);
        OmiyaBlocks.register(modBus);
    }
}
