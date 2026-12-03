package cn.wanggong.railbrakes.menu;

import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative position editor for every BPconnector variant. */
public final class BpConnectorMenu extends AbstractContainerMenu {
    public static final int STEP_NEGATIVE_BASE = 0;
    public static final int STEP_POSITIVE_BASE = 1;
    public static final int RESET_BUTTON = 6;

    private final BlockPos blockPos;
    @Nullable
    private final BpConnectorBlockEntity connector;
    private final int[] clientOffsets = new int[3];
    private boolean freeLook;
    private final int[] clientRack = new int[4];
    public int rack(int i) { return clientRack[i]; }
    private int clientChain = BpConnectorBlockEntity.DEFAULT_CHAIN;
    public int chainUnits() { return connector == null ? clientChain : connector.chainUnits(); }
    private int clientLength=cn.wanggong.railbrakes.BpHose.DEFAULT_LENGTH;
    private boolean clientCouplerLinkEnabled;
    private boolean clientHasCouplerLink;

    public BpConnectorMenu(final int id, final Inventory inventory, final RegistryFriendlyByteBuf data) {
        super(ModMenuTypes.BP_CONNECTOR_CONFIG.get(), id);
        this.blockPos = data.readBlockPos();
        this.connector = null;
        addOffsetSlots();
    }

    public BpConnectorMenu(final MenuType<?> type, final int id, final Inventory inventory,
                            final RegistryFriendlyByteBuf data) {
        super(type, id);
        this.blockPos = data.readBlockPos();
        this.connector = null;
        addOffsetSlots();
    }

    public BpConnectorMenu(final int id, final Inventory inventory, final BpConnectorBlockEntity connector) {
        super(ModMenuTypes.BP_CONNECTOR_CONFIG.get(), id);
        this.blockPos = connector.getBlockPos();
        this.connector = connector;
        clientOffsets[0] = connector.offsetX();
        clientOffsets[1] = connector.offsetY();
        clientOffsets[2] = connector.offsetZ();
        addOffsetSlots();
    }

    private void addOffsetSlots() {
        addDataSlot(new DataSlot(){
            @Override public int get(){return connector==null?clientLength:connector.hoseLengthUnits();}
            @Override public void set(int value){clientLength=value;}
        });
        for (int i=0; i<4; i++) {
            final int index=i;
            addDataSlot(new DataSlot() {
                public int get() { return connector == null ? clientRack[index] :
                        index==0 ? (connector.rackEnabled()?1:0) : connector.rackOffset(index-1); }
                public void set(int value) { clientRack[index]=value; }
            });
        }
        for (int axis = 0; axis < 3; axis++) {
            final int index = axis;
            addDataSlot(new DataSlot() {
                @Override public int get() {
                    return connector == null ? clientOffsets[index] : switch (index) {
                        case 0 -> connector.offsetX();
                        case 1 -> connector.offsetY();
                        default -> connector.offsetZ();
                    };
                }

                @Override public void set(final int value) {
                    clientOffsets[index] = value;
                }
            });
        }
        addDataSlot(new DataSlot() {
            public int get() { return chainUnits(); }
            public void set(int value) { clientChain = value; }
        });
        addDataSlot(new DataSlot() {
            public int get() { return connector == null ? (clientCouplerLinkEnabled ? 1 : 0)
                    : (connector.simurailCouplingEnabled() ? 1 : 0); }
            public void set(int value) { clientCouplerLinkEnabled = value != 0; }
        });
        addDataSlot(new DataSlot() {
            public int get() { return connector == null ? (clientHasCouplerLink ? 1 : 0)
                    : (connector.simurailCouplerReference() != null ? 1 : 0); }
            public void set(int value) { clientHasCouplerLink = value != 0; }
        });
    }

    public int hoseLength(){return connector==null?clientLength:connector.hoseLengthUnits();}
    public boolean simurailCouplingEnabled() {
        return connector == null ? clientCouplerLinkEnabled : connector.simurailCouplingEnabled();
    }
    public boolean hasSimurailCoupler() {
        return connector == null ? clientHasCouplerLink : connector.simurailCouplerReference() != null;
    }

    public BlockPos blockPos() { return blockPos; }

