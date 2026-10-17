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
import net.minecraft.Util;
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

/** 4x4 red rotor lamp. Beams spin at 1 Hz only while analog is live. */
public final class RedRotorLightModule extends TransformableModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private static final float SPIN_CENTER_X = 2.0F / 16.0F;
    private static final float SPIN_CENTER_Y = 3.0F / 16.0F;
    private static final float SPIN_CENTER_Z = 2.0F / 16.0F;
    private static final float DEGREES_PER_MILLISECOND = 0.36F;

    private double signal;

    public RedRotorLightModule(int x, int y) {
        super(ReverserModules.RED_ROTOR_LIGHT.get(), x, y);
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
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        ReverserPreloadedModels.RED_ROTOR_STAND.render(poseStack, RenderType.cutout(), packedLight);
        ReverserPreloadedModels.RED_ROTOR_SHADE.render(poseStack,
                RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS), packedLight);
        boolean lit = this.signal > 0;
        if (lit) {
            ReverserPreloadedModels.RED_ROTOR_CORE.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
            ReverserPreloadedModels.RED_ROTOR_CORE.render(poseStack, RenderType.eyes(InventoryMenu.BLOCK_ATLAS),
                    LightTexture.FULL_BRIGHT);
            poseStack.rotateAround(Axis.YP.rotationDegrees(clientSpinAngle()), SPIN_CENTER_X, SPIN_CENTER_Y, SPIN_CENTER_Z);
            ReverserPreloadedModels.RED_ROTOR_BEAM.render(poseStack, RenderType.translucent(), LightTexture.FULL_BRIGHT);
        } else {
            ReverserPreloadedModels.RED_ROTOR_CORE.render(poseStack, RenderType.cutout(), packedLight);
        }
        poseStack.popPose();
    }

    private static float clientSpinAngle() {
        return (Util.getMillis() % 1000L) * DEGREES_PER_MILLISECOND;
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 4, 4, 4);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 4, 4);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.signal);
        consumer.accept("getValue", args -> this.signal);
        consumer.accept("isActive", args -> this.signal > 0);
    }
}
