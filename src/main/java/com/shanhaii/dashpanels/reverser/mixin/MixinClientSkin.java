package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.PanelSkinModelCache;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.skin.ClientSkin;
import net.minecraft.client.resources.model.BakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Uses stable baked skin models after ModelManager cache cleanup on world transitions. */
@Mixin(ClientSkin.class)
public abstract class MixinClientSkin {
    @Inject(method = "getItemBakedModel", at = @At("HEAD"), cancellable = true)
    private void shanhaii$getCachedItemModel(CallbackInfoReturnable<BakedModel> cir) {
        BakedModel model = PanelSkinModelCache.get((ClientSkin) (Object) this, AbstractPanelBlock.Shape.SINGLE);
        if (model != null) {
            cir.setReturnValue(model);
        }
    }

    @Inject(method = "getBlockModel", at = @At("HEAD"), cancellable = true)
    private void shanhaii$getCachedBlockModel(AbstractPanelBlock.Shape shape,
                                                CallbackInfoReturnable<BakedModel> cir) {
        BakedModel model = PanelSkinModelCache.get((ClientSkin) (Object) this, shape);
        if (model != null) {
            cir.setReturnValue(model);
        }
    }
}
