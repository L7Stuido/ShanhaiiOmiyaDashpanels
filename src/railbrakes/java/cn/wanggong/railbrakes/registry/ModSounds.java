package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Sound events used by the pneumatic control-state audio. */
public final class ModSounds {
    public static final DeferredRegister<SoundEvent> REGISTRY =
            DeferredRegister.create(Registries.SOUND_EVENT, RailBrakes.MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> MV_SERVICE_START = register("mv_service_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> MV_SERVICE_LOOP = register("mv_service_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MV_SERVICE_STOP = register("mv_service_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MV_RELEASE_START = register("mv_release_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> MV_RELEASE_LOOP = register("mv_release_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MV_RELEASE_STOP = register("mv_release_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> SINGLE_RELEASE_START = register("single_release_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> SINGLE_RELEASE_LOOP = register("single_release_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> SINGLE_RELEASE_STOP = register("single_release_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> EMERGENCY_START = register("emergency_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> EMERGENCY_LOOP = register("emergency_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> EMERGENCY_STOP = register("emergency_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> COMPRESSOR_START = register("compressor_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> COMPRESSOR_LOOP = register("compressor_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> COMPRESSOR_STOP = register("compressor_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> BP_VALVE_TOGGLE = register("bp_valve_toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> AUTOMATIC_NOTCH_L1 = register("automatic_notch_l1");
    public static final DeferredHolder<SoundEvent, SoundEvent> AUTOMATIC_NOTCH_SAUTO = register("automatic_notch_sauto");
    public static final DeferredHolder<SoundEvent, SoundEvent> AUTOMATIC_NOTCH_SPAUTO = register("automatic_notch_spauto");
    public static final DeferredHolder<SoundEvent, SoundEvent> AUTOMATIC_NOTCH_PAUTO = register("automatic_notch_pauto");
    public static final DeferredHolder<SoundEvent, SoundEvent> AUTOMATIC_NOTCH_C1 = register("automatic_notch_c1");
    public static final DeferredHolder<SoundEvent, SoundEvent> ABB_START = register("abbstart");
    public static final DeferredHolder<SoundEvent, SoundEvent> ABB_LOOP = register("abbloop");
    public static final DeferredHolder<SoundEvent, SoundEvent> ABB_STOP = register("abbstop");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATS_CHIME = register("ats_chime");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATS_CHIME_END = register("ats_chime_end");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATS_ALARM = register("ats_alarm");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATSWARN_START = register("atswarn_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATSWARN_LOOP = register("atswarn_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATSWARN_CHANGE = register("atswarn_change");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATSWARN_LOOP2 = register("atswarn_loop2");
    public static final DeferredHolder<SoundEvent, SoundEvent> ATSWARN_STOP = register("atswarn_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHORTWHISLE = register("shortwhisle");
    public static final DeferredHolder<SoundEvent, SoundEvent> LONGWHISLE_START = register("longwhisle_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> LONGWHISLE_LOOP = register("longwhisle_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> LONGWHISLE_STOP = register("longwhisle_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> HORN_START = register("horn_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> HORN_LOOP = register("horn_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> HORN_STOP = register("horn_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAMHORN_START = register("steamhorn_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAMHORN_LOOP = register("steamhorn_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAMHORN_STOP = register("steamhorn_stop");

    private static DeferredHolder<SoundEvent, SoundEvent> register(final String name) {
        final ResourceLocation id = ResourceLocation.fromNamespaceAndPath(RailBrakes.MOD_ID, name);
        return REGISTRY.register(name, () -> SoundEvent.createVariableRangeEvent(id));
    }

    private ModSounds() { }
}
