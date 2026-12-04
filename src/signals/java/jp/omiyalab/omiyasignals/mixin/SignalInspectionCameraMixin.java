package jp.omiyalab.omiyasignals.mixin;

import jp.omiyalab.omiyasignals.client.SignalEditor;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class SignalInspectionCameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yaw,float pitch,float roll);
    @Shadow private boolean detached;

    @Inject(method="setup",at=@At("TAIL"))
    private void omiya$orbitSignal(BlockGetter world,Entity viewer,boolean thirdPerson,boolean reversed,float partial,CallbackInfo ci){
        if(!(Minecraft.getInstance().screen instanceof SignalEditor editor) || !editor.hasOrbit())return;
        Vec3 center=editor.orbitCenter(partial);
        Vec3 forward=Vec3.directionFromRotation(editor.orbitPitch(),editor.orbitYaw());
        var eye=center.subtract(forward.scale(editor.orbitRadius()));
        var hit=world.clip(new net.minecraft.world.level.ClipContext(center,eye,
                net.minecraft.world.level.ClipContext.Block.VISUAL,net.minecraft.world.level.ClipContext.Fluid.NONE,viewer){
            @Override public net.minecraft.world.phys.shapes.VoxelShape getBlockShape(net.minecraft.world.level.block.state.BlockState state,BlockGetter level,net.minecraft.core.BlockPos pos){
                if(editor.target().getBlockPos().equals(pos))return net.minecraft.world.phys.shapes.Shapes.empty();
                return super.getBlockShape(state,level,pos);
            }
        });
        if(hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)
            eye=center.subtract(forward.scale(Math.max(.05,center.distanceTo(hit.getLocation())-.12)));
        detached=true;
        setRotation(editor.orbitYaw(),editor.orbitPitch(),0);
        setPosition(eye);
    }
}
