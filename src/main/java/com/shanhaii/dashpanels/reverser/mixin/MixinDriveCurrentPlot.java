package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** A recycled plot must not validate new cable channels against a stale world chunk. */
@Mixin(value=CableNetworkManager.class,remap=false)
public abstract class MixinDriveCurrentPlot {
    @Redirect(method="*",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),require=1)
    private static BlockState sorr$state(Level level,BlockPos pos){return SableDashpanelsAccess.cableBlockState(level,pos);}
    @Redirect(method="*",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),require=0)
    private static BlockEntity sorr$entity(Level level,BlockPos pos){return SableDashpanelsAccess.cableBlockEntity(level,pos);}
}
