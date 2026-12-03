package com.shanhaii.omiyadashpanels.pantograph.mixin;

import com.shanhaii.omiyadashpanels.pantograph.*;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.*;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ray-test the displaced base even when its new location lies outside the original block voxel. */
@Mixin(value=GameRenderer.class,priority=800)
public abstract class PantographPickingMixin {
    @Inject(method="pick",at=@At("TAIL"))
    private void sorr$pick(float partial,CallbackInfo ci){
        var mc=Minecraft.getInstance();var p=mc.player;if(p==null||mc.level==null)return;
        var eye=SableCompanion.INSTANCE.getEyePositionInterpolated(p,partial);var end=eye.add(p.getViewVector(partial).scale(p.blockInteractionRange()));
        var result=mc.hitResult;
        double best=result==null||result.getType()==HitResult.Type.MISS?Double.POSITIVE_INFINITY:SableCompanion.INSTANCE.distanceSquaredWithSubLevels(p.level(),eye,result.getLocation());
        for(var be:PantographOffsets.clientEntities(mc.level)){
            var a=new Vector3d(eye.x,eye.y,eye.z);var b=new Vector3d(end.x,end.y,end.z);var body=SableCompanion.INSTANCE.getContainingClient(be);
            if(body!=null){body.renderPose(partial).transformPositionInverse(a);body.renderPose(partial).transformPositionInverse(b);}
            Vec3 start=new Vec3(a.x,a.y,a.z),finish=new Vec3(b.x,b.y,b.z);
            var shape=be.getBlockState().getShape(be.getLevel(),be.getBlockPos());var hit=shape.clip(start,finish,be.getBlockPos());
            if(hit==null)continue;double distance=start.distanceToSqr(hit.getLocation());
            if(distance<=best+1e-6){best=distance;result=new BlockHitResult(hit.getLocation().subtract(PantographOffsets.offset(be)),hit.getDirection(),be.getBlockPos(),false);}
        }
        mc.hitResult=result;
    }
}
