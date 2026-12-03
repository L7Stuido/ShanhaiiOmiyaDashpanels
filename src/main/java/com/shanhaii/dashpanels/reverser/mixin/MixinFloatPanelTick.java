package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractPanelBlockEntity.class)
public abstract class MixinFloatPanelTick {
    @Inject(method = "tick", at = @At("HEAD"))
    private void readings$restore(Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        com.shanhaii.dashpanels.reverser.content.CouplingPanels.observe((AbstractPanelBlockEntity) (Object) this);
        FloatInstrumentBridge.restore((AbstractPanelBlockEntity) (Object) this);
    }
}
