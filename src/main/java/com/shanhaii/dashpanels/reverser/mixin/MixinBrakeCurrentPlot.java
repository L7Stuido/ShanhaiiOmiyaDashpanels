package com.shanhaii.dashpanels.reverser.mixin;

import cn.wanggong.railbrakes.data.DataSources;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=DataSources.class,remap=false)
public abstract class MixinBrakeCurrentPlot {
    @Redirect(method="channels",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),require=1)
    private static BlockEntity sorr$channels(Level level,BlockPos pos){return SableDashpanelsAccess.cableBlockEntity(level,pos);}
}
