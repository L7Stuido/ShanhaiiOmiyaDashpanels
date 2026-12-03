package jp.omiyalab.omiyasignals.mixin;

import java.util.UUID;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;

import jp.omiyalab.omiyasignals.DispatchManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SignalEdgeGroup.class)
public abstract class SignalEdgeGroupMixin {
    @Unique
    private static final ThreadLocal<UUID> OMIYA_QUERY_ROOT = new ThreadLocal<>();

    @Shadow
    public UUID id;

    @Inject(method = "isOccupiedUnless(Lcom/simibubi/create/content/trains/entity/Train;)Z", at = @At("HEAD"))
    private void omiya$beginTrainQuery(Train train, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_QUERY_ROOT.set(id);
    }

    @Inject(method = "isOccupiedUnless(Lcom/simibubi/create/content/trains/entity/Train;)Z", at = @At("RETURN"))
    private void omiya$endTrainQuery(Train train, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_QUERY_ROOT.remove();
    }

    @Inject(method = "isOccupiedUnless(Lcom/simibubi/create/content/trains/signal/SignalBoundary;)Z", at = @At("HEAD"))
    private void omiya$beginSignalQuery(SignalBoundary boundary, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_QUERY_ROOT.set(id);
    }

    @Inject(method = "isOccupiedUnless(Lcom/simibubi/create/content/trains/signal/SignalBoundary;)Z", at = @At("RETURN"))
    private void omiya$endSignalQuery(SignalBoundary boundary, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_QUERY_ROOT.remove();
    }

    @Inject(method = "isThisOccupiedUnless(Lcom/simibubi/create/content/trains/entity/Train;)Z", at = @At("HEAD"), cancellable = true)
    private void omiya$manualClosureForTrain(Train train, CallbackInfoReturnable<Boolean> cir) {
        if (DispatchManager.isSectionClosed(id, OMIYA_QUERY_ROOT.get())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isThisOccupiedUnless(Lcom/simibubi/create/content/trains/signal/SignalBoundary;)Z", at = @At("HEAD"), cancellable = true)
    private void omiya$manualClosureForSignal(SignalBoundary boundary, CallbackInfoReturnable<Boolean> cir) {
        if (DispatchManager.isSectionClosed(id, OMIYA_QUERY_ROOT.get())) {
            cir.setReturnValue(true);
        }
    }
}
