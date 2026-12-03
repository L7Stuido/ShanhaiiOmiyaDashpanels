package com.shanhaii.dashpanels.reverser.mixin;

import cn.wanggong.railbrakes.client.BpConnectorPickingClient;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=GameRenderer.class,priority=1200)
public class MixinBpConnectorPicking {
    @Inject(method="pick(F)V",at=@At("TAIL"))
    private void sorr$pickConnector(float partial,CallbackInfo ci){BpConnectorPickingClient.pick(partial);}
}