    public int offset(final int axis) {
        return clientOffsets[axis];
    }

    @Override
    public boolean clickMenuButton(final Player player, final int id) {
        if (connector == null || player.level().isClientSide || !player.mayBuild() || player.isSpectator() || !stillValid(player)) return false;
        if (id == RESET_BUTTON) {
            connector.setPositionOffset(0, 0, 0);
            return true;
        }
        if (id < 0 || id > 5) return false;
        final int axis = id / 2;
        final int amount = (id & 1) == 0 ? -1 : 1;
        connector.adjustPositionOffset(axis, amount);
        return true;
    }

    public boolean setOffset(Player player, int axis, int value) {
        if(axis==9) {
            if(connector==null||player.level().isClientSide||!player.mayBuild()||player.isSpectator()||!player.isAlive()
                    ||(value!=0&&value!=1)||!stillValid(player))return false;
            if(value==1&&!freeLook&&distanceToConnectorSqr(player)>64)return false;
            freeLook=value==1;
            return true;
        }
        if (axis == 10) {
            if (connector == null || (value != 0 && value != 1) || player.level().isClientSide
                    || !player.mayBuild() || player.isSpectator() || !player.isAlive() || !stillValid(player)) return false;
            return cn.wanggong.railbrakes.SimurailCouplerLinkManager.setEnabled(player, connector, value == 1);
        }
        if (axis == 11) {
            if (connector == null || value != 0 || player.level().isClientSide || !player.mayBuild()
                    || player.isSpectator() || !player.isAlive() || !stillValid(player)) return false;
            return cn.wanggong.railbrakes.SimurailCouplerLinkManager.removePairing(player, connector);
        }
        if(axis==3 || axis==8) {
            if(connector==null||player.level().isClientSide||!player.mayBuild()||player.isSpectator()||!player.isAlive()||!stillValid(player))return false;
            boolean accepted=axis==3 ? connector.setHoseLength(value) : connector.setChainUnits(value);broadcastFullState();return accepted;
        }
        if (connector == null || player.level().isClientSide || !player.mayBuild() || player.isSpectator()
                || !player.isAlive() || !stillValid(player) || axis < 0 || axis > 7
                || value < -BpConnectorBlockEntity.MAX_OFFSET || value > BpConnectorBlockEntity.MAX_OFFSET) return false;
        if (axis>=4) {
            if (axis==4 && value!=0 && value!=1) return false;
            connector.configureRack(axis-4,value);
            broadcastChanges();
            return true;
        }
        connector.setPositionOffset(axis == 0 ? value : connector.offsetX(),
                axis == 1 ? value : connector.offsetY(), axis == 2 ? value : connector.offsetZ());
        broadcastChanges();
        return true;
    }

    @Override
    public boolean stillValid(final Player player) {
        if (connector != null && connector.isRemoved()) return false;
        // The client-side instance has no block entity reference; the server validates distance.
        if (connector == null) return true;
        if (connector.getLevel() == null || connector.getLevel().getBlockEntity(blockPos) != connector) return false;
        var origin = blockPos.getCenter();
        var model = origin.add(connector.positionOffset());
        var body = dev.ryanhcode.sable.Sable.HELPER.getContaining(connector.getLevel(), blockPos);
        if (body != null) { origin = body.logicalPose().transformPosition(origin); model = body.logicalPose().transformPosition(model); }
        return Math.min(player.getEyePosition().distanceToSqr(origin), player.getEyePosition().distanceToSqr(model)) <= (freeLook?1024:64);
    }

    private double distanceToConnectorSqr(Player player) {
        var origin=blockPos.getCenter();
        var model=origin.add(connector.positionOffset());
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(connector.getLevel(),blockPos);
        if(body!=null){origin=body.logicalPose().transformPosition(origin);model=body.logicalPose().transformPosition(model);}
        return Math.min(player.getEyePosition().distanceToSqr(origin),player.getEyePosition().distanceToSqr(model));
    }

    @Override
    public void removed(final Player player) {
        freeLook=false;
        super.removed(player);
    }

    @Override
    public net.minecraft.world.item.ItemStack quickMoveStack(final Player player, final int index) {
        return net.minecraft.world.item.ItemStack.EMPTY;
    }
}
