package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity.PneumaticAudioState;
import net.minecraft.world.level.Level;

/** Server-authoritative pneumatic audio state. Client-side instances play the samples. */
public final class AirBrakeAudio {
    private AirBrakeAudio() { }

    /**
     * Compatibility alias for the pre-SV/MV-migration API. The old resource was
     * an independent-brake sound; it now represents multi-valve service braking.
     */
    public static void updateMvApply(final AirBrakeBlockEntity node, final boolean admittingAir) {
        updateMvService(node, admittingAir);
    }

    /** Update the self-valve's service-brake exhaust sound. */
    public static void updateMvService(final AirBrakeBlockEntity node, final boolean active) {
        updateState(node, PneumaticAudioState.MV_SERVICE, active);
    }

    /** Update the shared self-valve / single-valve running-position charging sound. */
    public static void updateMvRelease(final AirBrakeBlockEntity node, final boolean active) {
        updateState(node, PneumaticAudioState.MV_RELEASE, active);
    }

    /** Update the single-valve's dedicated release-position exhaust sound. */
    public static void updateSingleRelease(final AirBrakeBlockEntity node, final boolean active) {
        updateState(node, PneumaticAudioState.SINGLE_RELEASE, active);
    }

    /** Update the rapid brake-pipe exhaust sound used for emergency braking or a pipe leak. */
    public static void updateEmergency(final AirBrakeBlockEntity node, final boolean active) {
        updateState(node, PneumaticAudioState.EMERGENCY, active);
    }

    /** Stop whichever primary pneumatic process is currently audible on this node. */
    public static void clearPneumaticAudio(final AirBrakeBlockEntity node) {
        final Level level = node.getLevel();
        if (level == null || level.isClientSide() || node.getPneumaticAudioState() == PneumaticAudioState.NONE) return;
        node.setPneumaticAudioState(PneumaticAudioState.NONE);
        node.sync();
    }

    private static void updateState(final AirBrakeBlockEntity node, final PneumaticAudioState requested,
                                    final boolean active) {
        final Level level = node.getLevel();
        if (level == null || level.isClientSide()) return;
        final PneumaticAudioState current = node.getPneumaticAudioState();
        final PneumaticAudioState next = active ? requested
                : (current == requested ? PneumaticAudioState.NONE : current);
        if (current == next) return;
        node.setPneumaticAudioState(next);
        // Send the state edge now; normal pressure values still use the four-tick sync.
        node.sync();
    }
}
