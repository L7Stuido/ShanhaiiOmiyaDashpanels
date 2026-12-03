package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.operations.CouplerInhibit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity",remap=false)
public abstract class MixinAutomaticCoupler implements CouplerInhibit {
    @Unique private volatile boolean sorr$uncoupled;
    public void sorr$inhibit(boolean value){sorr$uncoupled=value;((net.minecraft.world.level.block.entity.BlockEntity)(Object)this).setChanged();}
    public boolean sorr$inhibited(){return sorr$uncoupled;}
    @Inject(method="isPowered",at=@At("RETURN"),cancellable=true)
    private void inhibit(CallbackInfoReturnable<Boolean> cir){if(sorr$uncoupled)cir.setReturnValue(true);}
    @Inject(method="write",at=@At("TAIL"))
    private void save(CompoundTag tag,HolderLookup.Provider registries,boolean client,CallbackInfo ci){tag.putBoolean("sorr_uncoupled",sorr$uncoupled);}
    @Inject(method="read",at=@At("TAIL"))
    private void load(CompoundTag tag,HolderLookup.Provider registries,boolean client,CallbackInfo ci){sorr$uncoupled=tag.getBoolean("sorr_uncoupled");}
}
