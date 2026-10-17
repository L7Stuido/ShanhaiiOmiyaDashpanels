package com.shanhaii.omiyadashpanels.telemetry;

import java.util.Map;

/** Per-receiver-channel mappings persisted in the installed module's configuration. */
public interface InstrumentMappings {
    Map<String, InstrumentChannelConfig> mappings$channels();
}
