package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.knob.KnobModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KnobModule.class)
public interface CouplingKnobAccess {
    @Accessor("angle") int coupling$getAngle();
    @Accessor("angle") void coupling$setAngle(int value);
}
