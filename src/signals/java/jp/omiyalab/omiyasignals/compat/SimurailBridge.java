package jp.omiyalab.omiyasignals.compat;

import java.util.List;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;

public final class SimurailBridge {
    private static PhysicalTrainProvider provider;
    private static boolean initialized;

    private SimurailBridge() {
    }

    public static List<PhysicalTrainView> capture(MinecraftServer server) {
        if (!initialized) {
            initialized = true;
            if (ModList.get().isLoaded("simurail")) {
                try {
                    provider = (PhysicalTrainProvider) Class
                        .forName("jp.omiyalab.omiyasignals.compat.simurail.SimurailIntegration")
                        .getConstructor()
                        .newInstance();
                    OmiyaSignals.LOGGER.info("SimuRail physical train integration enabled");
                } catch (ReflectiveOperationException | LinkageError error) {
                    OmiyaSignals.LOGGER.error("Unable to initialize SimuRail integration", error);
                }
            }
        }
        return provider == null ? List.of() : provider.capture(server);
    }
}
