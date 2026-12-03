package cn.wanggong.railbrakes.menu;

import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;
import cn.wanggong.railbrakes.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class WhistlePitchMenu extends AbstractContainerMenu {
    public static final int DOWN = 0;
    public static final int UP = 1;
    public static final int RESET = 2;

    private final BlockPos blockPos;
    @Nullable
    private final WhistleBlockEntity whistle;
    private int clientNote;

    public WhistlePitchMenu(final int id, final Inventory inventory, final RegistryFriendlyByteBuf data) {
        super(ModMenuTypes.WHISTLE_PITCH.get(), id);
        this.blockPos = data.readBlockPos();
        this.whistle = null;
        addSlots();
    }

    public WhistlePitchMenu(final int id, final Inventory inventory, final WhistleBlockEntity whistle) {
        super(ModMenuTypes.WHISTLE_PITCH.get(), id);
        this.blockPos = whistle.getBlockPos();
        this.whistle = whistle;
        this.clientNote = whistle.noteIndex();
        addSlots();
    }

    private void addSlots() {
        addDataSlot(new DataSlot() {
            @Override public int get() {
                return whistle == null ? clientNote : whistle.noteIndex();
            }

            @Override public void set(final int value) {
                clientNote = value;
            }
        });
    }

    public BlockPos blockPos() {
        return blockPos;
    }

    public int noteIndex() { return clientNote; }
    public int octaveOffset() { return clientNote / WhistleBlockEntity.NOTES_PER_OCTAVE - 1; }
    public int scaleDegree() { return clientNote % WhistleBlockEntity.NOTES_PER_OCTAVE + 1; }

    @Override
    public boolean clickMenuButton(final Player player, final int id) {
        if (player.level().isClientSide || !stillValid(player)) return false;
        final WhistleBlockEntity target = resolve(player);
        if (target == null) return false;
        final boolean changed = switch (id) {
            case DOWN -> {
                target.adjustNote(-1);
                yield true;
            }
            case UP -> {
                target.adjustNote(1);
                yield true;
            }
            case RESET -> {
                target.setNoteIndex(WhistleBlockEntity.DEFAULT_NOTE);
                yield true;
            }
            default -> false;
        };
        if (changed) broadcastChanges();
        return changed;
    }

    @Nullable
    private WhistleBlockEntity resolve(final Player player) {
        if (whistle != null && !whistle.isRemoved()) return whistle;
        if (player.level().getBlockEntity(blockPos) instanceof WhistleBlockEntity found) return found;
        return null;
    }

    @Override
    public boolean stillValid(final Player player) {
        if (whistle != null && whistle.isRemoved()) return false;
        return whistle == null || player.canInteractWithBlock(blockPos, 8.0);
    }

    @Override
    public ItemStack quickMoveStack(final Player player, final int index) {
        return ItemStack.EMPTY;
    }
}
