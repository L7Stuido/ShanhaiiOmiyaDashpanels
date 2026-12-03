package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import edn.lakeopossmc.drivebysable.util.CableOutlineBox;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Drive's cable attachment and selection box use the same geometry as rendering and server picking. */
@Pseudo
@Mixin(targets="edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelModuleGeometry",remap=false)
public abstract class MixinDrivePanelGeometry {
    @Inject(method="boxFor",at=@At("HEAD"),cancellable=true,require=0)
    private static void sorr$geometry(AbstractPanelBlockEntity panel,Module module,BlockPos pos,CallbackInfoReturnable<CableOutlineBox> ci){
        if(!PanelGeometry.supported(panel.getBlockState())||module.getVoxelShape().isEmpty())return;
        ci.setReturnValue(CableOutlineBox.of(module.getVoxelShape().bounds(),PanelGeometry.shape(module),Vec3.atLowerCornerOf(pos)));
    }
}
