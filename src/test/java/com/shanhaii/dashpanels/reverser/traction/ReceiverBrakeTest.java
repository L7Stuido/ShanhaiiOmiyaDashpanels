package com.shanhaii.dashpanels.reverser.traction;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiverBrakeTest {
    private final UUID lead = UUID.randomUUID();
    private final ReceiverBrake brake = new ReceiverBrake();

    @Test void movingSplitHoldsThroughStopUntilTakeover() {
        assertTrue(brake.update(lead, true, 4.32, false));
        assertTrue(brake.update(null, false, 4.32, false));
        assertTrue(brake.holding());
        assertTrue(brake.update(null, false, .5, true));
        assertTrue(brake.update(null, false, 0, false));
        assertFalse(brake.update(null, false, 0, true));
        assertFalse(brake.holding());
    }

    @Test void yardUncouplingAndStandaloneDoNotTrip() {
        assertFalse(brake.update(null, false, 3, false));
        brake.update(lead, true, 0, false);
        assertFalse(brake.update(null, false, .01, false));
        assertFalse(brake.holding());
    }

    @Test void cableFirstThenMechanicalLossAndRestoration() {
        brake.update(lead, true, 5, false);
        assertTrue(brake.update(null, true, 5, false));
        assertFalse(brake.holding());
        assertTrue(brake.update(null, false, 4, false));
        assertTrue(brake.holding());
        brake.update(null, true, 0, false);
        assertTrue(brake.holding());
        brake.update(lead, true, 0, false);
        assertFalse(brake.holding());
    }
}
