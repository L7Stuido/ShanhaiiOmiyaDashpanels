package com.shanhaii.omiyadashpanels.pantograph.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shanhaii.omiyadashpanels.pantograph.*;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(targets="com.george_vi.electroenergetics.content.railway_electrification.pantograph.PantographBlockEntity",priority=900,remap=false)
public abstract class PantographOffsetMixin extends SmartBlockEntity implements PantographOffsetAccess {
    @Unique private Vec3 sorr$offset=Vec3.ZERO;
    protected PantographOffsetMixin(BlockEntityType<?> type,BlockPos pos,BlockState state){super(type,pos,state);}
    @Override public Vec3 sorr$localOffset(){return sorr$offset;}
    @Override public void sorr$localOffset(Vec3 value){sorr$offset=value;invalidateRenderBoundingBox();}
    @Inject(method="read",at=@At("TAIL"))
    private void sorr$read(CompoundTag tag,HolderLookup.Provider registries,boolean client,CallbackInfo ci){sorr$localOffset(PantographOffsets.read(tag));}
    @Inject(method="write",at=@At("TAIL"))
    private void sorr$write(CompoundTag tag,HolderLookup.Provider registries,boolean client,CallbackInfo ci){PantographOffsets.write(tag,sorr$offset);}
    @Inject(method="tick",at=@At("HEAD"))
    private void sorr$tick(CallbackInfo ci){PantographOffsets.tick(this);}
    @ModifyExpressionValue(method={"handleOnClient","handleOnServer"},at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;",ordinal=0),require=2)
    private Vec3 sorr$contactOrigin(Vec3 original){return original.add(PantographOffsets.offset(this));}
    @Inject(method="getConnectorPos",at=@At("RETURN"),cancellable=true)
    private void sorr$connector(float extension,CallbackInfoReturnable<Vec3> cir){cir.setReturnValue(cir.getReturnValue().add(PantographOffsets.offset(this)));}
    @Inject(method="createRenderBoundingBox",at=@At("RETURN"),cancellable=true)
    private void sorr$bounds(CallbackInfoReturnable<AABB> cir){cir.setReturnValue(cir.getReturnValue().inflate(3));}
}
