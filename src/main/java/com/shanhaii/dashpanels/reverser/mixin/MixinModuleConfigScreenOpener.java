package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import com.shanhaii.dashpanels.reverser.content.electronic.ElectronicDisplayScreenOpener;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes the addon display to its dedicated client configuration screen. */
@Mixin(targets = "moth.boxxed.panels.api.module.config.gui.ModuleConfigScreenOpener")
public abstract class MixinModuleConfigScreenOpener {
    @Inject(method = "open", at = @At("HEAD"), cancellable = true)
    private static void shanhaii$openElectronicDisplay(Module module, BlockPos pos, CallbackInfo ci) {
        if (module == null) {
            // Vanilla dereferences the module in ModuleConfigScreen's
            // constructor.  A stale Sable selection must not crash the client.
            ci.cancel();
            return;
        }
        if (module instanceof ElectronicDisplayModule display) {
            ElectronicDisplayScreenOpener.open(display, pos);
            ci.cancel();
        }
    }
}
