package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.consist.PlacementUndo;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLevelPlot.class, remap = false)
public abstract class MixinPlacementPlot implements PlacementUndo.ObservedPlot {
    @Inject(method = "onBlockChange", at = @At("HEAD"))
    private void omiya$observeBlocks(BlockPos pos, BlockState state, CallbackInfo ci) {
        PlacementUndo.blockChanged((ServerLevelPlot) (Object) this, pos, state);
    }
}
