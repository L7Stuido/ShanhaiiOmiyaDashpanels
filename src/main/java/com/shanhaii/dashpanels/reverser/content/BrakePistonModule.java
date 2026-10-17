package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/**
 * Air brake cylinder instrument driven by a 0-15 analog signal.
 *
 * Uses the right-facing Blockbench model.
 */
public class BrakePistonModule extends TransformableModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private static final float MAX_GEAR_TRAVEL = 2.0F / 16.0F;
    private static final float MAX_VALVE_ANGLE = 22.5F;
    private static final float VALVE_PIVOT_X = 12.25F / 16.0F;
    private static final float VALVE_PIVOT_Y = -0.75F / 16.0F;
    private static final float VALVE_PIVOT_Z = 0.0F;
    private double signal;
    private float lastRenderSignal;
    private float renderSignal;

    public BrakePistonModule(int x, int y) {
        super(ReverserModules.BRAKEPISTON_RIGHT.get(), x, y);
    }

    @Override
    public void setAnalog(int signal) {
        this.signal = Mth.clamp(signal, 0, 15);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!"".equals(channel) || !Double.isFinite(normalized)) return;
        this.signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderSignal = this.renderSignal;
        this.renderSignal = Mth.lerp(0.35F, this.renderSignal, (float) this.signal);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("signal", this.signal);
        tag.putFloat("render_signal", this.renderSignal);
        tag.putFloat("last_render_signal", this.lastRenderSignal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.signal = tag.contains("signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("signal"), 0, 15)
                : Mth.clamp(tag.getInt("signal"), 0, 15);
        this.renderSignal = tag.contains("render_signal") ? tag.getFloat("render_signal") : (float) this.signal;
        this.lastRenderSignal = tag.contains("last_render_signal")
                ? tag.getFloat("last_render_signal") : this.renderSignal;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        final float displayedSignal = Mth.clamp(
                Mth.lerp(partialTick, this.lastRenderSignal, this.renderSignal), 0.0F, 15.0F);
        final float progress = displayedSignal / 15.0F;

        poseStack.pushPose();
        ReverserPreloadedModels.BRAKEPISTON_BASE.render(poseStack, RenderType.cutout(), packedLight);

        poseStack.pushPose();
        poseStack.translate(MAX_GEAR_TRAVEL * progress, 0.0F, 0.0F);
        ReverserPreloadedModels.BRAKEPISTON_GEAR.render(poseStack, RenderType.cutout(), packedLight);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.rotateAround(Axis.YP.rotationDegrees(MAX_VALVE_ANGLE * progress),
                VALVE_PIVOT_X, VALVE_PIVOT_Y, VALVE_PIVOT_Z);
        ReverserPreloadedModels.BRAKEPISTON_VALVE.render(poseStack, RenderType.cutout(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 9, 5, 5);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 9, 5);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.signal);
        consumer.accept("getValue", args -> this.signal);
    }
}
