package com.shanhaii.omiyadashpanels.controls.api;

import net.minecraft.core.BlockPos;

/** Receives sampled values from an external controller source. */
@FunctionalInterface
public interface ControlInputSink {
    /**
     * Sends a normalized current value. Buttons and direction actions use 0/1;
     * axis, axis_x and axis_y use -1..1. Positions identify panel blocks in their
     * Sable plot, and module/action names are validated again by the server.
     * Values are clamped to -1..1; invalid values are ignored. Duplicate targets
     * use the value with greatest magnitude, retaining the first value on ties.
     * A frame contains at most 64 unique target/action pairs.
     */
    void accept(BlockPos pos, String module, String action, float value);
}
