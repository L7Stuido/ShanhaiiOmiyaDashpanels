package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.io.IMultiOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** Two-channel BC/BP or MR/AUI pressure meter. */
public final class DualPressureMeterModule extends ShellColoredModule implements IMultiOutput, IModuleLuaObject, NormalizedInstrument {
    public enum Variant {
        BC_BP("BC", "BP"),
        MR_AUI("MR", "AUI");

        private final String firstChannel;
        private final String secondChannel;

        Variant(String firstChannel, String secondChannel) {
            this.firstChannel = firstChannel;
            this.secondChannel = secondChannel;
        }
    }

    private static final float MAX_SWEEP = 270.0F;
    private static final float DIAL_CENTER_X = 1.0F / 16.0F;
    private static final float DIAL_CENTER_Y = 1.0F / 16.0F;
    private static final float DIAL_DEPTH = 0.25F / 16.0F;
    private static final float DIAL_PLACEMENT_OFFSET = 2.0F / 16.0F;
    private static final float DIAL_SURFACE_OFFSET = 0.05F / 16.0F;
    private static final float DIAL_HEIGHT_CORRECTION = -0.25F / 16.0F;
    private static final float GLOW_OFFSET = 0.01F / 16.0F;
    // Keep both needles below the centre square (whose top is at z=0.30 px).
    private static final float FIRST_NEEDLE_OFFSET = 0.005F / 16.0F;
    private static final float SECOND_NEEDLE_OFFSET = 0.01F / 16.0F;
    private static final float TEXT_OFFSET = 0.02F / 16.0F;
    private static final float GLOW_SCALE = 0.995F;

    private final Variant variant;
    private double firstSignal;
    private double secondSignal;
    private float lastRenderFirstSignal;
    private float renderFirstSignal;
    private float lastRenderSecondSignal;
    private float renderSecondSignal;

    private DualPressureMeterModule(ModuleType<?> type, Variant variant, int x, int y) {
        super(type, x, y);
        this.variant = variant;
    }

    public static DualPressureMeterModule bcBp(int x, int y) {
        return new DualPressureMeterModule(ReverserModules.BC_BP_PRESSURE_METER.get(), Variant.BC_BP, x, y);
    }

