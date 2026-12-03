package com.shanhaii.dashpanels.reverser.mixin;

import cn.wanggong.railbrakes.BpHosePicking;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClipContext.class)
public abstract class MixinHoseTrackOcclusion {
    @Shadow @Final private CollisionContext collisionContext;

    @Inject(method = "getBlockShape", at = @At("HEAD"), cancellable = true)
    private void sorr$pickHoseThroughTrackOutline(BlockState state, BlockGetter level, BlockPos pos,
                                                   CallbackInfoReturnable<VoxelShape> result) {
        if (collisionContext instanceof BpHosePicking.TrackOverlapContext && BpHosePicking.isTrack(state))
            result.setReturnValue(Shapes.empty());
    }
}
