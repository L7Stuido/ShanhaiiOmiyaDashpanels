package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Reads the four-sided redstone command and confirms each exact signal value only after it
 * has been stable for one second. The confirmed value selects the corresponding control
 * sound; the signal range is used only to choose that sound.
 */
public final class AutomaticNotchControllerBlockEntity extends BlockEntity {
    public static final int CONFIRMATION_TICKS = 20;
    public static final int GROUP_NONE = 0;
    public static final int GROUP_L1 = 1;
    public static final int GROUP_SAUTO = 2;
    public static final int GROUP_SPAUTO = 3;
    public static final int GROUP_PAUTO = 4;
    public static final int GROUP_C1 = 5;

    private int inputSignal;
    private int confirmedSignal;
    private int candidateSignal;
    private int candidateTicks;

    public AutomaticNotchControllerBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.AUTOMATIC_NOTCH_CONTROLLER.get(), pos, state);
    }

    public static void tick(final Level level, final BlockPos pos, final BlockState state,
                            final AutomaticNotchControllerBlockEntity controller) {
        if (level.isClientSide) return;

        final int target = AirBrakeNetwork.fourSideSignal(level, pos, state);
        boolean changed = false;
        if (controller.inputSignal != target) {
            controller.inputSignal = target;
            changed = true;
        }

        if (controller.candidateSignal != target) {
            controller.candidateSignal = target;
            controller.candidateTicks = 0;
            changed = true;
        }

        if (controller.candidateSignal != controller.confirmedSignal) {
            if (controller.candidateTicks < CONFIRMATION_TICKS) {
                controller.candidateTicks++;
                changed = true;
            }
            if (controller.candidateTicks >= CONFIRMATION_TICKS) {
                final int previousSignal = controller.confirmedSignal;
                controller.confirmedSignal = controller.candidateSignal;
                controller.candidateTicks = 0;
                controller.playStableSignalSound(previousSignal, controller.confirmedSignal);
                changed = true;
            }
        } else if (controller.candidateTicks != 0) {
            controller.candidateTicks = 0;
            changed = true;
        }

        if (changed) controller.sync();
        else controller.setChanged();
    }

    public int inputSignal() {
        return inputSignal;
    }

    public int confirmedSignal() {
        return confirmedSignal;
    }

    public int candidateSignal() {
        return candidateSignal;
    }

    public int candidateTicks() {
        return candidateTicks;
    }

    public static int groupForSignal(final int signal) {
        if (signal <= 0) return GROUP_NONE;
        if (signal <= 2) return GROUP_L1;
        if (signal <= 5) return GROUP_SAUTO;
        if (signal <= 8) return GROUP_SPAUTO;
        if (signal <= 11) return GROUP_PAUTO;
        return GROUP_C1;
    }

    public static String groupName(final int group) {
        return switch (group) {
            case GROUP_L1 -> "L1";
            case GROUP_SAUTO -> "Sauto";
            case GROUP_SPAUTO -> "SPauto";
            case GROUP_PAUTO -> "Pauto";
            case GROUP_C1 -> "C1";
            default -> "0 / idle";
        };
    }

    private void playStableSignalSound(final int previousSignal, final int nextSignal) {
        // Returning from any confirmed notch range to zero repeats that range's cam sound.
        final int soundGroup = nextSignal == 0
                ? groupForSignal(previousSignal)
                : groupForSignal(nextSignal);
        final SoundEvent sound = switch (soundGroup) {
            case GROUP_L1 -> ModSounds.AUTOMATIC_NOTCH_L1.get();
            case GROUP_SAUTO -> ModSounds.AUTOMATIC_NOTCH_SAUTO.get();
            case GROUP_SPAUTO -> ModSounds.AUTOMATIC_NOTCH_SPAUTO.get();
            case GROUP_PAUTO -> ModSounds.AUTOMATIC_NOTCH_PAUTO.get();
            case GROUP_C1 -> ModSounds.AUTOMATIC_NOTCH_C1.get();
            default -> null;
        };
        if (level != null && sound != null) {
            level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, 0.85F, 1.0F);
        }
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByte("input_signal", (byte) inputSignal);
        tag.putByte("confirmed_signal", (byte) confirmedSignal);
        tag.putByte("candidate_signal", (byte) candidateSignal);
        tag.putByte("candidate_ticks", (byte) candidateTicks);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inputSignal = Math.min(15, Byte.toUnsignedInt(tag.getByte("input_signal")));
        confirmedSignal = Math.min(15, Byte.toUnsignedInt(tag.getByte("confirmed_signal")));
        candidateSignal = Math.min(15, Byte.toUnsignedInt(tag.getByte("candidate_signal")));
        candidateTicks = Math.min(CONFIRMATION_TICKS, Byte.toUnsignedInt(tag.getByte("candidate_ticks")));
    }
}
