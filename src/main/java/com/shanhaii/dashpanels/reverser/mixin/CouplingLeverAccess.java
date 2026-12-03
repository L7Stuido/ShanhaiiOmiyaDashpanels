package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.control_lever.ControlLeverModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ControlLeverModule.class)
public interface CouplingLeverAccess {
    @Accessor("signal") int coupling$getSignal();
    @Accessor("signal") void coupling$setSignal(int value);
}
