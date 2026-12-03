package com.shanhaii.dashpanels.reverser.mixin;

import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.nio.file.Path;
import java.util.List;

@Mixin(Screen.class)
public abstract class MixinVehiclePackFileDrop {
    @Inject(method="onFilesDrop",at=@At("HEAD"),cancellable=true)
    private void vehiclePack$drop(List<Path> paths,CallbackInfo ci){
        if(com.shanhaii.omiyadashpanels.trainpack.client.BlueprintPackSidebar.files((Screen)(Object)this,paths))ci.cancel();
    }
}
