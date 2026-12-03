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

/** Two-channel VA/VV/AA indicator with vertically translating red bars. */
public final class DualIndicatorModule extends ShellColoredModule implements IMultiOutput, IModuleLuaObject, NormalizedInstrument {
    public enum Variant {
        // VA/VV were authored with the face direction reversed. Their needle
        // meshes already use the correct zero position, so only the static
        // dial layers are rotated.
        VA(true, false, true),
        VV(true, false, true),
        // AA's source mesh is reversed as a whole; keep that correction for
        // the needle and dial, but use the opposite travel direction.
        AA(true, true, false);

        private final boolean rotateDial;
        private final boolean rotateNeedle;
        private final boolean reverseNeedleTravel;

        Variant(boolean rotateDial, boolean rotateNeedle, boolean reverseNeedleTravel) {
            this.rotateDial = rotateDial;
            this.rotateNeedle = rotateNeedle;
            this.reverseNeedleTravel = reverseNeedleTravel;
        }
    }

    private static final float MODEL_CENTER_X = 1.0F / 16.0F;
    private static final float MODEL_CENTER_Z = 1.5F / 16.0F;
    private static final float MODEL_DEPTH = 0.25F / 16.0F;
    private static final float NEEDLE_TRAVEL = 2.5F / 16.0F;

    private final Variant variant;
    private double vSignal;
    private double aSignal;
    private float lastRenderVSignal;
    private float renderVSignal;
    private float lastRenderASignal;
    private float renderASignal;

    private DualIndicatorModule(ModuleType<?> type, Variant variant, int x, int y) {
        super(type, x, y);
        this.variant = variant;
    }

    public static DualIndicatorModule va(int x, int y) {
        return new DualIndicatorModule(ReverserModules.VA_INDICATOR.get(), Variant.VA, x, y);
    }

    public static DualIndicatorModule vv(int x, int y) {
        return new DualIndicatorModule(ReverserModules.VV_INDICATOR.get(), Variant.VV, x, y);
    }

