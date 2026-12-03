package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ReverserSounds {
    public static final int SOUNDBOX_SLOT_COUNT = 256;
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, ReverserAddon.MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> THROTTLE_START = register("throttle_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROTTLE_SWITCH = register("throttle_switch");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROTTLE_STOP = register("throttle_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> REVERSER_INPUT = register("reverser_input");
    public static final DeferredHolder<SoundEvent, SoundEvent> REVERSER_CHANGE = register("reverser_change");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_001 = register("soundbox/001");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_002 = register("soundbox/002");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_003 = register("soundbox/003");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_004 = register("soundbox/004");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_005 = register("soundbox/005");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_006 = register("soundbox/006");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_007 = register("soundbox/007");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_008 = register("soundbox/008");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_009 = register("soundbox/009");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_010 = register("soundbox/010");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_011 = register("soundbox/011");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_012 = register("soundbox/012");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_013 = register("soundbox/013");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_014 = register("soundbox/014");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_015 = register("soundbox/015");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUNDBOX_016 = register("soundbox/016");
    public static final DeferredHolder<SoundEvent, SoundEvent>[] SOUNDBOX_SLOTS = createSoundboxSlots();
    public static final DeferredHolder<SoundEvent, SoundEvent>[][] TRACTION = tractionSounds();
    public static final DeferredHolder<SoundEvent, SoundEvent> TRACTION_WIND = register("traction/wind");
    @SuppressWarnings("unchecked")
    private static DeferredHolder<SoundEvent,SoundEvent>[][] tractionSounds(){
        DeferredHolder<SoundEvent,SoundEvent>[][] result=new DeferredHolder[5][3];
        String[] names={"ef63","series189","keikyu_gto","hxd1b","diesel"};
        for(int i=0;i<names.length;i++){result[i][0]=register("traction/"+names[i]+"_wheel");result[i][1]=register("traction/"+names[i]+"_power");
            result[i][2]=i==2||i==3?register("traction/"+names[i]+"_sync"):result[i][1];}
        return result;
    }

    private ReverserSounds() {
    }

    @SuppressWarnings("unchecked")
    private static DeferredHolder<SoundEvent, SoundEvent>[] createSoundboxSlots() {
        DeferredHolder<SoundEvent, SoundEvent>[] slots =
                (DeferredHolder<SoundEvent, SoundEvent>[]) new DeferredHolder<?, ?>[SOUNDBOX_SLOT_COUNT];
        slots[0] = SOUNDBOX_001;
        slots[1] = SOUNDBOX_002;
        slots[2] = SOUNDBOX_003;
        slots[3] = SOUNDBOX_004;
        slots[4] = SOUNDBOX_005;
        slots[5] = SOUNDBOX_006;
        slots[6] = SOUNDBOX_007;
        slots[7] = SOUNDBOX_008;
        slots[8] = SOUNDBOX_009;
        slots[9] = SOUNDBOX_010;
        slots[10] = SOUNDBOX_011;
        slots[11] = SOUNDBOX_012;
        slots[12] = SOUNDBOX_013;
        slots[13] = SOUNDBOX_014;
        slots[14] = SOUNDBOX_015;
        slots[15] = SOUNDBOX_016;
        for (int slot = 17; slot <= SOUNDBOX_SLOT_COUNT; slot++) {
            slots[slot - 1] = register("soundbox/%03d".formatted(slot));
        }
        return slots;
    }

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(ReverserAddon.path(name)));
    }

    public static void register(IEventBus bus) {
        SOUNDS.register(bus);
    }
}
