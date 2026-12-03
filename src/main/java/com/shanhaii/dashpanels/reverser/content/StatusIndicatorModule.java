package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.module.ModuleType;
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

/** Shared red/white 1x2 status-indicator behavior for the railway abbreviations. */
public final class StatusIndicatorModule extends ShellColoredModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private enum Variant {
        BD,
        BP,
        DC,
        EB,
        FD,
        HB,
        AC,
        BC
    }

    private static final float CENTER_X = 0.5F / 16.0F;
    private static final float CENTER_Y = 1.0F / 16.0F;
    private static final float FRONT_DEPTH = 0.25F / 16.0F;
    private static final float PANEL_PLACEMENT_Z = 2.0F / 16.0F;
    private static final float MODEL_SURFACE_OFFSET = -0.30F / 16.0F;
    // Leave raised lettering ahead of the glow; its off-state lens is inset separately.
    private static final float GLOW_LAYER_OFFSET = -0.02F / 16.0F;

    private final Variant variant;
    private double signal;

    private StatusIndicatorModule(ModuleType<?> type, Variant variant, int x, int y) {
        super(type, x, y);
        this.variant = variant;
    }

    public static StatusIndicatorModule bd(int x, int y) {
        return create(ReverserModules.BD_INDICATOR.get(), Variant.BD, x, y);
    }

    public static StatusIndicatorModule bp(int x, int y) {
        return create(ReverserModules.BP_INDICATOR.get(), Variant.BP, x, y);
    }

    public static StatusIndicatorModule dc(int x, int y) {
        return create(ReverserModules.DC_INDICATOR.get(), Variant.DC, x, y);
    }

    public static StatusIndicatorModule eb(int x, int y) {
        return create(ReverserModules.EB_INDICATOR.get(), Variant.EB, x, y);
    }

    public static StatusIndicatorModule fd(int x, int y) {
        return create(ReverserModules.FD_INDICATOR.get(), Variant.FD, x, y);
    }

    public static StatusIndicatorModule hb(int x, int y) {
        return create(ReverserModules.HB_INDICATOR.get(), Variant.HB, x, y);
    }

    public static StatusIndicatorModule ac(int x, int y) {
        return create(ReverserModules.AC_INDICATOR.get(), Variant.AC, x, y);
    }

    public static StatusIndicatorModule bc(int x, int y) {
        return create(ReverserModules.BC_INDICATOR.get(), Variant.BC, x, y);
    }

    private static StatusIndicatorModule create(ModuleType<?> type, Variant variant, int x, int y) {
        return new StatusIndicatorModule(type, variant, x, y);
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

        renderBaseModel(poseStack, packedLight);

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_LAYER_OFFSET);
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(
                ReverserPreloadedModels.MR_INDICATOR_GLOW_WHITE,shellModel(ReverserPreloadedModels.MR_INDICATOR_GLOW),
                poseStack,bufferSource,packedLight,
                com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,0,isLit()));
        poseStack.popPose();
        poseStack.popPose();
    }

    private void renderBaseModel(PoseStack poseStack, int packedLight) {
        switch (this.variant) {
            case BD -> shellModel(ReverserPreloadedModels.BD_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case BP -> shellModel(ReverserPreloadedModels.BP_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case DC -> shellModel(ReverserPreloadedModels.DC_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case EB -> shellModel(ReverserPreloadedModels.EB_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case FD -> shellModel(ReverserPreloadedModels.FD_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case HB -> shellModel(ReverserPreloadedModels.HB_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case AC -> shellModel(ReverserPreloadedModels.AC_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
            case BC -> shellModel(ReverserPreloadedModels.BC_INDICATOR_BASE).render(poseStack, RenderType.cutout(), packedLight);
        }
    }

    /** EB is a full-signal warning lamp; every other status lamp uses any nonzero signal. */
    private boolean isLit() {
        return this.variant == Variant.EB ? this.signal == 15 : this.signal > 0;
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
        consumer.accept("isActive", args -> this.isLit());
    }
}
