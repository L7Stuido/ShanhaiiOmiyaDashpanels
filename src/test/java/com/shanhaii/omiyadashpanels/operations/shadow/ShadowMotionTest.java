package com.shanhaii.omiyadashpanels.operations.shadow;

import com.shanhaii.omiyadashpanels.operations.shadow.ShadowMotion.State;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.shanhaii.omiyadashpanels.operations.shadow.ShadowMotion.advance;
import static org.junit.jupiter.api.Assertions.*;

class ShadowMotionTest {
    private static final State REST = new State(0, 0);
    private static final double EPS = 1e-9;

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 0, 0.01})
    void appliesGradeOnceToBothPhases(double grade) {
        State launch = advance(REST, 100, 20, 0.55, 0.82, grade, 10);
        double drive = 0.55 - 9.81 * grade;
        assertEquals(drive * 0.5, launch.speed(), EPS);
        assertEquals(drive * 0.125, launch.position(), EPS);

        double brake = 0.82 + 9.81 * grade;
        double stop = 50 / brake;
        State rolling = new State(0, 10);
        State slowing = advance(rolling, stop, 20, 0.55, 0.82, grade, 10);
        assertEquals(10 - brake * 0.5, slowing.speed(), EPS);
        assertEquals(5 - brake * 0.125, slowing.position(), EPS);
        assertEquals(new State(stop, 0), advance(slowing, stop, 20, 0.55, 0.82, grade, 300));
        assertThrows(IllegalStateException.class,
                () -> advance(rolling, stop - 1e-6, 20, 0.55, 0.82, grade, 1));
    }

    @Test
    void switchesWithinOneTickEvenOnShortAuthority() {
        // 20 ms at +1, then 30 ms at -1, starting with 0.01 m/s.
        State end = advance(new State(0, 0.01), 0.00085, 10, 1, 1, 0, 1);
        assertEquals(0.00085, end.position(), EPS);
        assertEquals(0, end.speed(), EPS);
        assertEquals(new State(0.0001, 0), advance(REST, 0.0001, 20, 0.5, 0.82, -0.01, 1));
        assertEquals(REST, advance(REST, 0, 20, 0.5, 0.82, -0.01, 10));
    }

    @Test
    void integratesAccelerationCruiseAndBrakingAcrossCap() {
        State capped = advance(REST, 10, 0.02, 1, 1, 0, 1);
        assertEquals(0.0008, capped.position(), EPS);
        assertEquals(0.02, capped.speed(), EPS);
        assertEquals(new State(0.0006, 0), advance(REST, 0.0006, 0.02, 1, 1, 0, 1));
        State slowing = advance(new State(0, 1), 20, 0, 0.4, 1, 0, 1);
        assertEquals(0.95, slowing.speed(), EPS);
        assertEquals(0.04875, slowing.position(), EPS);
        State held = advance(slowing, 20, 0, 0.4, 1, 0, 30);
        assertEquals(0.5, held.position(), EPS);
        assertEquals(0, held.speed(), EPS);
    }

    @Test
    void insufficientClimbPowerCannotCauseReverseTravel() {
        assertEquals(REST, advance(REST, 50, 20, 0.05, 0.82, 0.01, 10));
        State stalled = advance(new State(0, 0.1), 50, 20, 0.05, 0.82, 0.01, 100);
        assertEquals(0.1 * 0.1 / (2 * 0.0481), stalled.position(), EPS);
        assertEquals(0, stalled.speed(), EPS);
    }

    @Test
    void infeasibleAuthorityFailsWithoutTeleportingOrClamping() {
        State moving = new State(50, 10);
        assertThrows(IllegalStateException.class, () -> advance(moving, 50, 20, 1, 1, 0, 1));
        assertThrows(IllegalStateException.class, () -> advance(moving, 100, 20, 1, 1, -0.01, 5));
        assertThrows(IllegalStateException.class, () -> advance(moving, 500, 20, 1, 0.09, -0.01, 10));
        assertThrows(IllegalStateException.class, () -> advance(REST, -1, 0, 1, 1, 0, 1));
        assertEquals(new State(50, 10), moving);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 0, 0.01})
    void batchesMatchEveryTenTicksToStopForBothConsists(double grade) {
        checkTrip(100 / 3.6, 114 / 315.48, 0.833333, grade);
        checkTrip(163 / 3.6, 48.0 / 252, 0.82, grade);
    }

    private static void checkTrip(double limit, double drive, double brake, double grade) {
        double stop = 15000.123;
        State single = new State(-1.25, 0);
        State five = single;
        State ten = single;
        boolean reachedLimit = false;
        for (int batch = 0; batch < 2000; batch++) {
            for (int i = 0; i < 10; i++) {
                State next = advance(single, stop, limit, drive, brake, grade, 1);
                assertTrue(next.position() >= single.position() && next.position() <= stop);
                assertTrue(next.speed() >= 0 && next.speed() <= limit);
                double change = next.speed() - single.speed();
                assertTrue(change <= (drive - 9.81 * grade) * 0.05 + EPS);
                assertTrue(change >= -(brake + 9.81 * grade) * 0.05 - EPS);
                reachedLimit |= next.speed() == limit;
                single = next;
            }
            for (int i = 0; i < 2; i++) five = advance(five, stop, limit, drive, brake, grade, 5);
            ten = advance(ten, stop, limit, drive, brake, grade, 10);
            assertEquals(single, five);
            assertEquals(single, ten);
            if (single.position() == stop) break;
        }
        assertTrue(reachedLimit);
        assertEquals(new State(stop, 0), single);
    }

    @Test
    void boundaryStopsAtVariousMileagesAndSpeeds() {
        for (double grade : new double[]{-0.01, 0, 0.01}) {
            double brake = 0.82 + 9.81 * grade;
            for (double start : new double[]{-50_000, 0, 1_000_000}) {
                for (double speed : new double[]{0.00005, 0.04, 1, 45.2}) {
                    State state = new State(start, speed);
                    double stop = start + speed * speed / (2 * brake);
                    for (int i = 0; i < 150 && state.speed() > 0; i++) {
                        State next = advance(state, stop, 46, 0.19, 0.82, grade, 10);
                        assertTrue(next.position() >= state.position() && next.position() <= stop);
                        assertTrue(next.speed() <= state.speed());
                        state = next;
                    }
                    assertEquals(new State(stop, 0), state);
                }
            }
        }
    }

    @Test
    void newlyShortenedAuthorityIsCheckedAgainstCurrentVelocity() {
        State running = advance(REST, 600, 25, 0.4, 0.82, 0, 200);
        double end = running.position() + running.speed() * running.speed() / (2 * 0.82);
        assertThrows(IllegalStateException.class, () -> advance(running, end - 0.001, 25, 0.4, 0.82, 0, 10));
        State stopped = advance(running, end, 25, 0.4, 0.82, 0, 100);
        assertEquals(new State(end, 0), stopped);
        assertTrue(advance(stopped, 600, 25, 0.4, 0.82, 0, 1).speed() > 0);
    }

    @Test
    void rejectsInvalidInputs() {
        assertThrows(IllegalArgumentException.class, () -> new State(0, -1));
        assertThrows(IllegalArgumentException.class, () -> new State(Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> advance(REST, 10, -1, 1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> advance(REST, 10, 1, 1, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> advance(REST, 10, 1, 1, 1, Double.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> advance(REST, 10, 1, 1, 1, 0, -1));
    }
}
