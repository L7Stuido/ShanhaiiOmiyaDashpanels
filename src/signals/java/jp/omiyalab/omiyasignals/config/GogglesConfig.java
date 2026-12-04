package jp.omiyalab.omiyasignals.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class GogglesConfig {
    public static final int MAX_RADIUS = 512;
    public enum Labels implements net.neoforged.neoforge.common.TranslatableEnum {
        FOCUSED, ALL, MINIMAL;
        @Override public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("omiyasignals.configuration.gogglesLabels."+name().toLowerCase(java.util.Locale.ROOT));
        }
    }
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec.IntValue RADIUS = BUILDER.translation("omiyasignals.configuration.gogglesRadius")
            .defineInRange("gogglesRadius", 128, 8, MAX_RADIUS);
    public static final ModConfigSpec.EnumValue<Labels> LABELS = BUILDER.translation("omiyasignals.configuration.gogglesLabels")
            .defineEnum("gogglesLabels", Labels.FOCUSED);
    public static final ModConfigSpec.BooleanValue IN_CAB = BUILDER.translation("omiyasignals.configuration.gogglesInCab")
            .define("gogglesInCab", true);
    public static final ModConfigSpec SPEC = BUILDER.build();
    private GogglesConfig() {}
}
