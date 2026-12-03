package com.shanhaii.omiyadashpanels.pantograph.mixin;

import com.shanhaii.omiyadashpanels.pantograph.PantographOffsets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(targets="com.george_vi.electroenergetics.content.railway_electrification.pantograph.PantographBlock",remap=false)
public abstract class PantographBlockOffsetMixin {
    // Insulators are a baked block model, while the frame/arms use the native BER.
    // Render both in the BER so no part remains at the logical anchor after translation.
    protected net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state){
        return net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED;
    }
    @Inject(method="getShape",at=@At("RETURN"),cancellable=true)
    private void sorr$shape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context,CallbackInfoReturnable<VoxelShape> cir){
        Vec3 offset=PantographOffsets.offset(level.getBlockEntity(pos));cir.setReturnValue(cir.getReturnValue().move(offset.x,offset.y,offset.z));
    }
    @Inject(method="getNodePosition",at=@At("RETURN"),cancellable=true)
    private void sorr$node(Level level,BlockPos pos,BlockState state,int id,CallbackInfoReturnable<Vec3> cir){if(cir.getReturnValue()!=null)cir.setReturnValue(cir.getReturnValue().add(PantographOffsets.offset(level.getBlockEntity(pos))));}
    @Inject(method="getNodePositions",at=@At("RETURN"),cancellable=true)
    private void sorr$nodes(Level level,BlockPos pos,BlockState state,CallbackInfoReturnable<Map<Integer,Vec3>> cir){
        Vec3 offset=PantographOffsets.offset(level.getBlockEntity(pos));var result=new HashMap<Integer,Vec3>();cir.getReturnValue().forEach((id,p)->result.put(id,p.add(offset)));cir.setReturnValue(result);
    }
}
