package com.shanhaii.omiyadashpanels.crew.client;

import java.util.function.IntBinaryOperator;

/** Classify the visible player UVs once when importing a local skin. NativeImage colors are ABGR. */
final class PassengerPalette {
    private PassengerPalette() {}

    static boolean accepts(IntBinaryOperator pixel) {
        int visible = 0, warm = 0, vivid = 0;
        for (int y=0;y<8;y++) {
            for (int x=0;x<8;x++) {
                int color = composite(pixel,8+x,8+y,32,0);
                if ((color>>>24)<128) continue;
                visible++;
                if (saturated(color)) vivid++;
                // Hair and hats commonly cover the upper half. Sample cheeks, nose and chin.
                if (y>=4 && x>0 && x<7 && complexion(color)) warm++;
            }
        }
        if (visible<52 || vivid>=24) return false;
        // A costume can leave a normal face visible while covering the back and sides.
        int head = vivid;
        for (int y=8;y<16;y++) {
            for (int x=0;x<32;x++) {
                if (x>=8 && x<16) continue;
                if (saturated(composite(pixel,x,y,32,0))) head++;
            }
        }
        int brightClothing = 0;
        for (int y=20;y<32;y++) {
            for (int x=20;x<28;x++) {
                if (saturated(composite(pixel,x,y,0,16))) brightClothing++;
            }
        }
        if (head>=64 && brightClothing>=48) return false;
        return warm>=7 || warm>=3 && vivid<12 && brightClothing<48;
    }

    private static int composite(IntBinaryOperator pixel, int x, int y, int du, int dv) {
        int outer = pixel.applyAsInt(x+du,y+dv);
        return (outer>>>24)>=128 ? outer : pixel.applyAsInt(x,y);
    }

    private static boolean complexion(int color) {
        int r = color & 255, g = color>>>8 & 255, b = color>>>16 & 255;
        return r>=38 && r>=g+5 && r>b+6 && g+8>=b && g*3>=r && r-b<158;
    }

    private static boolean saturated(int color) {
        int r = color & 255, g = color>>>8 & 255, b = color>>>16 & 255;
        int high = Math.max(r,Math.max(g,b)), low = Math.min(r,Math.min(g,b));
        return (color>>>24)>=128 && high>=135 && 100*low<=32*high;
    }
}
