package com.shanhaii.dashpanels.reverser.mixin;

import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeySwitchModule.class)
public interface CouplingKeyAccess {
    @Accessor("turned") boolean coupling$getTurned();
    @Accessor("turned") void coupling$setTurned(boolean value);
    @Accessor("turn") float coupling$getTurn();
    @Accessor("turn") void coupling$setTurn(float value);
}
