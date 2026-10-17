package com.shanhaii.omiyadashpanels.api;

/** A module endpoint that can consume a continuous instrument value. */
public interface InstrumentReceiver {
    boolean receiveInstrumentReading(InstrumentDataSource.InstrumentReading reading);
}
