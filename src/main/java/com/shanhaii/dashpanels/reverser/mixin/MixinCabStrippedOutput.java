package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.CabOutputAuthority;
import moth.boxxed.panels.content.cable.stripped.*;
import net.minecraft.core.*;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StrippedCableBlock.class)
public abstract class MixinCabStrippedOutput {
    @Inject(method = "getSignal", at = @At("RETURN"), cancellable = true)
    private void sorr$cabOutput(BlockState state, BlockGetter level, BlockPos pos, Direction direction, CallbackInfoReturnable<Integer> ci) {
        if (level.getBlockEntity(pos) instanceof StrippedCableBlockEntity cable && cable.getOrCreate() != null) {
            var network = cable.getOrCreate();
            var module = network.getCompiledModules().get(cable.boundModule);
            if (module != null) ci.setReturnValue(Math.clamp(
                    CabOutputAuthority.publishedSignal(module, cable.boundModule, ci.getReturnValueI()), 0, 15));
        }
    }
}
