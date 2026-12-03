package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import net.minecraft.world.item.DyeColor;
import static com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.lampMaterial;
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
    private final LampNumberValue rpm = new LampNumberValue("rotor_rpm", 60, 0, 600);
    private final moth.boxxed.panels.api.module.config.ModuleConfigValue.BooleanValue clockwise =
            new moth.boxxed.panels.api.module.config.ModuleConfigValue.BooleanValue("rotor_clockwise", false);

    private double signal;
    private final LampColorValue lightColor = new LampColorValue(DyeColor.RED);

    public RedRotorLightModule(int x, int y) {
        super(ReverserModules.RED_ROTOR_LIGHT.get(), x, y);
    }

    @Override public void createConfig(ModuleConfig.Builder builder) {
        builder.add(lightColor);
        builder.add(rpm);
        builder.add(clockwise);
        super.createConfig(builder);
    }

    public DyeColor lightColor() { return lightColor.get(); }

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
        var draft = (RedRotorLightModule) ModuleTransformGizmo.previewTransform(this);
        DyeColor color = draft.lightColor();
        var shade = lampMaterial(ReverserPreloadedModels.RED_ROTOR_SHADE, color);
        shade.model().render(poseStack, RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS), packedLight, shade.rgb());
        float glow=com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,0,signal>0);
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(
                lampMaterial(ReverserPreloadedModels.RED_ROTOR_CORE, color),
                lampMaterial(ReverserPreloadedModels.RED_ROTOR_CORE_ON, color),
                poseStack,bufferSource,packedLight,glow);
        if (glow>.001f) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            double ticks = (level == null ? 0D : (double)level.getGameTime()) + partialTick;
            poseStack.rotateAround(Axis.YP.rotationDegrees(draft.spinAngle(ticks)), SPIN_CENTER_X, SPIN_CENTER_Y, SPIN_CENTER_Z);
            // JSON elements must remain within Minecraft's -16..32 bounds; expand around the original pivot here.
            poseStack.translate(SPIN_CENTER_X,SPIN_CENTER_Y,SPIN_CENTER_Z);
            poseStack.scale(2,2,2);
            poseStack.translate(-SPIN_CENTER_X,-SPIN_CENTER_Y,-SPIN_CENTER_Z);
            com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.draw(lampMaterial(ReverserPreloadedModels.RED_ROTOR_BEAM, color),
                    poseStack,bufferSource,LightTexture.FULL_BRIGHT,glow,1,true);
        }
        poseStack.popPose();
    }

    public float spinAngle(double ticks) {
        return (float)((ticks * rpm.get() * .3) % 360) * (clockwise.get() ? -1 : 1);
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
