package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge;
import com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig;
import com.shanhaii.omiyadashpanels.telemetry.InstrumentMappings;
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
public abstract class MixinInstrumentMappings implements InstrumentMappings {
    @Shadow private ModuleConfig config;
    @Unique private final Map<String, InstrumentChannelConfig> mappings$values = new LinkedHashMap<>();

    @Override public Map<String, InstrumentChannelConfig> mappings$channels() {
        return Collections.unmodifiableMap(mappings$values);
    }

    @Inject(method = "compileConfig", at = @At("TAIL"))
    private void mappings$append(CallbackInfo ci) { mappings$rebuild(); }

    @Inject(method = "loadData", at = @At("TAIL"))
    private void mappings$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<Boolean> cir) {
        mappings$rebuild();
        if((Object)this instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule)return;
        CompoundTag saved = tag.getCompound("config");
        for (InstrumentChannelConfig mapping : mappings$values.values()) {
            for (ModuleConfigValue<?, ?> value : mapping.values()) {
                if (saved.contains(value.getId())) value.load(saved.getCompound(value.getId()), registries);
            }
        }
    }

    @Unique private void mappings$rebuild() {
        ModuleConfig.Builder builder = new ModuleConfig.Builder();
        boolean vehicleController = (Object) this instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule;
        for (ModuleConfigValue<?, ?> value : config.getValues()) {
            if (!value.getId().startsWith("instrument_mapping_")) mappings$add(builder, value);
        }
        for (String channel : FloatInstrumentBridge.channels((Module) (Object) this)) {
            InstrumentChannelConfig mapping = mappings$values.computeIfAbsent(channel, c -> {
                var result = new InstrumentChannelConfig(c, vehicleController);
                if ((Object)this instanceof com.shanhaii.omiyadashpanels.instrument.Fitted fitted) {
                    for (var spec : fitted.instrument().definition.channels) {
                        if (spec.name.equals(c)) result.configure(spec.type.getSerializedName(), spec.source, spec.min, spec.max);
                    }
                }
                return result;
            });
            if(vehicleController){
                var controller=(com.shanhaii.dashpanels.reverser.content.TrainControlModule)(Object)this;
                for(var input:controller.vehicleParameters().inputs())if(input.channel().equals(channel))mapping.configure(input.type(),input.source(),input.minimum(),input.maximum());
            }else for (ModuleConfigValue<?, ?> value : mapping.values()) mappings$add(builder, value);
        }
        config = builder.build();
    }

    @Unique
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void mappings$add(ModuleConfig.Builder builder, ModuleConfigValue value) { builder.add(value); }
}
