package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.menu.WhistlePitchMenu;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/** Shared server state for whistles and redstone-controlled horns. */
public final class WhistleBlockEntity extends PneumaticEndpointBlockEntity {
    public static final int NOTES_PER_OCTAVE = 7;
    public static final int OCTAVE_COUNT = 3;
    public static final int NOTE_COUNT = NOTES_PER_OCTAVE * OCTAVE_COUNT;
    public static final int DEFAULT_NOTE = NOTES_PER_OCTAVE;
    private static final int[] SCALE_SEMITONES = {0, 2, 4, 5, 7, 9, 11};
    private boolean previousSignal;
    private boolean active;
    private int pulseCount;
    private int consumeTicks;
    private int noteIndex = DEFAULT_NOTE;
    private static Consumer<WhistleBlockEntity> clientTickHook = node -> { };
    private static Consumer<WhistleBlockEntity> clientRemovalHook = node -> { };

    public WhistleBlockEntity(final BlockPos pos, final BlockState state) { super(ModBlockEntities.WHISTLE.get(), pos, state); }

    public static void tick(final Level level, final BlockPos pos, final BlockState state, final WhistleBlockEntity node) {
        if (level.isClientSide) { clientTickHook.accept(node); return; }
        final boolean signal = AirBrakeNetwork.fourSideSignal(level, pos, state) > 0 || level.getBestNeighborSignal(pos) > 0;
        if (node.isHorn()) {
            // Horns are direct redstone-controlled audio modules and do not
            // depend on the pneumatic network used by L_WHISLE.
            if (node.active != signal) {
                node.active = signal;
                node.sync();
            }
        } else if (!node.isLong()) {
            final boolean nextActive = signal && !node.previousSignal;
            if (nextActive) node.pulseCount++;
            if (nextActive != node.active || nextActive) { node.active = nextActive; node.sync(); }
        } else {
            final AirBrakeBlockEntity air = AirBrakeNetwork.findAirInSamePhysicalBody(node);
            final boolean canPlay = signal && air != null && air.getAuxiliaryPressure() > 0.0;
            if (canPlay != node.active) { node.active = canPlay; node.consumeTicks = 0; node.sync(); }
            if (node.active && air != null && ++node.consumeTicks >= 20) {
                node.consumeTicks = 0; air.consumeAuxiliaryPressure(5.0);
                if (air.getAuxiliaryPressure() <= 0) { node.active = false; node.sync(); }
            }
        }
        node.previousSignal = signal;
    }

    public boolean isActive() { return active; }
    public int pulseCount() { return pulseCount; }
    public boolean isLong() { return getBlockState().is(ModBlocks.L_WHISLE.get()); }
    public boolean isHorn() {
        return getBlockState().is(ModBlocks.HORN.get()) || getBlockState().is(ModBlocks.STEAMHORN.get());
    }
    public boolean isSteamHorn() { return getBlockState().is(ModBlocks.STEAMHORN.get()); }
    public int noteIndex() { return noteIndex; }
    public int octaveOffset() { return noteIndex / NOTES_PER_OCTAVE - 1; }
    public int scaleDegree() { return noteIndex % NOTES_PER_OCTAVE + 1; }
    public float pitch() {
        return (float) Math.pow(2.0, octaveOffset() + SCALE_SEMITONES[noteIndex % NOTES_PER_OCTAVE] / 12.0);
    }

    public void setNoteIndex(final int value) {
        final int clamped = Mth.clamp(value, 0, NOTE_COUNT - 1);
        if (noteIndex == clamped) return;
        noteIndex = clamped;
        sync();
    }

    public void adjustNote(final int delta) {
        setNoteIndex(noteIndex + delta);
    }

    public static ItemInteractionResult useWrench(final ItemStack stack, final Level level, final BlockPos pos,
                                                  final Player player, final InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !BpConnectorBlock.isWrench(stack)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof WhistleBlockEntity whistle)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        serverPlayer.openMenu(new SimpleMenuProvider(
                (id, inventory, ignored) -> new WhistlePitchMenu(id, inventory, whistle),
                Component.translatable("gui.railbrakes.whistle_pitch.title")), pos);
        return ItemInteractionResult.SUCCESS;
    }
    public static void installClientAudioHooks(final Consumer<WhistleBlockEntity> tick, final Consumer<WhistleBlockEntity> remove) { clientTickHook = tick; clientRemovalHook = remove; }
    @Override public void setRemoved() { if (level != null && level.isClientSide) clientRemovalHook.accept(this); super.setRemoved(); }
    @Override protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) { super.saveAdditional(tag, registries); tag.putBoolean("previous_signal", previousSignal); tag.putBoolean("active", active); tag.putInt("pulse_count", pulseCount); tag.putInt("consume_ticks", consumeTicks); tag.putInt("pitch_note", noteIndex); }
    @Override protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        previousSignal = tag.getBoolean("previous_signal");
        active = tag.getBoolean("active");
        pulseCount = tag.getInt("pulse_count");
        consumeTicks = tag.getInt("consume_ticks");
        if (tag.contains("pitch_note")) noteIndex = Mth.clamp(tag.getInt("pitch_note"), 0, NOTE_COUNT - 1);
        else noteIndex = Mth.clamp(tag.getInt("octave") + 1, 0, OCTAVE_COUNT - 1) * NOTES_PER_OCTAVE;
    }
}
