package com.shanhaii.dashpanels.reverser.mixin;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Player.class)
public class MixinPanelInteractionReach {
    @Inject(method="canInteractWithBlock",at=@At("RETURN"),cancellable=true)
    private void reach(BlockPos pos,double padding,CallbackInfoReturnable<Boolean> cir){
        if(cir.getReturnValueZ())return;var player=(Player)(Object)this;
        var pantograph=SableDashpanelsAccess.findBlockEntity(player.level(),pos);
        if(pantograph instanceof com.shanhaii.omiyadashpanels.pantograph.PantographOffsetAccess&&com.shanhaii.omiyadashpanels.pantograph.PantographOffsets.withinReach(player,pantograph,padding)){cir.setReturnValue(true);return;}
        if(SableDashpanelsAccess.findBlockEntity(player.level(),pos) instanceof AbstractPanelBlockEntity panel&&PanelGeometry.supported(panel.getBlockState())&&PanelGeometry.withinReach(player,panel,padding))cir.setReturnValue(true);
    }
}
