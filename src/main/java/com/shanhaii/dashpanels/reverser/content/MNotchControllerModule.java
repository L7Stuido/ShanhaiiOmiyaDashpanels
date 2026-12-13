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
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import moth.boxxed.panels.util.PreLoadedModel;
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

/** Nine-position brake or six-position throttle; both retain the original 80-degree sweep. */
public class MNotchControllerModule extends TransformableModule
        implements IExternalUpdatable, IInput, IModuleLuaObject {
    public enum Kind { BRAKE, THROTTLE }

    public static final int NOTCH_COUNT = 9; // Brake positions; use getMaxPosition() for a specific module.
    public static final float DETENT_ANGLE = 10.0F;
    public static final int[] BRAKE_SIGNALS = {15, 14, 12, 10, 8, 6, 4, 2, 0};
    public static final int[] THROTTLE_SIGNALS = {0, 3, 6, 9, 12, 15};

    private static final float MODEL_SHIFT_X = -6.0F / 16.0F;
    private static final float PIVOT_X = 1.5F / 16.0F;
    private static final float PIVOT_Y = 0.5F / 16.0F;
    private static final float PIVOT_Z = 1.5F / 16.0F;

    private final Kind kind;
    private int position;
    private float lastRenderAngle;
    private float renderAngle;

    protected MNotchControllerModule(ModuleType<?> type, Kind kind, int x, int y) {
        super(type, x, y);
        this.kind = kind;
    }

    public static MNotchControllerModule brake(int x, int y) {
        return new MNotchControllerModule(ReverserModules.M_BRAKE_CONTROLLER.get(), Kind.BRAKE, x, y);
    }

    public static MNotchControllerModule throttle(int x, int y) {
        return new MNotchControllerModule(ReverserModules.M_THROTTLE_CONTROLLER.get(), Kind.THROTTLE, x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (level.isClientSide()
                && player.isLocalPlayer()
                && !ReverserHoldInteractions.M_NOTCH.isActive()) {
            ReverserHoldInteractions.M_NOTCH.startHold(level, player, this);
            return InteractionResult.SUCCESS;
        }
        return super.onUse(hitResult, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.targetAngle());
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("position", this.position);
        tag.putInt("traction_notches", getMaxPosition());
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        int saved = tag.getInt("position");
        if (isThrottle()) {
            int previous = tag.contains("traction_notches") ? Math.max(1, tag.getInt("traction_notches")) : 8;
            saved = Math.round(Mth.clamp(saved, 0, previous) * (float) getMaxPosition() / previous);
        }
        this.position = Mth.clamp(saved, 0, getMaxPosition());
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(MODEL_SHIFT_X, 0.0F, 0.0F);
        // UnifiedPanelRenderer already applies the module's canonical modelFlip.
        // The old local Y flip was correct in the original DashPanels renderer,
        // but became a second flip after transformed picking/outlines were added.
        // Keeping only the authored six-pixel origin shift makes the rendered
        // 3x3 body occupy the same local volume as getVoxelShape().
        ReverserPreloadedModels.M_CONTROLLER_BASE.render(poseStack, RenderType.solid(), packedLight);
        poseStack.rotateAround(
                Axis.XP.rotationDegrees(Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                PIVOT_X, PIVOT_Y, PIVOT_Z);
        handleModel().render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 2.5, 3);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 3);
    }

    @Override
    public int getAnalog() {
        return signals()[this.position];
    }

    @Override
    public void update(ServerPlayer player, CompoundTag tag, HolderLookup.Provider registries) {
        if (this.parentBlockEntity == null
                || !SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return;
        }
        int requested = Mth.clamp(tag.getInt("position"), 0, getMaxPosition());
        if (requested == this.position) return;
        this.position = requested;
        this.parentBlockEntity.setChanged();
        this.parentBlockEntity.blockChanged();
        this.parentBlockEntity.getLevel().playSound(null, this.getParentPos(),
                ReverserSounds.THROTTLE_SWITCH.get(), SoundSource.BLOCKS, 0.45F, 1.0F);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getPosition", args -> this.position);
        consumer.accept("getAngle", args -> this.targetAngle());
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("setPosition", args -> {
            if (args.count() != 1 || !(args.get(0) instanceof Number value)) return false;
            this.position = Mth.clamp(value.intValue(), 0, getMaxPosition());
            if (this.parentBlockEntity != null) {
                this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                this.parentBlockEntity.setChanged();
                this.parentBlockEntity.blockChanged();
            }
            return true;
        });
    }

    public boolean isThrottle() { return kind == Kind.THROTTLE; }
    public int getMaxPosition() { return signals().length - 1; }

    public int getPosition() {
        return this.position;
    }

    void applyClientInteractionPosition(int position) {
        this.position = Mth.clamp(position, 0, getMaxPosition());
    }

    void playSwitchSound() {
        if (this.parentBlockEntity == null) return;
        Level level = this.parentBlockEntity.getLevel();
        if (level != null && level.isClientSide()) {
            level.playLocalSound(this.getParentPos(), ReverserSounds.THROTTLE_SWITCH.get(),
                    SoundSource.BLOCKS, 0.45F, 1.0F, false);
        }
    }

    protected int[] signals() {
        return this.kind == Kind.BRAKE ? BRAKE_SIGNALS : THROTTLE_SIGNALS;
    }

    private float targetAngle() {
        return this.position * (80F / getMaxPosition());
    }

    private PreLoadedModel handleModel() {
        return this.kind == Kind.BRAKE
                ? ReverserPreloadedModels.M_BRAKE_HANDLE
                : ReverserPreloadedModels.M_THROTTLE_HANDLE;
    }
}
