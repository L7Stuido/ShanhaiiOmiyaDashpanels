package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserHoldInteractions;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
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

/** A sixteen-detent throttle with a momentary mechanical release lock. */
public class ThrottleModule extends TransformableModule implements IExternalUpdatable, IInput, IModuleLuaObject {
    public static final int MIN_POSITION = 0;
    public static final int MAX_POSITION = 15;
    public static final float FIRST_POSITION_ANGLE = 45.0F;
    public static final float DETENT_ANGLE = 6.0F;

    private static final float MODEL_OFFSET_X = -6.0F / 16.0F;
    private static final float MAIN_PIVOT_X = 6.5F / 16.0F;
    private static final float MAIN_PIVOT_Y = 0.75F / 16.0F;
    private static final float MAIN_PIVOT_Z = 3.5F / 16.0F;
    private static final float LOCKER_PIVOT_X = 2.075F / 16.0F;
    private static final float LOCKER_PIVOT_Y = 2.025F / 16.0F;
    private static final float LOCKER_PIVOT_Z = 3.175F / 16.0F;
    private static final float LOCKER_RELEASE_ANGLE = -22.5F;
    private static final float PANEL_FACING_ROTATION = 180.0F;

    private int position = MIN_POSITION;
    private boolean lockerReleased;
    private float lastRenderAngle = -FIRST_POSITION_ANGLE;
    private float renderAngle = -FIRST_POSITION_ANGLE;
    private float lastLockerAngle;
    private float lockerAngle;

    public ThrottleModule(int x, int y) {
        super(ReverserModules.THROTTLE.get(), x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (level.isClientSide()
                && player.isLocalPlayer()
                && !ReverserHoldInteractions.THROTTLE.isActive()) {
            ReverserHoldInteractions.THROTTLE.startHold(level, player, this);
            return InteractionResult.SUCCESS;
        }

        return super.onUse(hitResult, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.targetRenderAngle());
        this.lastLockerAngle = this.lockerAngle;
        this.lockerAngle = Mth.lerp(0.45F, this.lockerAngle, this.targetLockerAngle());
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("position", this.position);
        tag.putBoolean("locker_released", this.lockerReleased);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        tag.putFloat("locker_angle", this.lockerAngle);
        tag.putFloat("last_locker_angle", this.lastLockerAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.position = Mth.clamp(tag.getInt("position"), MIN_POSITION, MAX_POSITION);
        this.lockerReleased = tag.getBoolean("locker_released");
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetRenderAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        this.lockerAngle = tag.contains("locker_angle") ? tag.getFloat("locker_angle") : this.targetLockerAngle();
        this.lastLockerAngle = tag.contains("last_locker_angle")
                ? tag.getFloat("last_locker_angle") : this.lockerAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(MODEL_OFFSET_X, 0.0F, 0.0F);
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(PANEL_FACING_ROTATION),
                MAIN_PIVOT_X,
                MAIN_PIVOT_Y,
                MAIN_PIVOT_Z
        );
        ReverserPreloadedModels.THROTTLE_BASE.render(poseStack, RenderType.solid(), packedLight);

        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                MAIN_PIVOT_X,
                MAIN_PIVOT_Y,
                MAIN_PIVOT_Z
        );
        ReverserPreloadedModels.THROTTLE_CONTROLLER.render(poseStack, RenderType.solid(), packedLight);

        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(Mth.lerp(partialTick, this.lastLockerAngle, this.lockerAngle)),
                LOCKER_PIVOT_X,
                LOCKER_PIVOT_Y,
                LOCKER_PIVOT_Z
        );
        ReverserPreloadedModels.THROTTLE_LOCKER.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 2, 7);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 7);
    }

    @Override
    public int getAnalog() {
        return this.position;
    }

    @Override
    public void update(ServerPlayer player, CompoundTag tag, HolderLookup.Provider registries) {
        if (this.parentBlockEntity == null
                || !SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return;
        }

        final int requestedPosition = Mth.clamp(tag.getInt("position"), MIN_POSITION, MAX_POSITION);
        final boolean requestedLockerReleased = tag.getBoolean("locker_released");
        if (!requestedLockerReleased && !this.lockerReleased) {
            // A position packet without an active mouse hold must not become a remote
            // control channel. The release packet is accepted only after a real hold.
            return;
        }
        this.position = requestedPosition;
        this.setLockerReleased(requestedLockerReleased);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getPosition", args -> this.position);
        consumer.accept("getAngle", args -> this.positionAngle());
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("lockerReleased", args -> this.lockerReleased);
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

    public void setLockerReleased(boolean lockerReleased) {
        if (lockerReleased && !this.lockerReleased) {
            // The release lock is a gated action: engage it immediately and only animate the return.
            this.lastLockerAngle = LOCKER_RELEASE_ANGLE;
            this.lockerAngle = LOCKER_RELEASE_ANGLE;
        }
        this.lockerReleased = lockerReleased;
    }

    /** Plays one of the local hold-interaction sounds at the throttle position. */
    public void playLocalSound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
        if (this.parentBlockEntity == null) {
            return;
        }
        Level level = this.parentBlockEntity.getLevel();
        if (level.isClientSide()) {
            level.playLocalSound(this.getParentPos(), sound, SoundSource.BLOCKS, volume, pitch, false);
        }
    }

    public void playStartSound() {
        this.playLocalSound(ReverserSounds.THROTTLE_START.get(), 0.55F, 1.0F);
    }

    public void playSwitchSound() {
        this.playLocalSound(ReverserSounds.THROTTLE_SWITCH.get(), 0.45F, 1.0F);
    }

    public void playStopSound() {
        this.playLocalSound(ReverserSounds.THROTTLE_STOP.get(), 0.55F, 1.0F);
    }

    private float positionAngle() {
        return FIRST_POSITION_ANGLE - this.position * DETENT_ANGLE;
    }

    private float targetRenderAngle() {
        return -this.positionAngle();
    }

    private float targetLockerAngle() {
        return this.lockerReleased ? LOCKER_RELEASE_ANGLE : 0.0F;
    }
}
