package com.shanhaii.omiyadashpanels.crew.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-only controls for locally generated ordinary passengers. */
public final class PassengerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.DoubleValue DENSITY;
    public static final ModConfigSpec.IntValue MAX_PER_GROUP;

    static {
        var builder = new ModConfigSpec.Builder();
        ENABLED = builder.comment("Generate ordinary station and seated passengers locally on each client.")
                .define("enabled", true);
        DENSITY = builder.comment("Local ordinary passenger density. 0 disables ordinary passenger models. Values above 1 duplicate visual occupants only.")
                .defineInRange("density", 1.0D, 0.0D, 1.5D);
        MAX_PER_GROUP = builder.comment("Maximum locally rendered ordinary passengers in one station or car group.")
                .defineInRange("maxPerGroup", 512, 0, 2048);
        SPEC = builder.build();
    }

    private PassengerConfig() {}

    public static int count(int serverCount) {
        if (!ENABLED.get() || serverCount <= 0) return 0;
        return Math.min(MAX_PER_GROUP.get(), Math.max(0, (int)Math.round(serverCount * DENSITY.get())));
    }
}
