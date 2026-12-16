package com.shanhaii.dashpanels.reverser.content;

/** Read the vehicle's own number without assigning the active consist service to the end. */
public final class VehicleEndIdentity {
    private VehicleEndIdentity() {}

    public static String localTrainNumber(TrainControlModule cab) {
        return cab.separateDisabled() ? "" : cab.separateNumber().strip();
    }
}
