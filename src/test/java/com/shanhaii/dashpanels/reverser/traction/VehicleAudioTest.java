package com.shanhaii.dashpanels.reverser.traction;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VehicleAudioTest {
    @Test void energizedEngineIdlesWithoutEffortAndPowerOffFadesOnlyTheDieselLayer() {
        assertEquals(.22, VehicleAudio.rpm(true, 0));
        assertEquals(1, VehicleAudio.rpm(true, 1));
        assertEquals(0, VehicleAudio.rpm(false, 0));
        var envelope = new TractionAudioEnvelope();
        for (int i = 0; i < 80; i++) envelope.step(4, 70, 0, 0, 0, 0, .05, true);
        var off = envelope.step(4, 70, 0, 0, 0, 0, .05, false);
        assertTrue(off.power().gain() > 0 && off.power().gain() < .16);
        for (int i = 0; i < 80; i++) off = envelope.step(4, 70, 0, 1, 0, 0, .05, false);
        assertTrue(off.power().gain() < .0001);
        assertTrue(off.wheel().gain() > 0 && off.wind().gain() > 0);
        for (int i = 0; i < 80; i++) off = envelope.step(4, 0, 0, 1, 0, 0, .05, false);
        assertTrue(off.wheel().gain() < .0001 && off.wind().gain() < .0001);
    }

    @Test void tractionCutAllowsRollingAndWindButDoesNotInventMotorPower() {
        var envelope = new TractionAudioEnvelope();
        var pull = envelope.step(2, 65, .8, 0, 1, 0, .05, true);
        assertTrue(pull.sync().gain() > 0);
        for (int i = 0; i < 40; i++) envelope.step(2, 65, 0, 1, 0, 0, .05, true);
        var coasting = envelope.step(2, 65, 0, 1, 0, 0, .05, true);
        assertTrue(coasting.power().gain() < .0001 && coasting.sync().gain() < .0001);
        assertTrue(coasting.wheel().gain() > 0 && coasting.wind().gain() > 0);
    }

    private double brake(double bc, boolean valid, boolean direct, double demand) {
        return new SimurailTractionBackend.Command(null, TractionSettings.DEFAULT, 0, 0,
                0, 0, 0, bc, valid, 4, 2, 1, false, 1, demand, direct, 0, -1).airBrake();
    }

    @Test void manualUsesLocalCylinderAndDirectUsesAppliedDemandEvenWithResidualPressure() {
        assertEquals(.25, brake(100, true, false, 1));
        assertEquals(0, brake(400, false, false, 0));
        assertEquals(0, brake(400, true, true, 0));
        assertEquals(.6, brake(0, false, true, .6));
        assertEquals(1, brake(410, true, false, 0));
        assertEquals(0, brake(Double.NaN, true, false, 0));
    }

    @Test void profileOnlyAndLegacySourcesEnableAudio() {
        var extra = new CompoundTag();
        assertFalse(VehicleAudio.configured(extra));
        extra.putString("omiya_audio_profile", "{\"version\":1,\"mode\":\"synth\",\"motor\":8}");
        assertTrue(VehicleAudio.configured(extra));
        extra.remove("omiya_audio_profile");
        extra.putInt("omiya_audio", 1);
        assertTrue(VehicleAudio.configured(extra));
    }

    @Test void loadTracksIndividualMotorOutput() {
        assertEquals(.5, TractionAudioModel.relativeEffort(25, 100));
        assertEquals(0, TractionAudioModel.relativeEffort(0, 100));
        assertEquals(0, TractionAudioModel.relativeEffort(25, 0));
        assertEquals(1, TractionAudioModel.relativeEffort(110, 100));
    }
}
