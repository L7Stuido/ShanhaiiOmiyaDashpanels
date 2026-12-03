package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.PushButtonModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PushButtonModule.class)
public interface CouplingPushAccess {
    @Accessor("selectedButton") Integer coupling$getSelectedButton();
    @Accessor("selectedButton") void coupling$setSelectedButton(Integer value);
}
