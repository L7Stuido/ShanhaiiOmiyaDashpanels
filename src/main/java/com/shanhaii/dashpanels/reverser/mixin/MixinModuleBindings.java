package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.controls.ControlAdapters;
import com.shanhaii.omiyadashpanels.controls.KeyBindingValue;
import com.shanhaii.omiyadashpanels.controls.ModuleBindings;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(Module.class)
public abstract class MixinModuleBindings implements ModuleBindings {
    @Shadow private ModuleConfig config;
    @Unique private final Map<String, KeyBindingValue> controls$keys = new LinkedHashMap<>();

    @Override
    public Map<String, KeyBindingValue> controls$bindings() {
        return Collections.unmodifiableMap(controls$keys);
    }

    @Inject(method = "compileConfig", at = @At("TAIL"))
    private void controls$appendBindings(CallbackInfo ci) {
        controls$rebuildConfig();
    }

    @Inject(method = "loadData", at = @At("TAIL"))
    private void controls$restoreDynamicActions(CompoundTag tag, HolderLookup.Provider registries,
                                                CallbackInfoReturnable<Boolean> cir) {
        // Options such as push-button count load after compileConfig, so their actions can grow.
        controls$rebuildConfig();
        CompoundTag configTag = tag.getCompound("config");
        for (KeyBindingValue value : controls$keys.values()) {
            if (configTag.contains(value.getId())) {
                value.load(configTag.getCompound(value.getId()), registries);
            }
        }
    }

    @Unique
    private void controls$rebuildConfig() {
        ModuleConfig.Builder builder = new ModuleConfig.Builder();
        for (ModuleConfigValue<?, ?> value : config.getValues()) {
            if ((Object)this instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule
                    && !value.getId().equals("offset") && !value.getId().equals("rotation")) continue;
            if (value.getId().startsWith("control_key_")) {
                continue;
            }
            controls$addValue(builder, value);
        }
        for (String action : ControlAdapters.actions((Module) (Object) this)) {
            builder.add(controls$keys.computeIfAbsent(action, KeyBindingValue::new));
        }
        config = builder.build();
    }

    @Unique
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void controls$addValue(ModuleConfig.Builder builder, ModuleConfigValue value) {
        builder.add(value);
    }
}
