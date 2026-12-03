package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.SwitchModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SwitchModule.class)
public interface CouplingSwitchAccess {
    @Accessor("switchState") boolean coupling$getSwitchState();
    @Accessor("switchState") void coupling$setSwitchState(boolean value);
}
