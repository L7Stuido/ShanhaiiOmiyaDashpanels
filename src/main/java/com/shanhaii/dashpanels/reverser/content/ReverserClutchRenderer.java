package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.transmission.SplitShaftBlockEntity;
import com.simibubi.create.content.kinetics.transmission.SplitShaftRenderer;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create's stock split-shaft renderer defers both shaft ends to Flywheel whenever
 * visualization is available. This standalone block entity has no Create registry
 * visualizer, so retain Create's exact half-shaft render math without that deferral.
 */
public class ReverserClutchRenderer extends SplitShaftRenderer {
    public ReverserClutchRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(SplitShaftBlockEntity blockEntity, float partialTicks, PoseStack poseStack,
                              MultiBufferSource bufferSource, int light, int overlay) {
        BlockState state = blockEntity.getBlockState();
        Direction.Axis axis = ((IRotate) state.getBlock()).getRotationAxis(state);
        float time = AnimationTickHolder.getRenderTime(blockEntity.getLevel());
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.solid());

        for (Direction face : Iterate.directions) {
            if (face.getAxis() != axis) {
                continue;
            }
            float angle = (time * blockEntity.getSpeed() * 3.0F / 10.0F) % 360.0F;
            angle *= blockEntity.getRotationSpeedModifier(face);
            angle += getRotationOffsetForPosition(blockEntity, blockEntity.getBlockPos(), axis);
            angle = angle / 180.0F * (float) Math.PI;

            SuperByteBuffer shaft = CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, state, face);
            kineticRotationTransform(shaft, blockEntity, axis, angle, light)
                    .renderInto(poseStack, consumer);
        }
    }
}
