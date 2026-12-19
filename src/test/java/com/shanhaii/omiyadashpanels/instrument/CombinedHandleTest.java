package com.shanhaii.omiyadashpanels.instrument;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombinedHandleTest {
    @Test void oneCommandAcrossAllNotches() {
        var handle = new CombinedHandle();
        for (int n = -8; n <= 5; n++) {
            assertEquals(0, handle.signal(n, 0) * handle.signal(n, 1));
            assertEquals(n, handle.axis((float)(2 * handle.travel(n) - 1)));
            assertEquals(n + 8, handle.index(n));
        }
        assertEquals(15, handle.signal(-8, 1));
        assertEquals(0, handle.signal(0, 1));
        assertEquals(3, handle.signal(1, 0));
        assertEquals(-7, handle.brakeCommand(1, false));
        assertEquals(-8, handle.brakeCommand(1, true));
        assertEquals("EB 非常", handle.label(-8));
    }

    @Test void inverseTravelAndShortBrakeRange() {
        var handle = new CombinedHandle();
        handle.pullPower = false;
        handle.power = new int[]{4, 8, 12, 15};
        handle.brake = new int[]{4, 8, 14};
        handle.validate();
        assertEquals(4, handle.axis(-1));
        assertEquals(-3, handle.axis(1));
        assertEquals(0, handle.travel(4));
        assertEquals(1, handle.travel(-3));
        assertEquals(.5, handle.travel(0));
        assertEquals(-3, handle.brakeCommand(1, false));
        assertEquals(-3, handle.brakeCommand(1, true));
        handle.brake = new int[]{0,15};
        assertThrows(IllegalArgumentException.class, handle::validate);
    }

    @Test void defaultNeutralAndPersistedDetent() {
        var d = new Instrument();
        d.template = Instrument.Template.LEVER;
        d.combined = new CombinedHandle();
        var b = new Instrument.Channel();
        b.name = "BRAKE";
        d.channels.add(b);
        var tag = new CompoundTag();
        tag.putString(InstrumentPack.KEY, "a".repeat(64));
        tag.putString("instrument_spec", Instrument.JSON.toJson(d));
        var original = new InstrumentState();
        original.load(tag);
        assertEquals(.5, original.values[0]);
        original.setNotch(-4);
        original.save(tag);
        var restored = new InstrumentState();
        restored.load(tag);
        assertEquals(-4, restored.notch());
        assertEquals(.25, restored.values[0]);
        assertEquals(8d/15, restored.values[1]);
        d.template = Instrument.Template.POWER;
        assertThrows(IllegalArgumentException.class, d::validate);
    }
}
