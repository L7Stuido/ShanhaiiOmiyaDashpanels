package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import moth.boxxed.panels.api.panel.AbstractPanelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Direction;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;

public class TransparentWallPanelRenderer extends AbstractPanelRenderer<TransparentWallPanelBlockEntity> {
    @Override
    public void render(TransparentWallPanelBlockEntity panelBlockEntity, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource,
                       int packedLight, int packedOverlay) {
        Direction direction = panelBlockEntity.getBlockState().getValue(AbstractPanelBlock.FACING);
        poseStack.pushPose();
        poseStack.rotateAround(Axis.YP.rotationDegrees(direction.toYRot()
                + (direction.getAxis() == Direction.Axis.Z ? 0 : 180)), 0.5f, 0, 0.5f);
        this.renderModules(panelBlockEntity, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();
    }
}