    public static DualPressureMeterModule mrAui(int x, int y) {
        return new DualPressureMeterModule(ReverserModules.MR_AUI_PRESSURE_METER.get(), Variant.MR_AUI, x, y);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!Double.isFinite(normalized)) return;
        double signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
        if (this.variant.firstChannel.equals(channel)) this.firstSignal = signal;
        else if (this.variant.secondChannel.equals(channel)) this.secondSignal = signal;
    }

    @Override
    public void setValues(BiConsumer<String, AnalogRunnable> consumer) {
        consumer.accept(this.variant.firstChannel, this::setFirstSignal);
        consumer.accept(this.variant.secondChannel, this::setSecondSignal);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderFirstSignal = this.renderFirstSignal;
        this.lastRenderSecondSignal = this.renderSecondSignal;
        this.renderFirstSignal = Mth.lerp(0.35F, this.renderFirstSignal, (float) this.firstSignal);
        this.renderSecondSignal = Mth.lerp(0.35F, this.renderSecondSignal, (float) this.secondSignal);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("first_signal", this.firstSignal);
        tag.putDouble("second_signal", this.secondSignal);
        tag.putFloat("render_first_signal", this.renderFirstSignal);
        tag.putFloat("last_render_first_signal", this.lastRenderFirstSignal);
        tag.putFloat("render_second_signal", this.renderSecondSignal);
        tag.putFloat("last_render_second_signal", this.lastRenderSecondSignal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.firstSignal = tag.contains("first_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("first_signal"), 0, 15)
                : Mth.clamp(tag.getInt("first_signal"), 0, 15);
        this.secondSignal = tag.contains("second_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("second_signal"), 0, 15)
                : Mth.clamp(tag.getInt("second_signal"), 0, 15);
        this.renderFirstSignal = tag.contains("render_first_signal")
                ? tag.getFloat("render_first_signal") : (float) this.firstSignal;
        this.lastRenderFirstSignal = tag.contains("last_render_first_signal")
                ? tag.getFloat("last_render_first_signal") : this.renderFirstSignal;
        this.renderSecondSignal = tag.contains("render_second_signal")
                ? tag.getFloat("render_second_signal") : (float) this.secondSignal;
        this.lastRenderSecondSignal = tag.contains("last_render_second_signal")
                ? tag.getFloat("last_render_second_signal") : this.renderSecondSignal;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        RenderType emissive = RenderType.eyes(InventoryMenu.BLOCK_ATLAS);
        poseStack.pushPose();
        poseStack.translate(0.0F, DIAL_DEPTH + DIAL_SURFACE_OFFSET + DIAL_HEIGHT_CORRECTION,
                DIAL_PLACEMENT_OFFSET);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        poseStack.rotateAround(Axis.ZP.rotationDegrees(180.0F), DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        shellModel(baseModel()).render(poseStack, RenderType.cutout(), packedLight);

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_OFFSET);
        poseStack.translate(DIAL_CENTER_X, DIAL_CENTER_Y, 0.0F);
        poseStack.scale(GLOW_SCALE, GLOW_SCALE, 1.0F);
        poseStack.translate(-DIAL_CENTER_X, -DIAL_CENTER_Y, 0.0F);
        glowModel().render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        glowModel().render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();

        // The source text is a zero-thickness layer. It is exported separately
        // and rendered just above the glow so the labels cannot be covered by
        // the dial surface or the emissive pass.
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, TEXT_OFFSET);
        shellModel(textModel()).render(poseStack, RenderType.cutout(), packedLight);
        poseStack.popPose();

        renderNeedle(poseStack, emissive, firstSignal(partialTick), FIRST_NEEDLE_OFFSET, packedLight, true);
        renderNeedle(poseStack, emissive, secondSignal(partialTick), SECOND_NEEDLE_OFFSET, packedLight, false);
        poseStack.popPose();
    }

    private void renderNeedle(PoseStack poseStack, RenderType emissive, float signal, float depthOffset,
                              int packedLight, boolean firstNeedle) {
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, depthOffset);
        poseStack.rotateAround(Axis.ZN.rotationDegrees(needleAngle(signal)),
                DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        moth.boxxed.panels.util.PreLoadedModel needle = pingModel(firstNeedle);
        needle.render(poseStack, RenderType.cutout(), firstNeedle ? LightTexture.FULL_BRIGHT : packedLight);
        if (firstNeedle) {
            needle.render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        }
        poseStack.popPose();
    }

    private float firstSignal(float partialTick) {
        return Mth.lerp(partialTick, this.lastRenderFirstSignal, this.renderFirstSignal);
    }

    private float secondSignal(float partialTick) {
        return Mth.lerp(partialTick, this.lastRenderSecondSignal, this.renderSecondSignal);
    }

    private float needleAngle(float signal) {
        return MAX_SWEEP * Mth.clamp(signal, 0.0F, 15.0F) / 15.0F;
    }

    private moth.boxxed.panels.util.PreLoadedModel baseModel() {
        return this.variant == Variant.BC_BP
                ? ReverserPreloadedModels.PRESSURE_BC_BP_BASE
                : ReverserPreloadedModels.PRESSURE_MR_AUI_BASE;
    }

    private moth.boxxed.panels.util.PreLoadedModel glowModel() {
        return this.variant == Variant.BC_BP
                ? ReverserPreloadedModels.PRESSURE_BC_BP_GLOW
                : ReverserPreloadedModels.PRESSURE_MR_AUI_GLOW;
    }

    private moth.boxxed.panels.util.PreLoadedModel textModel() {
        return this.variant == Variant.BC_BP
                ? ReverserPreloadedModels.PRESSURE_BC_BP_TEXT
                : ReverserPreloadedModels.PRESSURE_MR_AUI_TEXT;
    }

    private moth.boxxed.panels.util.PreLoadedModel pingModel(boolean firstNeedle) {
        return this.variant == Variant.BC_BP
                ? (firstNeedle ? ReverserPreloadedModels.PRESSURE_BC_BP_PING
                        : ReverserPreloadedModels.PRESSURE_BC_BP_PING_BLACK)
                : (firstNeedle ? ReverserPreloadedModels.PRESSURE_MR_AUI_PING
                        : ReverserPreloadedModels.PRESSURE_MR_AUI_PING_BLACK);
    }

    private void setFirstSignal(int signal) {
        this.firstSignal = Mth.clamp(signal, 0, 15);
    }

    private void setSecondSignal(int signal) {
        this.secondSignal = Mth.clamp(signal, 0, 15);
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
        consumer.accept("getFirstSignal", args -> this.firstSignal);
        consumer.accept("getSecondSignal", args -> this.secondSignal);
        consumer.accept("get" + this.variant.firstChannel + "Signal", args -> this.firstSignal);
        consumer.accept("get" + this.variant.secondChannel + "Signal", args -> this.secondSignal);
    }
}
