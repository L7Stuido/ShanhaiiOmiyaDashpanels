package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.index.ReverserHoldInteractions;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import moth.boxxed.panels.api.module.IExternalUpdatable;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** Six positions (off + five power notches) across the original 270-degree sweep. */
public final class ElectricControllerModule extends TransformableModule
        implements IExternalUpdatable, IInput, IModuleLuaObject {
    public static final int MIN_POSITION = 0;
    public static final int MAX_POSITION = 5;
    public static final float SWEEP_ANGLE = 270.0F;
    public static final float DETENT_ANGLE = SWEEP_ANGLE / MAX_POSITION;

    private static final float PIVOT_X = 1.5F / 16.0F;
    private static final float PIVOT_Y = 0.5F / 16.0F;
    private static final float PIVOT_Z = 1.5F / 16.0F;
    private static final float PANEL_FACING_ROTATION = 180.0F;

    private int position = MIN_POSITION;
    private float lastRenderAngle;
    private float renderAngle;

    public ElectricControllerModule(int x, int y) {
        super(ReverserModules.ELECTRIC_CONTROLLER.get(), x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (level.isClientSide()
                && player.isLocalPlayer()
                && !ReverserHoldInteractions.ELECTRIC_CONTROLLER.isActive()) {
            ReverserHoldInteractions.ELECTRIC_CONTROLLER.startHold(level, player, this);
            return InteractionResult.SUCCESS;
        }
        return super.onUse(hitResult, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.targetRenderAngle());
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("position", this.position);
        tag.putInt("traction_notches", 5);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        int saved = tag.getInt("position");
        if (tag.getInt("traction_notches") != 5) saved = Math.round(Mth.clamp(saved, 0, 15) / 3F);
        this.position = Mth.clamp(saved, MIN_POSITION, MAX_POSITION);
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetRenderAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        // DashPanels applies the panel-facing transform globally; match the source model's facing.
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(PANEL_FACING_ROTATION),
                PIVOT_X,
                PIVOT_Y,
                PIVOT_Z
        );
        ReverserPreloadedModels.ELECTRIC_CONTROLLER_BASE.render(poseStack, RenderType.solid(), packedLight);

        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(com.shanhaii.omiyadashpanels.crew.client.CrewActors.handle(
                        panelBlockEntity.getBlockPos(), true, Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle))),
                PIVOT_X,
                PIVOT_Y,
                PIVOT_Z
        );
        ReverserPreloadedModels.ELECTRIC_CONTROLLER_HANDLE.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 2, 3);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 3);
    }

    @Override
    public int getAnalog() {
        return this.position * 3;
    }

    @Override
    public void update(ServerPlayer player, CompoundTag tag, HolderLookup.Provider registries) {
        if (this.parentBlockEntity == null
                || !SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return;
        }

        int requestedPosition = Mth.clamp(tag.getInt("position"), MIN_POSITION, MAX_POSITION);
        this.position = requestedPosition;
        this.parentBlockEntity.setChanged();
        this.parentBlockEntity.blockChanged();
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getPosition", args -> this.position);
        consumer.accept("getAngle", args -> this.position * DETENT_ANGLE);
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("setPosition", args -> {
            if (args.count() != 1 || !(args.get(0) instanceof Number value)) {
                return false;
            }
            this.position = Mth.clamp(value.intValue(), MIN_POSITION, MAX_POSITION);
            if (this.parentBlockEntity != null) {
                this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                this.parentBlockEntity.setChanged();
                this.parentBlockEntity.blockChanged();
            }
            return true;
        });
    }

    public int getPosition() {
        return this.position;
    }

    void applyClientInteractionPosition(int position) {
        this.position = Mth.clamp(position, MIN_POSITION, MAX_POSITION);
    }

    void playSwitchSound() {
        if (this.parentBlockEntity == null) {
            return;
        }
        Level level = this.parentBlockEntity.getLevel();
        if (level.isClientSide()) {
            level.playLocalSound(this.getParentPos(), ReverserSounds.THROTTLE_SWITCH.get(),
                    SoundSource.BLOCKS, 0.45F, 1.0F, false);
        }
    }

    private float targetRenderAngle() {
        // Positive positions are exposed as clockwise angles; Minecraft's Y rotation is inverted here.
        return -this.position * DETENT_ANGLE;
    }
}
