package com.shanhaii.omiyadashpanels.controls.api;

/**
 * A client-side source such as a joystick, MIDI device, or custom controller.
 * Register with ControlClient.registerSource from a client-only entry point.
 */
@FunctionalInterface
public interface ControlInputSource {
    /**
     * Called on the client tick thread during an active control session. Publish
     * the complete current state every time: omitted actions are released. Do
     * not retain the sink or call it from a device/background thread. Polling
     * should be quick; device I/O belongs in an independently buffered source.
     * A failed sample contributes no values for that tick.
     */
    void sample(ControlInputSink sink);
}
