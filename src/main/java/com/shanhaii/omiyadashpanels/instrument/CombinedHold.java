package com.shanhaii.omiyadashpanels.instrument;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;

/** Same vertical mouse scale as the native notch controller. */
public final class CombinedHold extends ModuleHoldInteraction<Instruments.Control> {
    private double cursor;
    private int requested;

    @Override public void start() {
        requested = module.position();
        cursor = requested;
    }

    @Override public boolean activeMouseMove(double yaw, double pitch) {
        CombinedHandle handle = module.combined();
        if (handle == null || !Double.isFinite(pitch)) return false;
        cursor = Math.clamp(cursor + (handle.pullPower ? pitch : -pitch) / 18, -handle.brake.length, handle.power.length);
        int next = (int)Math.round(cursor);
        if (next != requested) {
            requested = next;
            CompoundTag tag = new CompoundTag();
            tag.putInt("combined_notch", next);
            update(tag);
        }
        return true;
    }

    @Override public void release() {}
    @Override public void stop() {}
}
