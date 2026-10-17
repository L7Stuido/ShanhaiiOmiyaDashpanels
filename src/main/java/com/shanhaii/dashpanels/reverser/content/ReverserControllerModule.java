package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

public class ReverserControllerModule extends TransformableModule implements IInput, IModuleLuaObject {
    private static final float REVERSE_ANGLE = -55.0F;
    private static final float FORWARD_ANGLE = 55.0F;
    private static final float PIVOT_X = 0.5F / 16.0F;
    private static final float PIVOT_Y = 0.5F / 16.0F;
    private static final float PIVOT_Z = 2.5F / 16.0F;

    private boolean forward;
    private float lastRenderAngle = REVERSE_ANGLE;
    private float renderAngle = REVERSE_ANGLE;

    public ReverserControllerModule(int x, int y) {
        super(ReverserModules.REVERSER_CONTROLLER.get(), x, y);
    }

    @Override
    public InteractionResult onUse(Level level, Player player) {
        if (!level.isClientSide) {
            this.setForward(!this.forward);
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
            float pitch = this.forward ? 0.65F : 0.5F;
            level.playSound(null, this.getParentPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.18F, pitch);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.targetAngle());
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("forward", this.forward);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.forward = tag.getBoolean("forward");
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetAngle();
        this.lastRenderAngle = tag.contains("last_render_angle") ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        ReverserPreloadedModels.REVERSER_BASE.render(poseStack, RenderType.solid(), packedLight);

        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                PIVOT_X,
                PIVOT_Y,
                PIVOT_Z
        );
        ReverserPreloadedModels.REVERSER_CONTROLLER.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
    }

    @Override
    public void renderOutline(ModuleHitResult hitResult, PoseStack poseStack, MultiBufferSource bufferSource, float partialTick, int color) {
        super.renderOutline(hitResult, poseStack, bufferSource, partialTick, color);
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 2, 5);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 5);
    }

    @Override
    public int getAnalog() {
        return this.forward ? 15 : 0;
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getState", args -> this.forward);
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("setState", args -> {
            if (args.count() != 1) {
                return false;
            }
            if (args.get(0) instanceof Boolean value) {
                this.setForward(value);
                this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                return true;
            }
            return false;
        });
    }

    private void setForward(boolean forward) {
        this.forward = forward;
    }

    private float targetAngle() {
        return this.forward ? FORWARD_ANGLE : REVERSE_ANGLE;
    }
}
