package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.cab.CabDoorRay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.shanhaii.omiyadashpanels.controls.client.ControlClient;
import net.minecraft.client.Minecraft;

@Pseudo
@Mixin(targets="jp.omiyalab.trainlighting.vehicle.VehicleDoorTargets",remap=false)
abstract class MixinCabDoorTargets {
    // Seated camera interpolation can still contain the preceding view when use is pressed.
    // Match the server's PlacedDoors.pick direction for the interaction ray.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="update", require=0,
            at=@org.spongepowered.asm.mixin.injection.At(value="INVOKE",
            target="Lnet/minecraft/client/player/LocalPlayer;getViewVector(F)Lnet/minecraft/world/phys/Vec3;"))
    private static net.minecraft.world.phys.Vec3 omiya$mountedView(net.minecraft.world.phys.Vec3 view,
                                                                  Minecraft mc,float partial) {
        return CabDoorRay.active() && partial==1 ? mc.player.getLookAngle() : view;
    }

    @WrapMethod(method="update",require=0)
    private static void omiya$mountedTarget(Minecraft mc,float partial,Operation<Void> original) {
        var ticket=ControlClient.doorTicket(mc);
        if (ticket!=null) CabDoorRay.trace(ticket,()->original.call(mc,partial));
        else original.call(mc,partial);
    }
}
