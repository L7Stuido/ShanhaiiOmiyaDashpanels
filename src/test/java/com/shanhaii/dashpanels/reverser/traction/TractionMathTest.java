package com.shanhaii.dashpanels.reverser.traction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TractionMathTest {
    @Test
    void accelerationFollowsRemainingNotchSpeed() {
        TractionSettings settings = TractionSettings.DEFAULT;
        assertEquals(8_000, TractionMath.demand(settings, .5, 0, 1, 10_000), 1e-6);
        assertEquals(4_000, TractionMath.demand(settings, .5, settings.maxKmh() / 3.6 * .25, 1, 10_000), 1e-6);
        assertEquals(0, TractionMath.demand(settings, .5, settings.maxKmh() / 3.6 * .5, 1, 10_000), 1e-6);
        assertEquals(8_000, TractionMath.demand(settings, .5, 0, -1, 10_000), 1e-6);
    }

    @Test
    void brakeCapacityUsesBcAndAdhesionLimits() {
        assertEquals(30_000, TractionMath.brakeCapacity(1.5, 200, 40_000, 50_000), 1e-6);
        assertEquals(20_000, TractionMath.brakeCapacity(1.5, 400, 40_000, 20_000), 1e-6);
        assertEquals(0, TractionMath.brakeCapacity(1.5, 0, 40_000, 50_000), 1e-6);
    }
}
