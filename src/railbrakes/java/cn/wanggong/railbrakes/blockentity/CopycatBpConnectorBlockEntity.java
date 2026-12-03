package cn.wanggong.railbrakes.blockentity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Stores the decorative material consumed by a copycat BPconnector without replacing its air-brake logic. */
public final class CopycatBpConnectorBlockEntity extends BpConnectorBlockEntity {
    private BlockState camouflageMaterial = Blocks.AIR.defaultBlockState();
    private ItemStack camouflageItem = ItemStack.EMPTY;

    public CopycatBpConnectorBlockEntity(final BlockPos pos, final BlockState state) {
        super(pos, state);
    }

    public boolean hasCamouflage() {
        return !camouflageMaterial.isAir();
    }

    public BlockState getCamouflageMaterial() {
        return camouflageMaterial;
    }

    public void setCamouflage(final BlockState material, final ItemStack consumedItem) {
        camouflageMaterial = material;
        camouflageItem = consumedItem.copyWithCount(1);
        sync();
    }

    /** Changes a directional copied material without consuming another item. */
    public void setCamouflageMaterial(final BlockState material) {
        camouflageMaterial = material;
        sync();
    }

    /** Clears the copied material and returns the exact one-item stack that was consumed. */
    public ItemStack removeCamouflage() {
        final ItemStack returned = camouflageItem.copy();
        camouflageMaterial = Blocks.AIR.defaultBlockState();
        camouflageItem = ItemStack.EMPTY;
        sync();
        return returned;
    }

    /** Used before creative-mode removal so the stored decoration is not duplicated. */
    public void discardCamouflage() {
        camouflageMaterial = Blocks.AIR.defaultBlockState();
        camouflageItem = ItemStack.EMPTY;
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!hasCamouflage()) return;
        tag.put("camouflage_material", NbtUtils.writeBlockState(camouflageMaterial));
        tag.put("camouflage_item", camouflageItem.saveOptional(registries));
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        camouflageMaterial = Blocks.AIR.defaultBlockState();
        camouflageItem = ItemStack.EMPTY;
        if (!tag.contains("camouflage_material")) return;
        camouflageMaterial = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK),
                tag.getCompound("camouflage_material"));
        camouflageItem = ItemStack.parseOptional(registries, tag.getCompound("camouflage_item"));
        if (camouflageMaterial.isAir()) camouflageItem = ItemStack.EMPTY;
    }
}
