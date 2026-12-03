package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.client.PanelPicking;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scoped to the panel picker's occluder pass, including Sable's reconstructed plot contexts. */
@Mixin(ClipContext.class)
public abstract class MixinPanelOcclusionClip {
    @Inject(method = "getBlockShape", at = @At("HEAD"), cancellable = true)
    private void sorr$skipPanelAnchor(BlockState state, BlockGetter level, BlockPos pos,
                                     CallbackInfoReturnable<VoxelShape> cir) {
        if (PanelPicking.ignoresPanelAnchors() && PanelGeometry.supported(state))
            cir.setReturnValue(Shapes.empty());
    }
}
