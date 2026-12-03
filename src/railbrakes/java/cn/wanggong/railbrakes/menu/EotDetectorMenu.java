package cn.wanggong.railbrakes.menu;

import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative XYZ / yaw / pitch editor for the car-side EOT plate. */
public final class EotDetectorMenu extends AbstractContainerMenu {
    public static final int RESET_BUTTON = 10;
    private static final int SLOT_COUNT = 5;

    private final BlockPos blockPos;
    @Nullable
    private final EndOfTrainDetectorBlockEntity detector;
    private final int[] clientValues = new int[SLOT_COUNT];

    public EotDetectorMenu(final int id, final Inventory inventory, final RegistryFriendlyByteBuf data) {
        super(ModMenuTypes.EOT_DETECTOR_CONFIG.get(), id);
        this.blockPos = data.readBlockPos();
        this.detector = null;
        addSlots();
    }

    public EotDetectorMenu(final MenuType<?> type, final int id, final Inventory inventory,
                           final RegistryFriendlyByteBuf data) {
        super(type, id);
        this.blockPos = data.readBlockPos();
        this.detector = null;
        addSlots();
    }

    public EotDetectorMenu(final int id, final Inventory inventory, final EndOfTrainDetectorBlockEntity detector) {
        super(ModMenuTypes.EOT_DETECTOR_CONFIG.get(), id);
        this.blockPos = detector.getBlockPos();
        this.detector = detector;
        clientValues[0] = detector.offsetX();
        clientValues[1] = detector.offsetY();
        clientValues[2] = detector.offsetZ();
        clientValues[3] = detector.yaw();
        clientValues[4] = detector.pitch();
        addSlots();
    }

    private void addSlots() {
        for (int axis = 0; axis < SLOT_COUNT; axis++) {
            final int index = axis;
            addDataSlot(new DataSlot() {
                @Override public int get() {
                    if (detector == null) return clientValues[index];
                    return switch (index) {
                        case 0 -> detector.offsetX();
                        case 1 -> detector.offsetY();
                        case 2 -> detector.offsetZ();
                        case 3 -> detector.yaw();
                        default -> detector.pitch();
                    };
                }

                @Override public void set(final int value) {
                    clientValues[index] = value;
                }
            });
        }
    }

    public BlockPos blockPos() { return blockPos; }

    public int value(final int axis) {
        return clientValues[axis];
    }

    @Override
    public boolean clickMenuButton(final Player player, final int id) {
        if (detector == null || player.level().isClientSide || !stillValid(player)) return false;
        if (id == RESET_BUTTON) {
            detector.resetPose();
            return true;
        }
        if (id < 0 || id > 9) return false;
        final int axis = id / 2;
        final int amount = (id & 1) == 0 ? -1 : 1;
        detector.adjustPose(axis, amount);
        return true;
    }

    @Override
    public boolean stillValid(final Player player) {
        if (detector != null && detector.isRemoved()) return false;
        return detector == null || player.canInteractWithBlock(blockPos, 8.0);
    }

    @Override
    public net.minecraft.world.item.ItemStack quickMoveStack(final Player player, final int index) {
        return net.minecraft.world.item.ItemStack.EMPTY;
    }
}
