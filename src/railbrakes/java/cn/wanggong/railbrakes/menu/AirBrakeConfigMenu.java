package cn.wanggong.railbrakes.menu;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.registry.ModMenuTypes;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative compressor settings and live brake pressure readouts. */
public final class AirBrakeConfigMenu extends AbstractContainerMenu {
    public static final int DECREASE_SPEED = 0;
    public static final int INCREASE_SPEED = 1;
    public static final int DECREASE_AUX_SPEED = 2;
    public static final int INCREASE_AUX_SPEED = 3;
    public static final int DECREASE_BP_SPEED = 4;
    public static final int INCREASE_BP_SPEED = 5;
    public static final int DECREASE_BC_SPEED = 6;
    public static final int INCREASE_BC_SPEED = 7;

    private final BlockPos blockPos;
    @Nullable private final AirBrakeBlockEntity node;
    private int clientSpeed = 1;
    private int clientAuxSpeed = 1;
    private int clientBpSpeed = 1;
    private int clientBcSpeed = 1;
    private int clientMr;
    private int clientBp;
    private int clientBc;

    public AirBrakeConfigMenu(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        super(ModMenuTypes.AIR_BRAKE_CONFIG.get(), id);
        blockPos = data.readBlockPos();
        node = null;
        addDataSlots();
    }

    public AirBrakeConfigMenu(int id, Inventory inventory, AirBrakeBlockEntity node) {
        super(ModMenuTypes.AIR_BRAKE_CONFIG.get(), id);
        blockPos = node.getBlockPos();
        this.node = node;
        clientSpeed = node.compressorSpeedMultiplier();
        clientAuxSpeed = node.auxiliaryChargeSpeedMultiplier();
        clientBpSpeed = node.bpChargeSpeedMultiplier();
        clientBcSpeed = node.bcChargeSpeedMultiplier();
        clientMr = pressure(node.getMrPressure());
        clientBp = pressure(node.getBpPressure());
        clientBc = pressure(node.getBcPressure());
        addDataSlots();
    }

    private void addDataSlots() {
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientSpeed : node.compressorSpeedMultiplier(); }
            @Override public void set(int value) { clientSpeed = Mth.clamp(value, 1, 10); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientAuxSpeed : node.auxiliaryChargeSpeedMultiplier(); }
            @Override public void set(int value) { clientAuxSpeed = Mth.clamp(value, 1, 10); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientBpSpeed : node.bpChargeSpeedMultiplier(); }
            @Override public void set(int value) { clientBpSpeed = Mth.clamp(value, 1, 10); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientBcSpeed : node.bcChargeSpeedMultiplier(); }
            @Override public void set(int value) { clientBcSpeed = Mth.clamp(value, 1, 10); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientMr : pressure(node.getMrPressure()); }
            @Override public void set(int value) { clientMr = Mth.clamp(value, 0, 900); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientBp : pressure(node.getBpPressure()); }
            @Override public void set(int value) { clientBp = Mth.clamp(value, 0, 500); }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return node == null ? clientBc : pressure(node.getBcPressure()); }
            @Override public void set(int value) { clientBc = Mth.clamp(value, 0, 400); }
        });
    }

    private static int pressure(double value) {
        return Mth.clamp((int) Math.round(value), 0, 900);
    }

    public int compressorSpeedMultiplier() { return clientSpeed; }
    public int auxiliaryChargeSpeedMultiplier() { return clientAuxSpeed; }
    public int bpChargeSpeedMultiplier() { return clientBpSpeed; }
    public int bcChargeSpeedMultiplier() { return clientBcSpeed; }
    public int mrPressure() { return clientMr; }
    public int bpPressure() { return clientBp; }
    public int bcPressure() { return clientBc; }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (node == null || player.level().isClientSide || !player.mayBuild() || player.isSpectator()
                || !player.isAlive() || !node.isLocomotive() || !stillValid(player)) return false;
        final int change = switch (id) {
            case DECREASE_SPEED, DECREASE_AUX_SPEED, DECREASE_BP_SPEED, DECREASE_BC_SPEED -> -1;
            case INCREASE_SPEED, INCREASE_AUX_SPEED, INCREASE_BP_SPEED, INCREASE_BC_SPEED -> 1;
            default -> 0;
        };
        if (change == 0) return false;
        final int oldSpeed = switch (id) {
            case DECREASE_SPEED, INCREASE_SPEED -> node.compressorSpeedMultiplier();
            case DECREASE_AUX_SPEED, INCREASE_AUX_SPEED -> node.auxiliaryChargeSpeedMultiplier();
            case DECREASE_BP_SPEED, INCREASE_BP_SPEED -> node.bpChargeSpeedMultiplier();
            case DECREASE_BC_SPEED, INCREASE_BC_SPEED -> node.bcChargeSpeedMultiplier();
            default -> 0;
        };
        switch (id) {
            case DECREASE_SPEED, INCREASE_SPEED -> node.setCompressorSpeedMultiplier(oldSpeed + change);
            case DECREASE_AUX_SPEED, INCREASE_AUX_SPEED -> node.setAuxiliaryChargeSpeedMultiplier(oldSpeed + change);
            case DECREASE_BP_SPEED, INCREASE_BP_SPEED -> node.setBpChargeSpeedMultiplier(oldSpeed + change);
            case DECREASE_BC_SPEED, INCREASE_BC_SPEED -> node.setBcChargeSpeedMultiplier(oldSpeed + change);
            default -> { return false; }
        }
        AirBrakeNetwork.synchronizeChargeSpeedSettings(node);
        broadcastChanges();
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        if (node == null) return true;
        if (node.isRemoved() || node.getLevel() == null || node.getLevel() != player.level()
                || node.getLevel().getBlockEntity(blockPos) != node) return false;
        Vec3 center = blockPos.getCenter();
        SubLevel body = Sable.HELPER.getContaining(node.getLevel(), blockPos);
        if (body != null) center = body.logicalPose().transformPosition(center);
        return player.getEyePosition().distanceToSqr(center) <= 64;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
