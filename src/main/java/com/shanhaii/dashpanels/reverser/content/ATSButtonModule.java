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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** One-shot ATS confirm/stop button with a 15 redstone pulse. */
public final class ATSButtonModule extends ShellColoredModule implements IInput, IModuleLuaObject {
    private static final float PRESS_DISTANCE = 0.05F / 16.0F;
    private static final float MODEL_CENTER_X = 1.0F / 16.0F;
    private static final float MODEL_CENTER_Z = 1.0F / 16.0F;
    private final boolean confirmer;
    private int pulseTicks;

    private ATSButtonModule(boolean confirmer, int x, int y) {
        super(confirmer ? ReverserModules.ATS_CONFIRM.get() : ReverserModules.ATS_STOP.get(), x, y);
        this.confirmer = confirmer;
    }

    public static ATSButtonModule confirmer(int x, int y) {
        return new ATSButtonModule(true, x, y);
    }

    public static ATSButtonModule stop(int x, int y) {
        return new ATSButtonModule(false, x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (hitResult.location().x() < 0.25 / 16.0 || hitResult.location().x() > 1.75 / 16.0
                || hitResult.location().z() < 0.25 / 16.0 || hitResult.location().z() > 1.75 / 16.0) {
            return InteractionResult.PASS;
        }
        this.pulseTicks = 2;
        if (!level.isClientSide()) {
            level.playSound(null, this.getParentPos(), SoundEvents.STONE_BUTTON_CLICK_ON,
                    SoundSource.BLOCKS, 0.2F, confirmer ? 1.0F : 0.8F);
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        if (pulseTicks > 0 && --pulseTicks == 0 && !level.isClientSide()) {
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
        }
    }

    void setRemotePressed(boolean pressed) { this.pulseTicks = pressed ? 2 : 0; }

    @Override
    public int getAnalog() {
        return pulseTicks > 0 ? 15 : 0;
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("pulse_ticks", pulseTicks);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        pulseTicks = Math.clamp(tag.getInt("pulse_ticks"), 0, 2);
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        // Flip the source-facing side in its original XY plane, then lay it flat.
        poseStack.rotateAround(Axis.YP.rotationDegrees(180.0F), MODEL_CENTER_X, MODEL_CENTER_Z, 0.0F);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        shellModel(confirmer ? ReverserPreloadedModels.ATS_CONFIRM_BASE : ReverserPreloadedModels.ATS_STOP_BASE)
                .render(poseStack, RenderType.solid(), packedLight);
        poseStack.pushPose();
        if (pulseTicks > 0) {
            poseStack.translate(0.0F, 0.0F, -PRESS_DISTANCE);
        }
        (confirmer ? ReverserPreloadedModels.ATS_CONFIRM_BUTTON : ReverserPreloadedModels.ATS_STOP_BUTTON)
                .render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 2, 0.35, 2);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 2, 2);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.getAnalog());
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("isPressed", args -> this.pulseTicks > 0);
    }
}
