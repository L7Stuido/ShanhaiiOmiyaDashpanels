package com.shanhaii.dashpanels.reverser.content;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IncandescentEnvelopeTest {
    @Test void warmsAndCoolsToExactlyZero() {
        var lamp=new IncandescentEnvelope();
        assertEquals(0,lamp.sample(false,0));
        lamp.sample(true,.01);
        float warm=lamp.sample(true,.1),hot=lamp.sample(true,1);
        assertTrue(warm>0&&warm<hot&&hot>.99);
        lamp.sample(false,1.01);
        assertTrue(lamp.sample(false,1.15)>0);
        assertEquals(0,lamp.sample(false,2.9));
    }
    @Test void returningOffscreenDoesNotReviveOldGlow() {
        var lamp=new IncandescentEnvelope();lamp.sample(true,0);assertTrue(lamp.sample(true,1)>.99);
        assertEquals(0,lamp.sample(false,20));
        assertEquals(0,lamp.sample(false,20.05));
    }
    @Test void fastToggleKeepsOnlyOneContinuousEnvelope() {
        var lamp=new IncandescentEnvelope();lamp.sample(true,0);float before=lamp.sample(false,.2);
        assertEquals(before,lamp.sample(true,.2));
        assertTrue(lamp.sample(false,.3)<=1);
        assertEquals(0,lamp.sample(false,2));
    }
}
