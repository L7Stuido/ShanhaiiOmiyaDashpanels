package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.cab.CabDoorRay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

@Pseudo
@Mixin(targets="jp.omiyalab.trainlighting.vehicle.VehicleDoorModel",remap=false)
abstract class MixinCabDoorSeats {
    @ModifyExpressionValue(method="pick",at=@At(value="INVOKE",target="Ljp/omiyalab/trainlighting/vehicle/VehicleDoorModel;seats(Lmoe/plushie/armourers_workshop/core/math/OpenVector3f;)Ljava/util/List;"),require=0)
    private List<?> omiya$mountedDoorTargets(List<?> seats) {
        return CabDoorRay.active() ? List.of() : seats;
    }
}
