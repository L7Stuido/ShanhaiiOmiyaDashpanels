package jp.omiyalab.omiyasignals.mixin.compat.simurail;

import java.util.UUID;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;

import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.compat.SimurailSignalHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(value = SignalEdgeGroup.class, priority = 500)
public abstract class SimurailSignalEdgeGroupMixin implements SimurailSignalHook {
    @Unique
    private static final ThreadLocal<UUID> OMIYA_SIMURAIL_QUERY_ROOT = new ThreadLocal<>();

    @Shadow
    public UUID id;

    @Unique
    @Override
    public boolean omiya$simurailSignalHookLoaded() {
        return true;
    }

    @Inject(
        method = "simurail$isOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;)Z",
        at = @At("HEAD"), remap = false, require = 0
    )
    private void omiya$beginBogeyQuery(PhysicsBogeyBlockEntity bogey, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_SIMURAIL_QUERY_ROOT.set(id);
    }

    @Inject(
        method = "simurail$isOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;)Z",
        at = @At("RETURN"), remap = false, require = 0
    )
    private void omiya$endBogeyQuery(PhysicsBogeyBlockEntity bogey, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_SIMURAIL_QUERY_ROOT.remove();
    }

    @Inject(
        method = "simurail$isOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyGroup;)Z",
        at = @At("HEAD"), remap = false, require = 0
    )
    private void omiya$beginBogeyGroupQuery(PhysicsBogeyGroup group, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_SIMURAIL_QUERY_ROOT.set(id);
    }

    @Inject(
        method = "simurail$isOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyGroup;)Z",
        at = @At("RETURN"), remap = false, require = 0
    )
    private void omiya$endBogeyGroupQuery(PhysicsBogeyGroup group, CallbackInfoReturnable<Boolean> cir) {
        OMIYA_SIMURAIL_QUERY_ROOT.remove();
    }

    @Inject(
        method = "simurail$isThisOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;)Z",
        at = @At("HEAD"), cancellable = true, remap = false, require = 0
    )
    private void omiya$manualClosureForBogey(PhysicsBogeyBlockEntity bogey, CallbackInfoReturnable<Boolean> cir) {
        if (DispatchManager.isSectionClosed(id, OMIYA_SIMURAIL_QUERY_ROOT.get())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(
        method = "simurail$isThisOccupiedUnless(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyGroup;)Z",
        at = @At("HEAD"), cancellable = true, remap = false, require = 0
    )
    private void omiya$manualClosureForBogeyGroup(PhysicsBogeyGroup group, CallbackInfoReturnable<Boolean> cir) {
        if (DispatchManager.isSectionClosed(id, OMIYA_SIMURAIL_QUERY_ROOT.get())) {
            cir.setReturnValue(true);
        }
    }
}
