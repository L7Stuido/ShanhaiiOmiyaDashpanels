package jp.omiyalab.omiyasignals.mixin;

import com.simibubi.create.content.trains.graph.TrackEdge;

import jp.omiyalab.omiyasignals.DispatchManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TrackEdge.class)
public abstract class TrackEdgeMixin {
    @Inject(method = "canTravelTo", at = @At("RETURN"), cancellable = true)
    private void omiya$applySwitchRoute(TrackEdge outgoing, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue() && !DispatchManager.isTransitionAllowed((TrackEdge) (Object) this, outgoing)) {
            cir.setReturnValue(false);
        }
    }
}
