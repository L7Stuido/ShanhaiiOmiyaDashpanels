package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MomentarySwitchModule.class)
public interface CouplingMomentaryAccess {
    @Accessor("pressed") boolean coupling$getPressed();
    @Accessor("pressed") void coupling$setPressed(boolean value);
}
