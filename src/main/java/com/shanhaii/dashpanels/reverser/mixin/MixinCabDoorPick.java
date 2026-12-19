package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.cab.CabDoorRay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="jp.omiyalab.trainlighting.vehicle.PlacedDoors",remap=false)
abstract class MixinCabDoorPick {
    @WrapMethod(method="pick",require=0)
    @Coerce
    private Object omiya$manualDoor(Player player,double now,Operation<Object> original) {
        if (player instanceof ServerPlayer driver && driver.isPassenger() && driver.getMainHandItem().isEmpty()) {
            var session=ControlSessions.session(driver);
            if (session!=null && session.seated() && CabDoorRay.driver(session.ticket()))
                return CabDoorRay.trace(session.ticket(),()->original.call(player,now));
        }
        return original.call(player,now);
    }

    @Inject(method="pickLocal",at=@At("HEAD"),cancellable=true,require=0)
    private void omiya$ownBody(CallbackInfoReturnable<Object> result) {
        if (CabDoorRay.active() && !CabDoorRay.sameCar(this)) result.setReturnValue(null);
    }
}
