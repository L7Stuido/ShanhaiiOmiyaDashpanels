package com.shanhaii.dashpanels.reverser.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.shanhaii.omiyadashpanels.controls.client.ControlClient;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.InputEvent;

@Pseudo
@Mixin(targets="jp.omiyalab.trainlighting.vehicle.VehicleDoorClient",remap=false)
abstract class MixinCabDoorUse {
    @WrapMethod(method="use",require=0)
    private static void omiya$debounce(InputEvent.InteractionKeyMappingTriggered event,Operation<Void> original) {
        var mc=Minecraft.getInstance();
        boolean door=event.isUseItem() && !event.isCanceled() && ControlClient.doorTicket(mc)!=null;
        if (door && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK
                && com.shanhaii.dashpanels.reverser.content.client.PanelPicking.cabPanel(hit.getBlockPos())) return;
        original.call(event);
        if (door && event.isCanceled()) ControlClient.doorUsed();
    }
}
