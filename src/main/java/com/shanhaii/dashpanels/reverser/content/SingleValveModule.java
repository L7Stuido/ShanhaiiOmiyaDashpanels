package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserHoldInteractions;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import com.shanhaii.dashpanels.reverser.compat.KeyedModuleSupport;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.module.IExternalUpdatable;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.content.modules.key_switch.BoundModule;
import moth.boxxed.panels.index.PanelDataComponents;
import moth.boxxed.panels.util.PolyVoxel;
import moth.boxxed.panels.util.ShortUUID;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A keyed five-position automatic brake valve. */
public class SingleValveModule extends TransformableModule implements IExternalUpdatable, IInput, Container, IModuleLuaObject {
    public static final int RUNNING_POSITION = 3;
    public static final float[] POSITION_ANGLES = {45.0F, 0.0F, -22.5F, -45.0F, -90.0F};
    public static final int[] POSITION_SIGNALS = {15, 11, 8, 6, 3};

    private static final float PIVOT_X = 1.5F / 16.0F;
    private static final float PIVOT_Y = 2.0F / 16.0F;
    private static final float PIVOT_Z = 1.5F / 16.0F;
    private static final float INSERTION_HEIGHT_OFFSET = 1.0F / 16.0F;
    private static final float PANEL_FACING_ROTATION = 180.0F;

    private ItemStack currentController = ItemStack.EMPTY;
    private ShortUUID keyId;
    private int position = RUNNING_POSITION;
    private boolean engaged;
    private boolean controllerSlidOut;
    private float lastRenderAngle = POSITION_ANGLES[RUNNING_POSITION];
    private float renderAngle = POSITION_ANGLES[RUNNING_POSITION];

