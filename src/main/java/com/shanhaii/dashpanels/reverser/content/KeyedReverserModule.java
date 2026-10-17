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
import moth.boxxed.panels.util.FlatAABB;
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

/** A key-locked, three-position reverser with analog redstone output. */
public class KeyedReverserModule extends TransformableModule implements IExternalUpdatable, IInput, Container, IModuleLuaObject {
    private static final float MODEL_SCALE = 3.0F / 5.0F;
    private static final float REVERSE_ANGLE = -45.0F;
    private static final float FORWARD_ANGLE = 45.0F;
    private static final float PIVOT_X = 0.5F / 16.0F;
    private static final float PIVOT_Y = 0.5F / 16.0F;
    private static final float PIVOT_Z = 2.5F / 16.0F;

    private ItemStack currentKeyStack = ItemStack.EMPTY;
    private ShortUUID keyId;
    private int position;
    private float lastRenderAngle;
    private float renderAngle;

    public KeyedReverserModule(int x, int y) {
        super(ReverserModules.KEYED_REVERSER.get(), x, y);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (!level.isClientSide() && player.isShiftKeyDown()
                && !this.currentKeyStack.isEmpty() && this.position == 0
                && SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            ItemStack extractedKey = this.currentKeyStack.copy();
            this.currentKeyStack = ItemStack.EMPTY;
            KeyedModuleSupport.updateBoundPosition(extractedKey, this.getParentPos());
            KeyedModuleSupport.giveToPlayer(player, extractedKey);
            this.position = 0;
            this.markChanged();
            this.playKeyInputSound(level);
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide()
                && player.isLocalPlayer()
                && player.isShiftKeyDown()
                && !this.currentKeyStack.isEmpty()
                && this.position == 0) {
            // Sable sublevels can delay the block-entity update packet. Clear the
            // predicted client state so the returned key can be inserted again.
            this.currentKeyStack = ItemStack.EMPTY;
            return InteractionResult.SUCCESS;
        }

        if (!this.currentKeyStack.isEmpty()
                && level.isClientSide()
                && player.isLocalPlayer()
                && !player.isShiftKeyDown()
                && !ReverserHoldInteractions.KEYED_REVERSER.isActive()) {
            ReverserHoldInteractions.KEYED_REVERSER.startHold(level, player, this);
            return InteractionResult.SUCCESS;
        }

        return super.onUse(hitResult, level, player);
    }

    @Override
    public ItemInteractionResult onItemUse(ModuleHitResult hitResult, ItemStack stack, Level level, Player player) {
        if (!this.currentKeyStack.isEmpty() || !stack.is(ReverserItems.KEYED_REVERSER_KEY.get())) {
            return super.onItemUse(hitResult, stack, level, player);
        }

        if (level.isClientSide()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        if (this.keyId == null && !stack.has(PanelDataComponents.BOUND_MODULE.get())) {
            ShortUUID generatedId = ShortUUID.random();
            stack.shrink(1);

            ItemStack boundStack = new ItemStack(ReverserItems.KEYED_REVERSER_KEY.get());
            boundStack.set(PanelDataComponents.BOUND_MODULE.get(),
                    new BoundModule(this.getParentPos(), generatedId));
            boundStack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            KeyedModuleSupport.giveToPlayer(player, boundStack);

            this.keyId = generatedId;
            this.position = 0;
            this.markChanged();
            return ItemInteractionResult.SUCCESS;
        }

        ShortUUID matchedId = KeyedModuleSupport.matchOrRecover(
                this.keyId, stack, this.getParentPos()
        );
        if (matchedId != null) {
            this.keyId = matchedId;
            KeyedModuleSupport.updateBoundPosition(stack, this.getParentPos());
            this.currentKeyStack = stack.copyWithCount(1);
            stack.shrink(1);
            this.position = 0;
            this.renderAngle = 0.0F;
            this.lastRenderAngle = 0.0F;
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
        if (!this.currentKeyStack.isEmpty()) {
            tag.put("key", this.currentKeyStack.save(registries));
        }
        if (this.keyId != null) {
            this.keyId.put("key_id", tag);
        }
        tag.putInt("position", this.position);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.currentKeyStack = ItemStack.EMPTY;
        this.keyId = null;
        if (tag.contains("key_id")) {
            this.keyId = ShortUUID.fromTag("key_id", tag);
        }
        if (tag.contains("key")) {
            Tag itemTag = tag.get("key");
            if (itemTag != null) {
                this.currentKeyStack = ItemStack.parse(registries, itemTag).orElse(ItemStack.EMPTY);
            }
        }
        if (this.keyId == null && !this.currentKeyStack.isEmpty()) {
            BoundModule boundModule = this.currentKeyStack.get(PanelDataComponents.BOUND_MODULE.get());
            if (boundModule != null) {
                this.keyId = boundModule.uuid();
            }
        }
        this.position = Mth.clamp(tag.getInt("position"), -1, 1);
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : this.targetAngle();
        this.lastRenderAngle = tag.contains("last_render_angle")
                ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
        ReverserPreloadedModels.REVERSER_BASE.render(poseStack, RenderType.solid(), packedLight);
        if (this.currentKeyStack.isEmpty()) {
            poseStack.popPose();
            return;
        }

        poseStack.pushPose();
        poseStack.rotateAround(
                Axis.YP.rotationDegrees(Mth.lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                PIVOT_X,
                PIVOT_Y,
                PIVOT_Z
        );
        ReverserPreloadedModels.REVERSER_CONTROLLER.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 1.8, 1.2, 3);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(new FlatAABB(0, 0, 1.8, 3));
    }

    public int getPosition() {
        return this.position;
    }

    void applyClientInteractionPosition(int position) {
        this.position = Mth.clamp(position, -1, 1);
    }

    @Override
    public int getAnalog() {
        return switch (this.position) {
            case -1 -> this.currentKeyStack.isEmpty() ? 0 : 7;
            case 1 -> this.currentKeyStack.isEmpty() ? 0 : 15;
            default -> 0;
        };
    }

    @Override
    public void update(ServerPlayer player, CompoundTag tag, HolderLookup.Provider registries) {
        if (this.currentKeyStack.isEmpty()
                || !SableDashpanelsAccess.isWithinInteractionRange(player, this.getParentPos())) {
            return;
        }
        int previousPosition = this.position;
        this.position = Mth.clamp(tag.getInt("position"), -1, 1);
        if (this.position != previousPosition) {
            this.parentBlockEntity.getLevel().playSound(null, this.getParentPos(),
                    ReverserSounds.REVERSER_CHANGE.get(), SoundSource.BLOCKS, 0.45F, 1.0F);
        }
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getPosition", args -> this.position);
        consumer.accept("getValue", args -> this.getAnalog());
        consumer.accept("keyInserted", args -> !this.currentKeyStack.isEmpty());
        consumer.accept("setPosition", args -> {
            if (args.count() != 1 || this.currentKeyStack.isEmpty() || !(args.get(0) instanceof Number value)) {
                return false;
            }
            this.position = Mth.clamp(value.intValue(), -1, 1);
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            return true;
        });
    }

    private float targetAngle() {
        return switch (this.position) {
            case -1 -> REVERSE_ANGLE;
            case 1 -> FORWARD_ANGLE;
            default -> 0.0F;
        };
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
        return this.currentKeyStack.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return this.currentKeyStack;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return this.currentKeyStack.copyAndClear();
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return this.currentKeyStack.copyAndClear();
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        this.currentKeyStack = stack;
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
        this.currentKeyStack = ItemStack.EMPTY;
    }
}
