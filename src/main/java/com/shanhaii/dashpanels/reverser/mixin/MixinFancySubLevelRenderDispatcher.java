package com.shanhaii.dashpanels.reverser.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ryanhcode.sable.mixinterface.BlockEntityRenderDispatcherExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.render.SubLevelRenderData;
import dev.ryanhcode.sable.sublevel.render.dispatcher.FancySubLevelRenderDispatcher;
import dev.ryanhcode.sable.sublevel.render.dispatcher.SubLevelRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sable 2.0.3's Fancy renderer draws block meshes but leaves its block-entity
 * render pass empty. Dashpanels draws every module from the panel's block
 * entity renderer, so render those block entities with Sable's pose here.
 */
@Mixin(value = FancySubLevelRenderDispatcher.class, remap = false)
public abstract class MixinFancySubLevelRenderDispatcher {
    @Inject(method = "renderBlockEntities", at = @At("HEAD"), cancellable = true)
    private void shanhaii$renderBlockEntities(Iterable<ClientSubLevel> subLevels,
                                              SubLevelRenderDispatcher.BlockEntityRenderer blockEntityRenderer,
                                              double cameraX,
                                              double cameraY,
                                              double cameraZ,
                                              float partialTick,
                                              CallbackInfo ci) {
        BlockEntityRenderDispatcherExtension dispatcher;
        try {
            dispatcher = (BlockEntityRenderDispatcherExtension) blockEntityRenderer.getBlockEntityRenderDispatcher();
        } catch (ClassCastException ignored) {
            return;
        }

        Vector3d chunkOffset = new Vector3d();
        Vector3f localCamera = new Vector3f();
        Matrix4f transform = new Matrix4f();
        Matrix4f inverseTransform = new Matrix4f();

        try {
            for (ClientSubLevel subLevel : subLevels) {
                SubLevelRenderData renderData = subLevel.getRenderData();
                if (renderData == null) {
                    continue;
                }

                renderData.getChunkOffset(chunkOffset);
                renderData.getTransformation(cameraX, cameraY, cameraZ, transform);
                transform.invert(inverseTransform).transformPosition(localCamera.set(0.0f, 0.0f, 0.0f));
                dispatcher.sable$setCameraPosition(new Vec3(
                        localCamera.x - chunkOffset.x,
                        localCamera.y - chunkOffset.y,
                        localCamera.z - chunkOffset.z
                ));

                PoseStack poseStack = new PoseStack();
                poseStack.mulPose(transform);

                for (PlotChunkHolder holder : subLevel.getPlot().getLoadedChunks()) {
                    for (BlockEntity blockEntity : holder.getChunk().getBlockEntities().values()) {
                        blockEntityRenderer.renderSingleBE(
                                blockEntity,
                                poseStack,
                                partialTick,
                                -chunkOffset.x,
                                -chunkOffset.y,
                                -chunkOffset.z
                        );
                    }
                }
            }
        } finally {
            dispatcher.sable$setCameraPosition(null);
        }

        ci.cancel();
    }
}