    public SingleValveModule(int x, int y) {
        super(ReverserModules.SINGLEVALVE.get(), x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (!level.isClientSide() && player.isShiftKeyDown() && this.canExtractController()
                && SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            ItemStack extractedController = this.currentController.copy();
            this.currentController = ItemStack.EMPTY;
            KeyedModuleSupport.updateBoundPosition(extractedController, this.getParentPos());
            KeyedModuleSupport.giveToPlayer(player, extractedController);
            this.controllerSlidOut = false;
            this.engaged = false;
            this.position = RUNNING_POSITION;
            this.markChanged();
            this.playKeyInputSound(level);
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide()
                && player.isLocalPlayer()
                && player.isShiftKeyDown()
                && this.canExtractController()) {
            // Sable sublevels can delay the block-entity update packet. Clear the
            // predicted client state so the returned key can be inserted again.
            this.currentController = ItemStack.EMPTY;
            this.controllerSlidOut = false;
            this.engaged = false;
            this.position = RUNNING_POSITION;
            this.renderAngle = POSITION_ANGLES[RUNNING_POSITION];
            this.lastRenderAngle = this.renderAngle;
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide()
                && player.isLocalPlayer()
                && !player.isShiftKeyDown()
                && !this.currentController.isEmpty()
                && !ReverserHoldInteractions.SINGLEVALVE.isActive()) {
            ReverserHoldInteractions.SINGLEVALVE.startHold(level, player, this);
            return InteractionResult.SUCCESS;
        }

        return super.onUse(hitResult, level, player);
    }

    @Override
    public ItemInteractionResult onItemUse(ModuleHitResult hitResult, ItemStack stack, Level level, Player player) {
        if (!this.currentController.isEmpty() || !stack.is(ReverserItems.SINGLEVALVE_CONTROLLER.get())) {
            return super.onItemUse(hitResult, stack, level, player);
        }

        // The client only acknowledges the interaction. Inventory, UUID and module state are
        // authoritative on the server so both sides cannot create different keys.
        if (level.isClientSide()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        if (this.keyId == null && !stack.has(PanelDataComponents.BOUND_MODULE.get())) {
            ShortUUID generatedId = ShortUUID.random();
            stack.shrink(1);

            ItemStack boundStack = new ItemStack(ReverserItems.SINGLEVALVE_CONTROLLER.get());
            boundStack.set(PanelDataComponents.BOUND_MODULE.get(),
                    new BoundModule(this.getParentPos(), generatedId));
            boundStack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            KeyedModuleSupport.giveToPlayer(player, boundStack);

            this.keyId = generatedId;
            this.position = RUNNING_POSITION;
            this.engaged = false;
            this.controllerSlidOut = false;
            this.renderAngle = POSITION_ANGLES[RUNNING_POSITION];
            this.lastRenderAngle = this.renderAngle;
            this.markChanged();
            return ItemInteractionResult.SUCCESS;
        }

        ShortUUID matchedId = KeyedModuleSupport.matchOrRecover(
                this.keyId, stack, this.getParentPos()
        );
        if (matchedId != null) {
            this.keyId = matchedId;
            KeyedModuleSupport.updateBoundPosition(stack, this.getParentPos());
            this.currentController = stack.copyWithCount(1);
            stack.shrink(1);
            this.position = RUNNING_POSITION;
            this.engaged = false;
            this.controllerSlidOut = false;
            this.renderAngle = POSITION_ANGLES[RUNNING_POSITION];
            this.lastRenderAngle = this.renderAngle;
            this.markChanged();
            this.playKeyInputSound(level);
            return ItemInteractionResult.SUCCESS;
        }

        return super.onItemUse(hitResult, stack, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderAngle = this.renderAngle;
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.targetAngle());
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        if (!this.currentController.isEmpty()) {
            tag.put("controller", this.currentController.save(registries));
        }
        if (this.keyId != null) {
            this.keyId.put("key_id", tag);
        }
        tag.putInt("position", this.position);
        tag.putBoolean("engaged", this.engaged);
        tag.putBoolean("controller_slid_out", this.controllerSlidOut);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.currentController = ItemStack.EMPTY;
        this.keyId = null;
        if (tag.contains("key_id")) {
            this.keyId = ShortUUID.fromTag("key_id", tag);
        }
        if (tag.contains("controller")) {
            Tag itemTag = tag.get("controller");
            if (itemTag != null) {
                this.currentController = ItemStack.parse(registries, itemTag).orElse(ItemStack.EMPTY);
            }
        }
        if (this.keyId == null && !this.currentController.isEmpty()) {
            BoundModule boundModule = this.currentController.get(PanelDataComponents.BOUND_MODULE.get());
            if (boundModule != null) {
                this.keyId = boundModule.uuid();
            }
        }

        this.position = Mth.clamp(tag.getInt("position"), 0, POSITION_ANGLES.length - 1);
        this.engaged = tag.getBoolean("engaged");
        this.controllerSlidOut = tag.getBoolean("controller_slid_out");
        if (this.controllerSlidOut) {
            this.engaged = false;
            this.position = RUNNING_POSITION;
        }
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(PANEL_FACING_ROTATION),
                PIVOT_X,
                PIVOT_Y,
                PIVOT_Z
        );
        ReverserPreloadedModels.SINGLEVALVE_BASE.render(poseStack, RenderType.solid(), packedLight);
        if (!this.currentController.isEmpty()) {
            poseStack.pushPose();
            if (!this.engaged) {
                poseStack.translate(0.0F, INSERTION_HEIGHT_OFFSET, 0.0F);
            }
            poseStack.rotateAround(
                    Axis.YP.rotationDegrees(Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                    PIVOT_X,
                    PIVOT_Y,
                    PIVOT_Z
            );
            ReverserPreloadedModels.SINGLEVALVE_CONTROLLER.render(poseStack, RenderType.solid(), packedLight);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 3, 3);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 3);
    }

    @Override
    public int getAnalog() {
        return !this.currentController.isEmpty() && this.engaged && !this.controllerSlidOut
                ? POSITION_SIGNALS[this.position] : 0;
    }

    @Override
    public void update(ServerPlayer player, CompoundTag tag, HolderLookup.Provider registries) {
        if (this.currentController.isEmpty()
                || !SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return;
        }

        int requestedPosition = Mth.clamp(tag.getInt("position"), 0, POSITION_ANGLES.length - 1);
        boolean requestedEngaged = tag.getBoolean("engaged");
        boolean requestedSlidOut = tag.getBoolean("controller_slid_out");
        if (requestedSlidOut) {
            requestedPosition = RUNNING_POSITION;
            requestedEngaged = false;
        } else if (requestedEngaged) {
            // Entering the rotary area is only legal at the reconnect/running detent.
            if (!this.engaged && requestedPosition != RUNNING_POSITION) {
                return;
            }
        } else {
            // A held interaction cannot silently disengage an active valve or leave the
            // explicit slid-out state through a forged packet.
            if (this.engaged || this.controllerSlidOut) {
                return;
            }
            requestedPosition = RUNNING_POSITION;
        }

        int previousPosition = this.position;
        boolean previousEngaged = this.engaged;
        this.position = requestedPosition;
        this.engaged = requestedEngaged;
        this.controllerSlidOut = requestedSlidOut;
        if (!previousEngaged && this.engaged && !this.controllerSlidOut) {
            this.parentBlockEntity.getLevel().playSound(null, this.getParentPos(),
                    ReverserSounds.REVERSER_CHANGE.get(), SoundSource.BLOCKS, 0.45F, 1.0F);
        } else if (this.position != previousPosition) {
            this.parentBlockEntity.getLevel().playSound(null, this.getParentPos(),
                    ReverserSounds.THROTTLE_SWITCH.get(), SoundSource.BLOCKS, 0.45F, 1.0F);
        }
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getPosition", args -> this.position);
        consumer.accept("getAngle", args -> POSITION_ANGLES[this.position]);
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("keyInserted", args -> !this.currentController.isEmpty());
        consumer.accept("controllerEngaged", args -> this.engaged);
        consumer.accept("controllerSlidOut", args -> this.controllerSlidOut);
        consumer.accept("setPosition", args -> {
            if (args.count() != 1 || this.currentController.isEmpty()
                    || !this.engaged || this.controllerSlidOut || !(args.get(0) instanceof Number value)) {
                return false;
            }
            this.position = Mth.clamp(value.intValue(), 0, POSITION_ANGLES.length - 1);
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.markChanged();
            return true;
        });
    }

    public int getPosition() {
        return this.position;
    }

    public boolean isEngaged() {
        return this.engaged;
    }

    public boolean isControllerSlidOut() {
        return this.controllerSlidOut;
    }

    void applyClientInteractionState(int position, boolean engaged, boolean controllerSlidOut) {
        this.position = Mth.clamp(position, 0, POSITION_ANGLES.length - 1);
        this.engaged = engaged;
        this.controllerSlidOut = controllerSlidOut;
    }

    private float targetAngle() {
        return POSITION_ANGLES[this.position];
    }

    private boolean canExtractController() {
        return !this.currentController.isEmpty()
                && this.controllerSlidOut
                && this.position == RUNNING_POSITION
                && !this.engaged;
    }

    private void markChanged() {
        if (this.parentBlockEntity != null) {
            this.parentBlockEntity.setChanged();
            this.parentBlockEntity.blockChanged();
        }
    }

    private void playKeyInputSound(Level level) {
        if (!level.isClientSide()) {
            level.playSound(null, this.getParentPos(), ReverserSounds.REVERSER_INPUT.get(),
                    SoundSource.BLOCKS, 0.55F, 1.0F);
        }
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return this.currentController.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return this.currentController;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return this.currentController.copyAndClear();
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return this.currentController.copyAndClear();
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        this.currentController = stack;
        if (stack.isEmpty()) {
            this.engaged = false;
            this.controllerSlidOut = false;
            this.position = RUNNING_POSITION;
        }
    }

    @Override
    public void setChanged() {
        if (this.parentBlockEntity != null) {
            this.parentBlockEntity.setChanged();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        this.currentController = ItemStack.EMPTY;
        this.engaged = false;
        this.controllerSlidOut = false;
        this.position = RUNNING_POSITION;
    }
}
