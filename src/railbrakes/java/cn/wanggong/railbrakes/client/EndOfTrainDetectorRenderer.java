package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Draws the EOT plate at its saved translation and extra yaw/pitch. */
public final class EndOfTrainDetectorRenderer implements BlockEntityRenderer<EndOfTrainDetectorBlockEntity> {
    private final BlockRenderDispatcher blockRenderer;

    public EndOfTrainDetectorRenderer(final BlockEntityRendererProvider.Context context) {
        this.blockRenderer = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(final EndOfTrainDetectorBlockEntity detector, final float partialTick, final PoseStack poseStack,
                       final MultiBufferSource buffers, final int light, final int overlay) {
        if (detector.getLevel() == null || !detector.getLevel().isClientSide()) return;
        final Vec3 offset = detector.positionOffset();
        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y, offset.z);
        poseStack.translate(0.5, 0.5, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(detector.yaw()));
        poseStack.mulPose(Axis.XP.rotationDegrees(detector.pitch()));
        poseStack.translate(-0.5, -0.5, -0.5);
        renderModelIgnoringRenderShape(detector.getBlockState(), poseStack, buffers, light, overlay);
        poseStack.popPose();
    }

    private void renderModelIgnoringRenderShape(final BlockState state, final PoseStack poseStack,
                                                final MultiBufferSource buffers, final int light,
                                                final int overlay) {
        final BakedModel model = blockRenderer.getBlockModel(state);
        final ModelData modelData = ModelData.EMPTY;
        final RandomSource random = RandomSource.create(42L);
        boolean rendered = false;
        for (final RenderType renderType : model.getRenderTypes(state, random, modelData)) {
            rendered = true;
            blockRenderer.getModelRenderer().renderModel(poseStack.last(),
                    buffers.getBuffer(RenderTypeHelper.getEntityRenderType(renderType, false)), state, model,
                    1.0F, 1.0F, 1.0F, light, overlay, modelData, renderType);
        }
        if (!rendered) {
            final RenderType renderType = RenderType.cutout();
            blockRenderer.getModelRenderer().renderModel(poseStack.last(),
                    buffers.getBuffer(RenderTypeHelper.getEntityRenderType(renderType, false)), state, model,
                    1.0F, 1.0F, 1.0F, light, overlay, modelData, renderType);
        }
    }

    @Override
    public AABB getRenderBoundingBox(final EndOfTrainDetectorBlockEntity detector) {
        return new AABB(detector.getBlockPos()).move(detector.positionOffset()).inflate(2.0);
    }
}