    public static DualIndicatorModule aa(int x, int y) {
        return new DualIndicatorModule(ReverserModules.AA_INDICATOR.get(), Variant.AA, x, y);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!Double.isFinite(normalized)) return;
        double signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
        if ("Vping".equals(channel)) this.vSignal = signal;
        else if ("Aping".equals(channel)) this.aSignal = signal;
    }

    @Override
    public void setValues(BiConsumer<String, AnalogRunnable> consumer) {
        consumer.accept("Vping", this::setVSignal);
        consumer.accept("Aping", this::setASignal);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderVSignal = this.renderVSignal;
        this.lastRenderASignal = this.renderASignal;
        this.renderVSignal = Mth.lerp(0.35F, this.renderVSignal, (float) this.vSignal);
        this.renderASignal = Mth.lerp(0.35F, this.renderASignal, (float) this.aSignal);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("v_signal", this.vSignal);
        tag.putDouble("a_signal", this.aSignal);
        tag.putFloat("render_v_signal", this.renderVSignal);
        tag.putFloat("last_render_v_signal", this.lastRenderVSignal);
        tag.putFloat("render_a_signal", this.renderASignal);
        tag.putFloat("last_render_a_signal", this.lastRenderASignal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.vSignal = tag.contains("v_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("v_signal"), 0, 15)
                : Mth.clamp(tag.getInt("v_signal"), 0, 15);
        this.aSignal = tag.contains("a_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("a_signal"), 0, 15)
                : Mth.clamp(tag.getInt("a_signal"), 0, 15);
        this.renderVSignal = tag.contains("render_v_signal") ? tag.getFloat("render_v_signal") : (float) this.vSignal;
        this.lastRenderVSignal = tag.contains("last_render_v_signal")
                ? tag.getFloat("last_render_v_signal") : this.renderVSignal;
        this.renderASignal = tag.contains("render_a_signal") ? tag.getFloat("render_a_signal") : (float) this.aSignal;
        this.lastRenderASignal = tag.contains("last_render_a_signal")
                ? tag.getFloat("last_render_a_signal") : this.renderASignal;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        RenderType emissive = RenderType.eyes(InventoryMenu.BLOCK_ATLAS);
        poseStack.pushPose();
        poseStack.pushPose();
        if (this.variant.rotateDial) {
            poseStack.rotateAround(Axis.YP.rotationDegrees(180.0F), MODEL_CENTER_X, MODEL_DEPTH, MODEL_CENTER_Z);
        }
        shellModel(baseModel()).render(poseStack, RenderType.cutout(), packedLight);
        poseStack.pushPose();
        glowModel().render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        glowModel().render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();
        poseStack.popPose();

        renderNeedle(poseStack, emissive, vSignal(partialTick), true);
        renderNeedle(poseStack, emissive, aSignal(partialTick), false);
        poseStack.popPose();
    }

    private void renderNeedle(PoseStack poseStack, RenderType emissive, float signal, boolean voltage) {
        poseStack.pushPose();
        if (this.variant.rotateNeedle) {
            poseStack.rotateAround(Axis.YP.rotationDegrees(180.0F), MODEL_CENTER_X, MODEL_DEPTH, MODEL_CENTER_Z);
        }
        float travel = NEEDLE_TRAVEL * Mth.clamp(signal, 0.0F, 15.0F) / 15.0F;
        // The source needle meshes start at opposite ends of the three-pixel
        // scale. Move that zero position back into the dial before applying
        // the signal travel, accounting for AA's 180 degree mesh correction.
        float homeOffset = this.variant.rotateNeedle ? NEEDLE_TRAVEL : -NEEDLE_TRAVEL;
        poseStack.translate(0.0F, 0.0F, homeOffset
                + (this.variant.reverseNeedleTravel ? travel : -travel));
        (voltage ? vPingModel() : aPingModel()).render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        (voltage ? vPingModel() : aPingModel()).render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();
    }

    private float vSignal(float partialTick) {
        return Mth.lerp(partialTick, this.lastRenderVSignal, this.renderVSignal);
    }

    private float aSignal(float partialTick) {
        return Mth.lerp(partialTick, this.lastRenderASignal, this.renderASignal);
    }

    private moth.boxxed.panels.util.PreLoadedModel baseModel() {
        return switch (this.variant) {
            case VA -> ReverserPreloadedModels.VA_INDICATOR_BASE;
            case VV -> ReverserPreloadedModels.VV_INDICATOR_BASE;
            case AA -> ReverserPreloadedModels.AA_INDICATOR_BASE;
        };
    }

    private moth.boxxed.panels.util.PreLoadedModel glowModel() {
        return switch (this.variant) {
            case VA -> ReverserPreloadedModels.VA_INDICATOR_GLOW;
            case VV -> ReverserPreloadedModels.VV_INDICATOR_GLOW;
            case AA -> ReverserPreloadedModels.AA_INDICATOR_GLOW;
        };
    }

    private moth.boxxed.panels.util.PreLoadedModel vPingModel() {
        return switch (this.variant) {
            case VA -> ReverserPreloadedModels.VA_INDICATOR_VPING;
            case VV -> ReverserPreloadedModels.VV_INDICATOR_VPING;
            case AA -> ReverserPreloadedModels.AA_INDICATOR_VPING;
        };
    }

    private moth.boxxed.panels.util.PreLoadedModel aPingModel() {
        return switch (this.variant) {
            case VA -> ReverserPreloadedModels.VA_INDICATOR_APING;
            case VV -> ReverserPreloadedModels.VV_INDICATOR_APING;
            case AA -> ReverserPreloadedModels.AA_INDICATOR_APING;
        };
    }

    private void setVSignal(int signal) {
        this.vSignal = Mth.clamp(signal, 0, 15);
    }

    private void setASignal(int signal) {
        this.aSignal = Mth.clamp(signal, 0, 15);
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 2, 0.35, 3);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 2, 3);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getVSignal", args -> this.vSignal);
        consumer.accept("getASignal", args -> this.aSignal);
        consumer.accept("getVping", args -> this.vSignal);
        consumer.accept("getAping", args -> this.aSignal);
    }
}
