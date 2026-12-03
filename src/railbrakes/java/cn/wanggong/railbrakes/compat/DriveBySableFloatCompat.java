package cn.wanggong.railbrakes.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;

/**
 * Optional bridge for the float extension of Drive-By-Sable. The base mod is
 * intentionally not a hard dependency: the bridge becomes active when the
 * requested analog API is present and remains inert with the stock integer API.
 */
public final class DriveBySableFloatCompat {
    private static final String MANAGER = "edn.lakeopossmc.drivebysable.cable.CableNetworkManager";
    private static Method publish;
    private static boolean lookedUp;

    private DriveBySableFloatCompat() { }

    public static void publish(final Level level, final BlockPos source, final String channel,
                               final double value, final String unit, final double maximum) {
        if (level == null || level.isClientSide || channel == null || channel.isBlank()) return;
        ensureLookup();
        if (publish == null) return;
        try {
            publish.invoke(null, level, source, channel, value, unit == null ? "" : unit, maximum);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // An optional integration must never take down a dedicated server.
        }
    }

    private static synchronized void ensureLookup() {
        if (lookedUp) return;
        lookedUp = true;
        try {
            final Class<?> manager = Class.forName(MANAGER, false,
                    DriveBySableFloatCompat.class.getClassLoader());
            publish = manager.getMethod("trySetAnalogAt", Level.class, BlockPos.class,
                    String.class, double.class, String.class, double.class);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            publish = null;
        }
    }
}
