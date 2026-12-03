package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes ordinary Dashpanels block interactions resolve panel entities in Sable plots. */
@Mixin(AbstractPanelBlock.class)
public abstract class MixinAbstractPanelBlock {
    protected net.minecraft.world.level.block.RenderShape getRenderShape(net.minecraft.world.level.block.state.BlockState state) {
        return com.shanhaii.dashpanels.reverser.content.PanelGeometry.supported(state)?net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED:net.minecraft.world.level.block.RenderShape.MODEL;
    }
    @Inject(method = "getBlockEntity", at = @At("HEAD"), cancellable = true)
    private void shanhaii$findPlotPanel(Level level, BlockPos pos,
                                        CallbackInfoReturnable<AbstractPanelBlockEntity> cir) {
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, pos);
        if (blockEntity instanceof AbstractPanelBlockEntity panelBlockEntity) {
            cir.setReturnValue(panelBlockEntity);
        }
    }
}
