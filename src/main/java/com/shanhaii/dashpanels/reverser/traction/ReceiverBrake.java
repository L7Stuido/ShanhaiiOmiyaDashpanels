package com.shanhaii.dashpanels.reverser.traction;

import java.util.UUID;

/** A direct brake hold for a moving powered receiver separated from its consist.
 * Air cocks, BP and BC remain exclusively under RailBrakes control. */
final class ReceiverBrake {
    private UUID lead;
    private UUID wire;
    private boolean holding;

    UUID lead() { return lead; }
    UUID wire() { return wire; }
    boolean holding() { return holding; }

    /** Returns whether the body still has a lead to watch or a stop to hold. */
    boolean update(UUID source, boolean attached, double speed, boolean localDriver) {
        wire = source;
        if (source != null && attached) {
            lead = source;
            holding = false;
            return true;
        }
        if (lead == null) return false;
        boolean stopped = Math.abs(speed) <= .05;
        if (holding) {
            if (stopped && localDriver) holding = false;
            return holding;
        }
        if (stopped) return false;
        if (!attached && source == null) holding = true;
        return true;
    }
}
