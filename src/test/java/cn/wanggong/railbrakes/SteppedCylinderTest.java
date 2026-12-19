package cn.wanggong.railbrakes;

import org.junit.jupiter.api.Test;

import static cn.wanggong.railbrakes.AirBrakeNetwork.steppedEmergency;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SteppedCylinderTest {
    @Test void automaticAdmissionUsesOnlyAvailableAirAndHoldsAppliedPressure() {
        var empty = AirBrakeNetwork.admitCylinder(0, 0, 0, 3);
        assertEquals(0, empty.bc());
        var held = AirBrakeNetwork.admitCylinder(450, 118, 0, 3);
        assertEquals(118, held.bc());
        var partial = AirBrakeNetwork.admitCylinder(450, 118, 2.1, 3);
        assertEquals(120, partial.bc());
        assertEquals(0, partial.auxiliary(), 1e-8);
    }

    @Test void fullPipeReductionOnSingleCarUsesChargedMainReservoir() {
        var step = AirBrakeNetwork.admitCylinder(846, 0, 0, 0);
        for (int tick = 0; tick < 128; tick++) {
            step = AirBrakeNetwork.admitCylinder(step.mr(), step.bc(), step.auxiliary(), 3.125);
        }
        assertEquals(400, step.bc());
        assertEquals(666, step.mr(), 1e-8);
    }

    @Test void emergencyReappliesWithLowAuxiliaryAndChargesOnlyOnce() {
        var step = steppedEmergency(810, 118, 0, 1);
        assertEquals(121.125, step.bc());
        for (int tick = 1; tick < 150; tick++) {
            step = steppedEmergency(step.mr(), step.bc(), step.auxiliary(), 1);
        }
        assertEquals(400, step.bc());
        assertEquals(810 - (400 - 118) * 0.45, step.mr(), 1e-8);
        assertEquals(0, step.auxiliary());
    }

    @Test void prechargedAuxiliaryWorksWithColdMainReservoir() {
        var step = steppedEmergency(0, 0, 500, 1);
        for (int tick = 1; tick < 128; tick++) {
            step = steppedEmergency(step.mr(), step.bc(), step.auxiliary(), 1);
        }
        assertEquals(400, step.bc());
        assertEquals(80, step.auxiliary(), 1e-8);
        assertEquals(0, step.mr());
    }

    @Test void insufficientAirLimitsAdmissionAndHoldsPressure() {
        var step = steppedEmergency(450, 118, 2.1, 10);
        assertEquals(120, step.bc());
        assertEquals(0, step.auxiliary(), 1e-8);
        assertEquals(step, steppedEmergency(step.mr(), step.bc(), step.auxiliary(), 10));
        assertEquals(0, steppedEmergency(0, 0, 0, 1).bc());
    }
}
