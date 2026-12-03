package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.omiyadashpanels.api.InstrumentDataSource;
import com.shanhaii.omiyadashpanels.api.InstrumentReceiver;
import com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A 0-300 km/h analog speedometer with a continuous telemetry input. */
public class SpeedometerModule extends ShellColoredModule implements IOutput, InstrumentReceiver, IModuleLuaObject, NormalizedInstrument {
    private static final float MAX_SPEED = 300.0F;
    private static final float MAX_SWEEP = 270.0F;
    private static final float DIAL_CENTER_X = 1.0F / 16.0F;
    private static final float DIAL_CENTER_Y = 1.0F / 16.0F;
    private static final float DIAL_DEPTH = 0.25F / 16.0F;
    private static final float DIAL_PLACEMENT_OFFSET = 2.0F / 16.0F;
    private static final float DIAL_SURFACE_OFFSET = 0.05F / 16.0F;
    private static final float DIAL_HEIGHT_CORRECTION = -0.25F / 16.0F;
    private static final float GLOW_OFFSET = 0.01F / 16.0F;
    private static final float NEEDLE_OFFSET = 0.02F / 16.0F;

    private double speed;
    private float lastRenderSpeed;
    private float renderSpeed;
    private int telemetryTicks;

    public SpeedometerModule(int x, int y) {
        super(ReverserModules.SPEEDMETER.get(), x, y);
    }

    @Override
    public void setAnalog(int signal) {
        if (this.telemetryTicks > 0) {
            return;
        }
        this.speed = Mth.clamp(signal, 0, 15) * (MAX_SPEED / 15.0F);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!"".equals(channel) || !Double.isFinite(normalized)) return;
        this.speed = NormalizedInstrument.clamp(normalized, 0, 1) * MAX_SPEED;
        this.telemetryTicks = 5;
    }

    @Override
    public boolean receiveInstrumentReading(InstrumentDataSource.InstrumentReading reading) {
        this.telemetryTicks = 5;
        if (!reading.available()) {
            this.speed = 0.0D;
            return true;
        }
        double value = reading.value();
        if ("m/s".equalsIgnoreCase(reading.unit())) {
            value *= 3.6;
        }
        this.speed = NormalizedInstrument.clamp(value, 0, MAX_SPEED);
        return true;
    }

    @Override
    public ItemInteractionResult onItemUse(ModuleHitResult hitResult, ItemStack stack, Level level, Player player) {
        if (stack.is(ReverserItemsAccessor.telemetryCableItem())) {
            if (level instanceof ServerLevel serverLevel
                    && TelemetryCableItem.connectFromStack(serverLevel, stack, this.getParentPos(), this.getName())) {
                stack.remove(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                return ItemInteractionResult.SUCCESS;
            }
        }
        return super.onItemUse(hitResult, stack, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderSpeed = this.renderSpeed;
        this.renderSpeed = Mth.lerp(0.35F, this.renderSpeed, (float) this.speed);
        if (this.telemetryTicks > 0) {
            this.telemetryTicks--;
        }
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("speed", this.speed);
        tag.putFloat("render_speed", this.renderSpeed);
        tag.putFloat("last_render_speed", this.lastRenderSpeed);
        tag.putInt("telemetry_ticks", this.telemetryTicks);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.speed = tag.contains("speed", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("speed"), 0, MAX_SPEED)
                : Mth.clamp(tag.getFloat("speed"), 0.0F, MAX_SPEED);
        this.renderSpeed = tag.contains("render_speed") ? tag.getFloat("render_speed") : (float) this.speed;
        this.lastRenderSpeed = tag.contains("last_render_speed") ? tag.getFloat("last_render_speed") : this.renderSpeed;
        this.telemetryTicks = tag.getInt("telemetry_ticks");
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        // Blockbench's Java-block format has its dial on the XY plane. Panels render modules on XZ.
        // Keep this client render type local so common module initialization stays server-safe.
        RenderType instrumentEmissive = RenderType.eyes(InventoryMenu.BLOCK_ATLAS);
        poseStack.pushPose();
        // The source model is two pixels behind Dashpanels' post-rotation module origin.
        poseStack.translate(0.0F, DIAL_DEPTH + DIAL_SURFACE_OFFSET + DIAL_HEIGHT_CORRECTION,
                DIAL_PLACEMENT_OFFSET);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        // Dashpanels applies a shared 180-degree Y rotation before module rendering.
        // Rotate around the dial's local normal to place this 2x2 model back over its module cells.
        poseStack.rotateAround(Axis.ZP.rotationDegrees(180.0F), DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        shellModel(ReverserPreloadedModels.SPEEDMETER_BASE).render(poseStack, RenderType.cutout(), packedLight);

        // Render the white dial marks slightly in front of the base to prevent depth-fighting.
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_OFFSET);
        ReverserPreloadedModels.SPEEDMETER_BASE_GLOW.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        ReverserPreloadedModels.SPEEDMETER_BASE_GLOW.render(poseStack, instrumentEmissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, NEEDLE_OFFSET);
        float displayedSpeed = Mth.lerp(partialTick, this.lastRenderSpeed, this.renderSpeed);
        // At zero the needle is the Blockbench minimum position; positive speeds sweep clockwise to 270 degrees.
        poseStack.rotateAround(Axis.ZN.rotationDegrees(MAX_SWEEP * displayedSpeed / MAX_SPEED),
                DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        // The standard layer keeps the needle visible without shaders; eyes adds shader bloom when available.
        ReverserPreloadedModels.SPEEDMETER_PING.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        ReverserPreloadedModels.SPEEDMETER_PING.render(poseStack, instrumentEmissive, LightTexture.FULL_BRIGHT);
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

    public float getSpeed() {
        return (float) this.speed;
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSpeed", args -> this.speed);
        consumer.accept("getValue", args -> this.speed);
    }

    /** Keeps the module source independent from registry initialization order. */
    private static final class ReverserItemsAccessor {
        private static net.minecraft.world.item.Item telemetryCableItem() {
            return com.shanhaii.dashpanels.reverser.index.ReverserItems.TELEMETRY_CABLE.get();
        }
    }
}
