package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.client.PanelPicking;
import dev.ryanhcode.sable.companion.SableCompanion;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.PanelModulesHitHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Return a canonical panel hit to vanilla placement, while choosing it at the displayed position. */
// TAIL callbacks are emitted in reverse priority order. Run after Dashpanels' 1000
// callback, which replaces precise hits with the logical block centre.
@Mixin(value=GameRenderer.class,priority=1100)
public class MixinPanelPicking {
    @Inject(method="pick",at=@At("TAIL"))
    private void sorr$pick(float partial,CallbackInfo ci) {
        var mc=Minecraft.getInstance();var player=mc.player;if(player==null)return;
        var eye=SableCompanion.INSTANCE.getEyePositionInterpolated(player,partial);var view=player.getViewVector(partial);
        var result=mc.hitResult;
        // Dashpanels' original picker returns the logical block centre. Recompute it here.
        if(result instanceof BlockHitResult b && com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(player.level(),b.getBlockPos()) instanceof AbstractPanelBlockEntity)
            result=PanelPicking.clipOccluders(player,eye,eye.add(view.scale(player.blockInteractionRange())));
        double best=result==null||result.getType()==HitResult.Type.MISS?Double.POSITIVE_INFINITY:
                SableCompanion.INSTANCE.distanceSquaredWithSubLevels(player.level(),eye,result.getLocation());
        boolean placing=PlacementManager.isMovingModule() || moth.boxxed.panels.api.module.ModuleType.isRegisteredModule(player.getMainHandItem().getItem());
        boolean editing = !placing && player.getMainHandItem().is(moth.boxxed.panels.index.PanelTags.Items.WRENCH)
                && !player.isShiftKeyDown() && !mc.options.keyShift.isDown() && !net.minecraft.client.gui.screens.Screen.hasControlDown();
        double nearestCab = Double.POSITIVE_INFINITY;
        BlockHitResult cab = null;
        double nearestEditable = best;
        BlockHitResult editablePanel = null;
        var candidates=new java.util.HashSet<>(PanelModulesHitHandler.getNear());
        // Newly placed panels may not have received their first client tick yet.
        if(mc.hitResult instanceof BlockHitResult b && com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(player.level(),b.getBlockPos()) instanceof AbstractPanelBlockEntity p)
            candidates.add(p);
        for(var panel:candidates) {
            if(panel.isRemoved())continue;
            var ray=PanelPicking.ray(panel,eye,view,partial);
            var hit=PanelGeometry.clip(panel.getBlockState().getShape(panel.getLevel(),panel.getBlockPos()),PanelGeometry.body(panel),ray.eye(),ray.end());
            if(hit!=null&&hit.distanceSquared()<=best+1e-7){best=hit.distanceSquared();result=new BlockHitResult(hit.local().add(Vec3.atLowerCornerOf(panel.getBlockPos())),hit.face(),panel.getBlockPos(),false);}
            if(placing)continue;
            for(var module:panel.getModules().values()) {
                if(PlacementManager.isMovingModule(module))continue;
                var m=PanelGeometry.clip(PanelPicking.target(module),PanelGeometry.shape(module),ray.eye(),ray.end());
                if (m != null && !editing && m.distanceSquared() < nearestCab && !(result instanceof EntityHitResult)
                        && PanelPicking.cabClear(module,eye,eye.add(view.scale(Math.sqrt(m.distanceSquared()))))) {
                    nearestCab = m.distanceSquared();
                    cab = new BlockHitResult(panel.getBlockPos().getCenter(),Direction.UP,panel.getBlockPos(),false);
                }
                // A panel face may cover a recessed instrument. Ordinary blocks and entities still stop the pick.
                if (editing && m != null && m.distanceSquared() < nearestEditable) {
                    nearestEditable = m.distanceSquared();
                    editablePanel = new BlockHitResult(panel.getBlockPos().getCenter(),Direction.UP,panel.getBlockPos(),false);
                }
                if(m!=null&&m.distanceSquared()<best){best=m.distanceSquared();result=new BlockHitResult(panel.getBlockPos().getCenter(),Direction.UP,panel.getBlockPos(),false);}
            }
        }
        if (cab != null) result = cab;
        mc.hitResult=editablePanel != null ? editablePanel : result;
    }
}
