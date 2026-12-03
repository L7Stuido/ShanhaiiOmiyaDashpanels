package cn.wanggong.railbrakes.compat;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;

/** Optional DriveBySable cable-network bridge. Kept reflective so the mod remains optional. */
public final class DriveBySableRedstone {
    private static final String MANAGER = "edn.lakeopossmc.drivebysable.cable.CableNetworkManager";
    private static final Method GET;
    private static final Method SIGNAL;
    static {
        Method get = null;
        Method signal = null;
        try {
            final Class<?> type = Class.forName(MANAGER, false, DriveBySableRedstone.class.getClassLoader());
            get = type.getMethod("get", Level.class);
            signal = type.getMethod("getSignalAt", BlockPos.class, Direction.class);
        } catch (ReflectiveOperationException ignored) { }
        GET = get;
        SIGNAL = signal;
    }

    private DriveBySableRedstone() { }

    /** Reads the exact face selected as a DriveBySable cable sink. */
    public static int signalAt(final Level level, final BlockPos sinkPos, final Direction sinkFace) {
        if (level == null || GET == null || SIGNAL == null) return 0;
        try {
            int result = query(level, sinkPos, sinkFace);
            // Sable sub-levels do not inherit DriveBySable's ServerLevel mixin.
            // Query the owning level as well, where its authoritative cable graph lives.
            final SubLevel subLevel = Sable.HELPER.getContaining(level, sinkPos);
            if (subLevel != null && subLevel.getLevel() != level) result = Math.max(result, query(subLevel.getLevel(), sinkPos, sinkFace));
            return result;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0;
        }
    }

    private static int query(final Level level, final BlockPos sinkPos, final Direction sinkFace) throws ReflectiveOperationException {
        final Object manager = GET.invoke(null, level);
        return Math.max(0, Math.min(15, ((Number) SIGNAL.invoke(manager, sinkPos, sinkFace)).intValue()));
    }
}
