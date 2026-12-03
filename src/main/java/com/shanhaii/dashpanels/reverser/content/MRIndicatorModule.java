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
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A two-pixel MR indicator with a signal-controlled red emissive display. */
public final class MRIndicatorModule extends ShellColoredModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private static final float CENTER_X = 0.5F / 16.0F;
    private static final float CENTER_Y = 1.0F / 16.0F;
    private static final float FRONT_DEPTH = 0.25F / 16.0F;
    private static final float PANEL_PLACEMENT_Z = 2.0F / 16.0F;
    private static final float MODEL_SURFACE_OFFSET = -0.30F / 16.0F;
    // Leave raised lettering ahead of the glow; its off-state lens is inset separately.
    private static final float GLOW_LAYER_OFFSET = -0.02F / 16.0F;

    private double signal;

    public MRIndicatorModule(int x, int y) {
        super(ReverserModules.MR_INDICATOR.get(), x, y);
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
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("signal", this.signal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.signal = tag.contains("signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("signal"), 0, 15)
                : Mth.clamp(tag.getInt("signal"), 0, 15);
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(0.0F, FRONT_DEPTH + MODEL_SURFACE_OFFSET, PANEL_PLACEMENT_Z);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        poseStack.rotateAround(Axis.ZP.rotationDegrees(180.0F), CENTER_X, CENTER_Y, FRONT_DEPTH);

        shellModel(ReverserPreloadedModels.MR_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_LAYER_OFFSET);
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(
                ReverserPreloadedModels.MR_INDICATOR_GLOW_WHITE,shellModel(ReverserPreloadedModels.MR_INDICATOR_GLOW),
                poseStack,bufferSource,packedLight,
                com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,0,this.signal>0));
        poseStack.popPose();

        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 1, 0.35, 2);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 1, 2);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.signal);
        consumer.accept("getValue", args -> this.signal);
        consumer.accept("isActive", args -> this.signal > 0);
    }
}
