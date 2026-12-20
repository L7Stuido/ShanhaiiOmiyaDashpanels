package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.consist.PlacementUndo;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.world.level.saveddata.SavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SavedData.class)
public abstract class MixinPlacementOperations {
    // A cab can be assigned and released in a single simulation tick.
    @Inject(method = "setDirty(Z)V", at = @At("HEAD"))
    private void omiya$observeOperations(boolean dirty, CallbackInfo ci) {
        if (dirty && (Object) this instanceof RailwayOperations operations) {
            PlacementUndo.operationsChanged(operations);
        }
    }
}
