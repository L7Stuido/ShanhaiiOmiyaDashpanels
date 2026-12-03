package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.ModuleTransformAccess;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Adds Shanhaii transform settings to DashPanels modules without editing DashPanels. */
@Mixin(Module.class)
public abstract class MixinModuleTransform implements ModuleTransformAccess, com.shanhaii.dashpanels.reverser.content.ModuleIdentity {
    @Unique private java.util.UUID sorr$moduleId=java.util.UUID.randomUUID();
    @Override public java.util.UUID moduleId(){return sorr$moduleId;}
    @org.spongepowered.asm.mixin.injection.Inject(method="saveData",at=@At("HEAD"))
    private void sorr$saveIdentity(net.minecraft.nbt.CompoundTag n,net.minecraft.core.HolderLookup.Provider r,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci){n.putUUID("sorr_module_id",sorr$moduleId);}
    @org.spongepowered.asm.mixin.injection.Inject(method="loadData",at=@At("HEAD"))
    private void sorr$loadIdentity(net.minecraft.nbt.CompoundTag n,net.minecraft.core.HolderLookup.Provider r,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci){
        if(n.hasUUID("sorr_module_id"))sorr$moduleId=n.getUUID("sorr_module_id");
    }
    @Unique
    private final ModuleConfigValue.Vec3Value shanhaii$offset =
            new ModuleConfigValue.Vec3Value("offset", Vec3.ZERO);
    @Unique
    private final ModuleConfigValue.Vec3Value shanhaii$rotation =
            new ModuleConfigValue.Vec3Value("rotation", Vec3.ZERO);

    @Redirect(
            method = "compileConfig",
            at = @At(value = "INVOKE", target =
                    "Lmoth/boxxed/panels/api/module/config/ModuleConfig$Builder;build()" +
                            "Lmoth/boxxed/panels/api/module/config/ModuleConfig;")
    )
    private ModuleConfig shanhaii$addTransformConfig(ModuleConfig.Builder builder) {
        if (!((ModuleTransformAccess) (Object) this).hasNativeTransformConfig()) {
            builder.add(shanhaii$offset);
            builder.add(shanhaii$rotation);
        }
        return builder.build();
    }

    @Override
    public ModuleConfigValue.Vec3Value offsetConfig() {
        return shanhaii$offset;
    }

    @Override
    public ModuleConfigValue.Vec3Value rotationConfig() {
        return shanhaii$rotation;
    }
}
