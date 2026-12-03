package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;

import java.util.function.BiConsumer;

/** Four configurable sound channels backed by the soundbox model. */
public final class SoundboxModule extends ShellColoredModule implements IModuleLuaObject {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUTTON_COUNT = 4;
    private static final float PRESS_DISTANCE = 0.05F / 16.0F;
    private static final float BUTTON_STEP = 0.75F;
    private static final float MODEL_CENTER_X = 1.5F / 16.0F;
    private static final float MODEL_CENTER_Z = 2.0F / 16.0F;

    private final SoundboxChannelValue[] soundChannels = new SoundboxChannelValue[BUTTON_COUNT];
    private final boolean[] pressed = new boolean[BUTTON_COUNT];
    // Keep client sound handles opaque in common code. A SoundInstance field
    // makes dedicated-server class loading resolve net.minecraft.client types.
    private final Object[] clientSounds = new Object[BUTTON_COUNT];
    private final int[] serverPressTicks = new int[BUTTON_COUNT];

    public SoundboxModule(int x, int y) {
        super(ReverserModules.SOUNDBOX.get(), x, y);
        for (int i = 0; i < BUTTON_COUNT; i++) {
            String slot = "%03d".formatted(i + 1);
            soundChannels[i] = new SoundboxChannelValue("sound_" + slot,
                    "reverser_addon:soundbox/" + slot);
        }
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        int button = buttonAt(hitResult.location());
        if (button < 0) {
            return InteractionResult.PASS;
        }

        this.pressed[button] = true;
        if (level.isClientSide()) {
            playClient(button);
        } else {
            this.serverPressTicks[button] = 2;
            level.playSound(player, this.getParentPos(), soundEvent(button), SoundSource.BLOCKS, 1.0F, 1.0F);
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        if (level.isClientSide()) {
            for (int i = 0; i < BUTTON_COUNT; i++) {
                if (pressed[i] && !SoundboxClientAudio.isActive(clientSounds[i])) {
                    pressed[i] = false;
                    clientSounds[i] = null;
                }
            }
        } else {
            for (int i = 0; i < BUTTON_COUNT; i++) {
                if (serverPressTicks[i] > 0 && --serverPressTicks[i] == 0) {
                    pressed[i] = false;
                    this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                    this.parentBlockEntity.setChanged();
                }
            }
        }
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        // Flip the source-facing side in its original XY plane, then lay it flat.
        poseStack.rotateAround(Axis.YP.rotationDegrees(180.0F), MODEL_CENTER_X, MODEL_CENTER_Z, 0.0F);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        shellModel(ReverserPreloadedModels.SOUNDBOX_BASE).render(poseStack, RenderType.solid(), packedLight);
        for (int i = 0; i < BUTTON_COUNT; i++) {
            poseStack.pushPose();
            if (pressed[i]) {
                poseStack.translate(0.0F, 0.0F, -PRESS_DISTANCE);
            }
            buttonModel(i).render(poseStack, RenderType.solid(), packedLight);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 0.35, 4);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 4);
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        super.createConfig(builder);
        for (SoundboxChannelValue soundChannel : soundChannels) {
            builder.add(soundChannel);
        }
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getButtonMask", args -> {
            int mask = 0;
            for (int i = 0; i < BUTTON_COUNT; i++) if (serverPressTicks[i] > 0) mask |= 1 << i;
            return mask;
        });
        for (int i = 0; i < BUTTON_COUNT; i++) {
            int channel = i;
            consumer.accept("play" + (i + 1), args -> {
                if (this.parentBlockEntity == null || this.parentBlockEntity.getLevel() == null) {
                    return false;
                }
                this.pressed[channel] = true;
                if (this.parentBlockEntity.getLevel().isClientSide()) {
                    playClient(channel);
                }
                return true;
            });
        }
    }

    private int buttonAt(Vec3 location) {
        if (location.x() < 0.75 / 16.0 || location.x() > 1.45 / 16.0) {
            return -1;
        }
        int button = (int) Math.floor((3.45 / 16.0 - location.z()) / (BUTTON_STEP / 16.0));
        return Mth.clamp(button, 0, BUTTON_COUNT - 1);
    }

    private moth.boxxed.panels.util.PreLoadedModel buttonModel(int index) {
        return switch (index) {
            case 0 -> ReverserPreloadedModels.SOUNDBOX_BUTTON_001;
            case 1 -> ReverserPreloadedModels.SOUNDBOX_BUTTON_002;
            case 2 -> ReverserPreloadedModels.SOUNDBOX_BUTTON_003;
            default -> ReverserPreloadedModels.SOUNDBOX_BUTTON_004;
        };
    }

    private SoundEvent soundEvent(int index) {
        String configured = soundChannels[index].eventId();
        try {
            SoundEvent resolved = BuiltInRegistries.SOUND_EVENT.get(net.minecraft.resources.ResourceLocation.parse(configured));
            if (resolved != null) {
                return resolved;
            }
        } catch (Exception invalid) {
            LOGGER.warn("Invalid soundbox channel {}: {}", index + 1, configured);
        }
        return defaultSound(index);
    }

    private SoundEvent defaultSound(int index) {
        return switch (index) {
            case 0 -> ReverserSounds.SOUNDBOX_001.get();
            case 1 -> ReverserSounds.SOUNDBOX_002.get();
            case 2 -> ReverserSounds.SOUNDBOX_003.get();
            default -> ReverserSounds.SOUNDBOX_004.get();
        };
    }

    private void playClient(int index) {
        clientSounds[index] = SoundboxClientAudio.play(
                soundEvent(index), this.getParentPos(), clientSounds[index]);
    }
}
