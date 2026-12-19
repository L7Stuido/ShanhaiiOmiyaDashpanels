package com.shanhaii.dashpanels.reverser.traction;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticFiremanTest {
    @Test void manualDriverDoesNotReplaceAutomaticFiring() {
        assertTrue(SteamDrive.automaticFiring(true,false,false,false));
        assertFalse(SteamDrive.automaticFiring(true,true,false,false));
        assertFalse(SteamDrive.automaticFiring(false,false,false,false));
    }

    @Test void automaticTrainRequiresConfirmedHandoverAndVacantSeat() {
        assertFalse(SteamDrive.automaticFiring(true,false,true,false));
        assertTrue(SteamDrive.automaticFiring(true,false,true,true));
        assertFalse(SteamDrive.automaticFiring(true,true,true,true));
        assertFalse(SteamDrive.automaticFiring(false,false,true,true));
    }
}
