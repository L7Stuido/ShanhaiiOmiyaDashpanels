package com.shanhaii.omiyadashpanels.crew.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PassengerPaletteTest {
    // NativeImage uses ABGR. The hood covers the outer UVs of the head except the face.
    private static final int LIGHT = 0xffb6cdf1;
    private static final int DARK = 0xff243253;
    private static final int RED = 0xff2222e1;
    private static final int NAVY = 0xff403122;

    private boolean accepts(int face, int mask, int hood, int jacket) {
        return PassengerPalette.accepts((x, y) -> {
            if (y >= 8 && y < 16) {
                if (x >= 40 && x < 48) return mask;
                if (x >= 32) return hood;
                return x >= 8 && x < 16 ? face : NAVY;
            }
            if (x >= 20 && x < 28 && y >= 36 && y < 48) return jacket;
            return 0;
        });
    }

    @Test void acceptsLightAndDarkFacesInBrightClothing() {
        assertTrue(accepts(LIGHT, 0, 0, RED));
        assertTrue(accepts(DARK, 0, NAVY, RED));
    }

    @Test void rejectsBrightCostumeEvenWhenTheFaceIsVisible() {
        assertFalse(accepts(LIGHT, 0, RED, RED));
        assertTrue(accepts(LIGHT, 0, RED, NAVY));
    }

    @Test void rejectsCoveredOrMissingFaces() {
        assertFalse(accepts(LIGHT, RED, 0, NAVY));
        assertFalse(accepts(DARK, 0xff333333, 0, NAVY));
        assertFalse(accepts(0, 0, 0, 0));
        assertFalse(accepts(0xff10fa42, 0, 0, RED));
    }
}
