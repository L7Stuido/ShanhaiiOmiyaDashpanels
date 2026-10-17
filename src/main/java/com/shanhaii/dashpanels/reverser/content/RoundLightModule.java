package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleType;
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
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A one-pixel signal lamp that is invisible while its input is zero. */
public final class RoundLightModule extends TransformableModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private final boolean white;
    private double signal;

    private RoundLightModule(ModuleType<?> type, boolean white, int x, int y) {
        super(type, x, y);
        this.white = white;
    }

    public static RoundLightModule red(int x, int y) {
        return new RoundLightModule(
                ReverserModules.ROUND_RED_LIGHT.get(),
                false,
                x,
                y
        );
    }

    public static RoundLightModule white(int x, int y) {
        return new RoundLightModule(
                ReverserModules.ROUND_WHITE_LIGHT.get(),
                true,
                x,
                y
        );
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
        if (this.signal <= 0) {
            return;
        }

        if (this.white) {
            ReverserPreloadedModels.ROUND_WHITE_LIGHTS.render(
                    poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
            ReverserPreloadedModels.ROUND_WHITE_LIGHTS.render(
                    poseStack, RenderType.eyes(InventoryMenu.BLOCK_ATLAS), LightTexture.FULL_BRIGHT);
        } else {
            ReverserPreloadedModels.ROUND_RED_LIGHTS.render(
                    poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
            ReverserPreloadedModels.ROUND_RED_LIGHTS.render(
                    poseStack, RenderType.eyes(InventoryMenu.BLOCK_ATLAS), LightTexture.FULL_BRIGHT);
        }
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 1, 0.25, 1);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 1, 1);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.signal);
        consumer.accept("getValue", args -> this.signal);
        consumer.accept("isActive", args -> this.signal > 0);
    }
}
