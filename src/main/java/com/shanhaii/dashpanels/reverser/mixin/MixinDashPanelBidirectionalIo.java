package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.DashPanelBidirectionalIo;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Pseudo
@Mixin(value = DashPanelCableBridge.class, remap = false)
public abstract class MixinDashPanelBidirectionalIo {
    @Inject(method="getPanel",at=@At("HEAD"),cancellable=true)
    private static void sorr$currentPlot(Level level,BlockPos pos,CallbackInfoReturnable<moth.boxxed.panels.api.panel.AbstractPanelBlockEntity> ci){
        if(level!=null&&com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.isInServerSubLevel(level,pos)){
            var be=com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findServerSubLevelBlockEntity(level,pos);
            ci.setReturnValue(be instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel?panel:null);
        }
    }
    @Inject(method = "collectChannels", at = @At("HEAD"), cancellable = true)
    private static void shanhaii$bothDirections(Level level, BlockPos pos, String moduleFilter, boolean wantSources,
                                               CallbackInfoReturnable<List<String>> cir) {
        cir.setReturnValue(DashPanelBidirectionalIo.collect(level, pos, moduleFilter, wantSources));
    }
}
