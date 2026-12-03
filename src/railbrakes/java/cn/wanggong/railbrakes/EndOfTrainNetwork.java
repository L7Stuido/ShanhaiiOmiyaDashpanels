package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import net.minecraft.world.level.Level;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Snapshot-safe registry for car-side end-of-train detectors. */
public final class EndOfTrainNetwork {
    private static final Object LOCK = new Object();
    private static final Set<EndOfTrainDetectorBlockEntity> DETECTORS =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private EndOfTrainNetwork() { }

    public static void register(final EndOfTrainDetectorBlockEntity detector) {
        synchronized (LOCK) {
            DETECTORS.add(detector);
        }
    }

    public static void unregister(final EndOfTrainDetectorBlockEntity detector) {
        synchronized (LOCK) {
            DETECTORS.remove(detector);
        }
    }

    public static List<EndOfTrainDetectorBlockEntity> snapshot() {
        synchronized (LOCK) {
            return List.copyOf(DETECTORS);
        }
    }

    /** Cars whose EOT dump valve is open; the pressure tick reuses the open-cock exhaust path. */
    public static Set<AirBrakeBlockEntity> ventingAirNodes(final Level logicalLevel) {
        final Set<AirBrakeBlockEntity> nodes = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final EndOfTrainDetectorBlockEntity detector : snapshot()) {
            if (detector.isRemoved() || detector.getLevel() == null
                    || detector.getLevel().isClientSide() != logicalLevel.isClientSide()
                    || !detector.isVentRequested()) continue;
            final AirBrakeBlockEntity air = detector.resolvedAir();
            if (air != null && !air.isRemoved() && air.getBpPressure() > 0.5) nodes.add(air);
        }
        return nodes;
    }
}
