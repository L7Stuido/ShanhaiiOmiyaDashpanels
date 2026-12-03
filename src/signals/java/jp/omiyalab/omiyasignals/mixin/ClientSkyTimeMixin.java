package jp.omiyalab.omiyasignals.mixin;

import jp.omiyalab.omiyasignals.client.PersonalSkyTime;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.LevelTimeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelTimeAccess.class)
interface ClientSkyTimeMixin {
    @Inject(method = "getTimeOfDay", at = @At("HEAD"), cancellable = true)
    private void omiyasignals$personalSky(float partialTick, CallbackInfoReturnable<Float> result) {
        if ((Object)this instanceof ClientLevel world && PersonalSkyTime.active()) {
            result.setReturnValue(world.dimensionType().timeOfDay(PersonalSkyTime.tick()));
        }
    }
}
