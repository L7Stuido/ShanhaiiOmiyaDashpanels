package com.shanhaii.omiyadashpanels.operations.shadow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShadowBrakesTest {
    private static final UUID HEAD = new UUID(0, 1);
    private static final UUID MIDDLE = new UUID(0, 2);
    private static final UUID TAIL = new UUID(0, 3);

    private static ShadowBrakes car(UUID body, boolean front, boolean rear) {
        return new ShadowBrakes(body, 350, body.equals(HEAD) ? 400 : 120, 830, front, rear, front, rear);
    }

    private static ShadowBrakes pressures(ShadowBrakes car, double bp, double bc, double mr) {
        return new ShadowBrakes(car.body(), bp, bc, mr, car.frontConnected(), car.rearConnected(),
                car.frontValve(), car.rearValve());
    }

    @Test void acceptsSingleAndHeterogeneousThreeCarStop() {
        var single = List.of(car(HEAD, false, false));
        assertTrue(ShadowBrakes.ready(single));
        var consist = List.of(car(HEAD, false, true), car(MIDDLE, true, true), car(TAIL, true, false));
        assertTrue(ShadowBrakes.ready(consist));
        assertTrue(ShadowBrakes.restored(consist, List.copyOf(consist)));
    }

    @Test void rejectsBadBodyAndEachInvalidPressureAtConstruction() {
        var single = car(HEAD, false, false);
        assertThrows(NullPointerException.class,
                () -> new ShadowBrakes(null, 350, 120, 830, false, false, false, false));
        for (double bad : new double[]{-0.01, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> pressures(single, bad, 120, 830));
            assertThrows(IllegalArgumentException.class, () -> pressures(single, 350, bad, 830));
            assertThrows(IllegalArgumentException.class, () -> pressures(single, 350, 120, bad));
        }
        assertThrows(IllegalArgumentException.class, () -> pressures(single, 500.001, 120, 830));
        assertThrows(IllegalArgumentException.class, () -> pressures(single, 350, 400.001, 830));
        assertThrows(IllegalArgumentException.class, () -> pressures(single, 350, 120, 900.001));
        assertTrue(ShadowBrakes.ready(List.of(pressures(single, 500, 400, 900))));
    }

    @Test void refusesEmptyMissingOrDuplicateCars() {
        var single = car(HEAD, false, false);
        assertFalse(ShadowBrakes.ready(null));
        assertFalse(ShadowBrakes.ready(List.of()));
        assertFalse(ShadowBrakes.ready(Arrays.asList(single, null)));
        assertFalse(ShadowBrakes.ready(List.of(car(HEAD, false, true), car(HEAD, true, false))));
        assertFalse(ShadowBrakes.restored(null, List.of(single)));
        assertFalse(ShadowBrakes.restored(List.of(single), null));
        assertFalse(ShadowBrakes.restored(List.of(), List.of()));
    }

    @Test void requiresAirSupplyAndHoldingPressureOnEveryCar() {
        var head = car(HEAD, false, true);
        var tail = car(TAIL, true, false);
        for (var bad : List.of(pressures(tail, 0, 0, 0), pressures(tail, 0, 400, 830),
                pressures(tail, 350, 0, 830), pressures(tail, 350, 120, 0),
                pressures(tail, Math.nextDown(70.0), 120, 830), pressures(tail, 350, Math.nextDown(100.0), 830),
                pressures(tail, 350, 120, 450))) {
            assertFalse(ShadowBrakes.ready(List.of(head, bad)));
        }
        assertTrue(ShadowBrakes.ready(List.of(head, pressures(tail, 70, 100, Math.nextUp(450.0)))));
    }

    @Test void rejectsEveryIndividualHoseOrCockFaultIncludingExposedEnds() {
        var consist = List.of(car(HEAD, false, true), car(MIDDLE, true, true), car(TAIL, true, false));
        for (int i = 0; i < consist.size(); i++) {
            var c = consist.get(i);
            for (int bit = 0; bit < 4; bit++) {
                var bad = new ArrayList<>(consist);
                bad.set(i, new ShadowBrakes(c.body(), c.bp(), c.bc(), c.reservoir(),
                        c.frontConnected() ^ (bit == 0), c.rearConnected() ^ (bit == 1),
                        c.frontValve() ^ (bit == 2), c.rearValve() ^ (bit == 3)));
                assertFalse(ShadowBrakes.ready(bad));
                assertFalse(ShadowBrakes.restored(consist, bad));
            }
        }
        // Both facing cocks closed or both ends removed remains an isolated pair of cars.
        assertFalse(ShadowBrakes.ready(List.of(car(HEAD, false, false), car(TAIL, false, false))));
        assertFalse(ShadowBrakes.ready(List.of(
                new ShadowBrakes(HEAD, 350, 400, 830, false, true, false, false),
                new ShadowBrakes(TAIL, 350, 120, 830, true, false, false, false))));
    }

    @Test void restorationRequiresSameCarsInSameOrderEvenWhenBothConsistsAreReady() {
        var before = List.of(car(HEAD, false, true), car(TAIL, true, false));
        var reversed = List.of(car(TAIL, false, true), car(HEAD, true, false));
        assertTrue(ShadowBrakes.ready(reversed));
        assertFalse(ShadowBrakes.restored(before, reversed));
        assertFalse(ShadowBrakes.restored(before, List.of(car(HEAD, false, true), car(MIDDLE, true, false))));
        assertFalse(ShadowBrakes.restored(before, List.of(car(HEAD, false, false))));
    }

    @Test void restorationChecksBothSignsOfToleranceForEachPressureOnRearCar() {
        var head = car(HEAD, false, true);
        var tail = car(TAIL, true, false);
        var before = List.of(head, tail);
        for (int sign : new int[]{-1, 1}) {
            double edge = sign * 0.5;
            var limit = pressures(tail, 350 + edge, 120 + edge, 830 + edge);
            assertTrue(ShadowBrakes.restored(before, List.of(head, limit)));
            double outside = sign * 0.501;
            for (var changed : List.of(pressures(tail, 350 + outside, 120, 830),
                    pressures(tail, 350, 120 + outside, 830), pressures(tail, 350, 120, 830 + outside))) {
                assertFalse(ShadowBrakes.restored(before, List.of(head, changed)));
            }
        }
    }

    @Test void toleranceCannotMaskLossOfReadinessOnEitherSide() {
        var c = car(HEAD, false, false);
        var valid = List.of(pressures(c, 350, 100, 830));
        var invalid = List.of(pressures(c, 350, 99.9, 830));
        assertFalse(ShadowBrakes.restored(valid, invalid));
        assertFalse(ShadowBrakes.restored(invalid, valid));
    }
}
