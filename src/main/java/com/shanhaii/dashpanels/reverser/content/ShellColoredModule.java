package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.util.PreLoadedModel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Instruments whose casing can be selected in the native wrench configuration. */
public abstract class ShellColoredModule extends TransformableModule {
    private final ShellColorValue shellColor = new ShellColorValue();

    protected ShellColoredModule(ModuleType<?> type, int x, int y) {
        super(type, x, y);
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        // Keep appearance near the top of the left sidebar, ahead of mapping/key settings.
        builder.add(shellColor);
        super.createConfig(builder);
    }

    public final boolean blackShell() { return shellColor.get(); }

    @OnlyIn(Dist.CLIENT)
    protected final PreLoadedModel shellModel(PreLoadedModel original) {
        return ReverserPreloadedModels.shellVariant(original, shellColor.get());
    }
}
