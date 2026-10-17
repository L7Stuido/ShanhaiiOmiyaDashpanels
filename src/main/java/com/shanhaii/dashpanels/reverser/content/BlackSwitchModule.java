package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.omiyadashpanels.telemetry.api.IMultiFloatInput;
import moth.boxxed.panels.api.module.io.IMultiInput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** Latching switch. Named eot_vent source for RailBrakes dump-valve. */
public final class BlackSwitchModule extends TransformableModule
        implements IMultiInput, IMultiFloatInput, IModuleLuaObject {
    public static final String EOT_VENT = "eot_vent";
    private static final float SWITCH_ANGLE = 90.0F;
    private static final float PIVOT_X = 0.0F;
    private static final float PIVOT_Y = 0.0F;
    private static final float PIVOT_Z = 1.0F / 16.0F;

    private boolean on;
    private float lastRenderAngle;
    private float renderAngle;

    public BlackSwitchModule(int x, int y) {
        super(ReverserModules.BLACKSWITCH.get(), x, y);
    }

    @Override
    public InteractionResult onUse(Level level, Player player) {
        if (!level.isClientSide) {
            this.on = !this.on;
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
            level.playSound(null, this.getParentPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS,
                    0.18F, this.on ? 0.7F : 0.55F);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.on ? SWITCH_ANGLE : 0.0F);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("on", this.on);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.on = tag.getBoolean("on");
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        ReverserPreloadedModels.BLACKSWITCH_BASE.render(poseStack, RenderType.solid(), packedLight);

        poseStack.pushPose();
        poseStack.rotateAround(Axis.XP.rotationDegrees(
                        Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                PIVOT_X, PIVOT_Y, PIVOT_Z);
        ReverserPreloadedModels.BLACKSWITCH_SWITCH.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 1, 0.25, 2);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 1, 2);
    }

    @Override
    public void getValues(BiConsumer<String, AnalogResult> consumer) {
        consumer.accept("signal", this::getAnalog);
        consumer.accept(EOT_VENT, this::getAnalog);
    }

    @Override
    public void getFloatValues(BiConsumer<String, FloatResult> consumer) {
        consumer.accept("signal", () -> this.on ? 1.0 : 0.0);
        consumer.accept(EOT_VENT, () -> this.on ? 1.0 : 0.0);
    }

    public int getAnalog() {
        return this.on ? 15 : 0;
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getState", args -> this.on);
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("setState", args -> {
            if (args.count() != 1 || !(args.get(0) instanceof Boolean value)) {
                return false;
            }
            this.on = value;
            if (this.parentBlockEntity != null) {
                this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                this.parentBlockEntity.setChanged();
                this.parentBlockEntity.blockChanged();
            }
            return true;
        });
    }

    private float targetAngle() {
        return this.on ? SWITCH_ANGLE : 0.0F;
    }
}
