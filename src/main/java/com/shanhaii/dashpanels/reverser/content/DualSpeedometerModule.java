package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/**
 * A two-channel test instrument for DriveBySable. Each named output receives an
 * independent 0-15 signal and drives one needle over the standard 270 degree dial.
 */
public class DualSpeedometerModule extends ShellColoredModule implements IMultiOutput, IModuleLuaObject, NormalizedInstrument {
    public static final String LEAD_BP = "lead_bp";
    public static final String EOT_BP = "eot_bp";
    public static final String RED_NEEDLE_CHANNEL = "red_needle";
    public static final String BLACK_NEEDLE_CHANNEL = "black_needle";

    private static final float MAX_SWEEP = 270.0F;
    private static final float DIAL_CENTER_X = 1.0F / 16.0F;
    private static final float DIAL_CENTER_Y = 1.0F / 16.0F;
    private static final float DIAL_DEPTH = 0.25F / 16.0F;
    private static final float DIAL_PLACEMENT_OFFSET = 2.0F / 16.0F;
    private static final float DIAL_SURFACE_OFFSET = 0.05F / 16.0F;
    private static final float DIAL_HEIGHT_CORRECTION = -0.25F / 16.0F;
    private static final float GLOW_OFFSET = 0.01F / 16.0F;
    private static final float RED_NEEDLE_OFFSET = 0.02F / 16.0F;
    private static final float BLACK_NEEDLE_OFFSET = 0.04F / 16.0F;

    private double redSignal;
    private double blackSignal;
    private float lastRenderRedSignal;
    private float renderRedSignal;
    private float lastRenderBlackSignal;
    private float renderBlackSignal;

    public DualSpeedometerModule(int x, int y) {
        super(ReverserModules.DUAL_SPEEDMETER.get(), x, y);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!Double.isFinite(normalized)) return;
        double signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
        if (LEAD_BP.equals(channel) || RED_NEEDLE_CHANNEL.equals(channel)) this.redSignal = signal;
        else if (EOT_BP.equals(channel) || BLACK_NEEDLE_CHANNEL.equals(channel)) this.blackSignal = signal;
    }

    @Override
    public void setValues(BiConsumer<String, AnalogRunnable> consumer) {
        consumer.accept(LEAD_BP, this::setRedSignal);
        consumer.accept(EOT_BP, this::setBlackSignal);
        consumer.accept(RED_NEEDLE_CHANNEL, this::setRedSignal);
        consumer.accept(BLACK_NEEDLE_CHANNEL, this::setBlackSignal);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderRedSignal = this.renderRedSignal;
        this.lastRenderBlackSignal = this.renderBlackSignal;
        this.renderRedSignal = Mth.lerp(0.35F, this.renderRedSignal, (float) this.redSignal);
        this.renderBlackSignal = Mth.lerp(0.35F, this.renderBlackSignal, (float) this.blackSignal);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("red_signal", this.redSignal);
        tag.putDouble("black_signal", this.blackSignal);
        tag.putFloat("render_red_signal", this.renderRedSignal);
        tag.putFloat("last_render_red_signal", this.lastRenderRedSignal);
        tag.putFloat("render_black_signal", this.renderBlackSignal);
        tag.putFloat("last_render_black_signal", this.lastRenderBlackSignal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.redSignal = tag.contains("red_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("red_signal"), 0, 15)
                : Mth.clamp(tag.getInt("red_signal"), 0, 15);
        this.blackSignal = tag.contains("black_signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("black_signal"), 0, 15)
                : Mth.clamp(tag.getInt("black_signal"), 0, 15);
        this.renderRedSignal = tag.contains("render_red_signal")
                ? tag.getFloat("render_red_signal") : (float) this.redSignal;
        this.lastRenderRedSignal = tag.contains("last_render_red_signal")
                ? tag.getFloat("last_render_red_signal") : this.renderRedSignal;
        this.renderBlackSignal = tag.contains("render_black_signal")
                ? tag.getFloat("render_black_signal") : (float) this.blackSignal;
        this.lastRenderBlackSignal = tag.contains("last_render_black_signal")
                ? tag.getFloat("last_render_black_signal") : this.renderBlackSignal;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        RenderType instrumentEmissive = RenderType.eyes(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
        poseStack.pushPose();
        poseStack.translate(0.0F, DIAL_DEPTH + DIAL_SURFACE_OFFSET + DIAL_HEIGHT_CORRECTION,
                DIAL_PLACEMENT_OFFSET);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        poseStack.rotateAround(Axis.ZP.rotationDegrees(180.0F), DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        shellModel(ReverserPreloadedModels.SPEEDMETER_BASE).render(poseStack, RenderType.cutout(), packedLight);

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_OFFSET);
        ReverserPreloadedModels.SPEEDMETER_BASE_GLOW.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        ReverserPreloadedModels.SPEEDMETER_BASE_GLOW.render(poseStack, instrumentEmissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, RED_NEEDLE_OFFSET);
        poseStack.rotateAround(Axis.ZN.rotationDegrees(this.needleAngle(
                        Mth.lerp(partialTick, this.lastRenderRedSignal, this.renderRedSignal))),
                DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        ReverserPreloadedModels.SPEEDMETER_PING.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        ReverserPreloadedModels.SPEEDMETER_PING.render(poseStack, instrumentEmissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();

        // Rendered after and 0.02 pixels closer to the viewer than the red needle.
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, BLACK_NEEDLE_OFFSET);
        poseStack.rotateAround(Axis.ZN.rotationDegrees(this.needleAngle(
                        Mth.lerp(partialTick, this.lastRenderBlackSignal, this.renderBlackSignal))),
                DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        ReverserPreloadedModels.SPEEDMETER_PING_BLACK.render(poseStack, RenderType.cutout(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 2, 0.3, 2);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 2, 2);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getLeadBp", args -> this.redSignal);
        consumer.accept("getEotBp", args -> this.blackSignal);
        consumer.accept("getRedSignal", args -> this.redSignal);
        consumer.accept("getBlackSignal", args -> this.blackSignal);
    }

    private void setRedSignal(int signal) {
        this.redSignal = Mth.clamp(signal, 0, 15);
    }

    private void setBlackSignal(int signal) {
        this.blackSignal = Mth.clamp(signal, 0, 15);
    }

    private float needleAngle(float signal) {
        return MAX_SWEEP * Mth.clamp(signal, 0.0F, 15.0F) / 15.0F;
    }
}
