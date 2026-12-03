package com.shanhaii.omiyadashpanels.cab;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class CabConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue LEGACY_SHIFT_CONTROL;
    public static final ModConfigSpec.BooleanValue RELAXED_KINETICS;
    public static final ModConfigSpec.IntValue MAX_TRANSMITTED_RPM, FLICKER_LIMIT, DIRECTION_GRACE_TICKS;
    public static final ModConfigSpec.DoubleValue SPEED_TOLERANCE_MULTIPLIER;
    static {
        var builder = new ModConfigSpec.Builder();
        LEGACY_SHIFT_CONTROL = builder.comment("Allow Shift+empty-hand panel selection on vehicles without configured driver seats. Seats are the default control entry.")
                .define("legacyShiftControl", false);
        builder.push("kineticTolerance");
        RELAXED_KINETICS = builder.comment("Relax Create transmission failure thresholds; sustained faults still break blocks. Does not disable stress capacity.")
                .define("enabled", true);
        MAX_TRANSMITTED_RPM = builder.comment("Minimum permitted transmission speed limit. A higher Create maxRotationSpeed is respected. Does not change motor controls.")
                .defineInRange("maxTransmittedRpm", 512, 256, 65536);
        FLICKER_LIMIT = builder.comment("Failure score for repeated start/stop or direction changes. Create defaults to 128; decay is unchanged.")
                .defineInRange("flickerLimit", 256, 128, 4096);
        DIRECTION_GRACE_TICKS = builder.comment("Server ticks allowed for a direction conflict to resolve. Failed propagation still returns immediately; this is not an automatic clutch. 0 restores immediate breakage.")
                .defineInRange("directionGraceTicks", 10, 0, 100);
        SPEED_TOLERANCE_MULTIPLIER = builder.comment("Multiplier for Create's tiny loop-speed error tolerance (1/65536). 4 gives about 0.0061 percent, not percent-scale slip.")
                .defineInRange("speedToleranceMultiplier", 4D, 1D, 64D);
        builder.pop();
        SPEC = builder.build();
    }
    private CabConfig() {}
}
