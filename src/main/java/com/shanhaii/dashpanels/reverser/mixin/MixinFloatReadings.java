package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(Module.class)
public abstract class MixinFloatReadings implements FloatReadingStore {
    @Unique private final Map<String, Reading> readings$raw = new LinkedHashMap<>();
    @Override public Map<String, Reading> readings$values() { return readings$raw; }

    @Inject(method = "saveData", at = @At("RETURN"))
    private void readings$save(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<Boolean> cir) {
        CompoundTag values = new CompoundTag();
        readings$raw.forEach((channel, reading) -> {
            CompoundTag value = new CompoundTag();
            value.putDouble("value", reading.value());
            value.putDouble("maximum", reading.maximum());
            value.putString("unit", reading.unit());
            value.putString("source", reading.sourceChannel());
            values.put(channel, value);
        });
        tag.put("shanhaii_float_readings", values);
    }

    @Inject(method = "loadData", at = @At("RETURN"))
    private void readings$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<Boolean> cir) {
        readings$raw.clear();
        CompoundTag values = tag.getCompound("shanhaii_float_readings");
        for (String channel : values.getAllKeys()) {
            if (readings$raw.size() >= 64 || channel.length() > 128) break;
            CompoundTag value = values.getCompound(channel);
            if (!value.contains("value", Tag.TAG_ANY_NUMERIC)) continue;
            Reading reading = new Reading(value.getDouble("value"), value.getString("unit"),
                    value.getDouble("maximum"), value.getString("source"));
            if (reading.valid()) readings$raw.put(channel, reading);
        }
    }
}
