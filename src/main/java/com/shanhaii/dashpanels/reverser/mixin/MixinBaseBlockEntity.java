package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.util.BaseBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes Dashpanels block-entity updates through Sable plot chunk holders. */
@Mixin(BaseBlockEntity.class)
public abstract class MixinBaseBlockEntity {
    @Inject(method = "blockChanged", at = @At("HEAD"), cancellable = true)
    private void shanhaii$notifyPlot(CallbackInfo ci) {
        if (SableDashpanelsAccess.notifyBlockEntityChanged((BlockEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
