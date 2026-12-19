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

    // Community uploads include empty templates, isolated limbs, masks and fluorescent costumes.
    static boolean commuter(IntBinaryOperator pixel) {
        int skin = 0, vivid = 0, eyes = 0, mask = 0, orange = 0;
        int[] cheeks = new int[32];
        for (int y=8;y<16;y++) {
            for (int x=8;x<16;x++) {
                int c = composite(pixel,x,y,32,0);
                if (saturated(c)) vivid++;
                int red = c & 255;
                if (y>=12 && complexion(c)) {
                    cheeks[skin++] = c;
                    if (red-(c>>>16 & 255)>90) orange++;
                }
                if (y>=12 && Math.max(c>>>8 & 255,c>>>16 & 255)>red+32) mask++;
                if (y>=11 && y<=13 && !complexion(c)) eyes++;
            }
        }
        if (skin<12 || vivid>7 || eyes<2 || mask>=3 || orange>12) return false;
        // A continuous face-coloured pelt extending down a leg is common on animal skins.
        int fur = 0;
        for (int y=20;y<32;y++) {
            for (int x=4;x<8;x++) {
                int leg = composite(pixel,x,y,0,16);
                for (int i=0;i<skin;i++) {
                    if (sameColor(leg,cheeks[i])) {
                        fur++;
                        break;
                    }
                }
            }
        }
        if (fur>=43) return false;
        int bright = 0, covered = 0;
        for (int y=20;y<32;y++) {
            for (int x=20;x<28;x++) {
                int c = composite(pixel,x,y,0,16);
                if ((c>>>24)>=128) covered++;
                if (saturated(c)) bright++;
            }
        }
        if (covered<92 || bright>26) return false;
        return limb(pixel,44,20,0,16) && limb(pixel,36,52,16,0)
                && limb(pixel,4,20,0,16) && limb(pixel,20,52,-16,0);
    }

    private static boolean sameColor(int a, int b) {
        return Math.abs((a & 255)-(b & 255))<24 && Math.abs((a>>>8 & 255)-(b>>>8 & 255))<24
                && Math.abs((a>>>16 & 255)-(b>>>16 & 255))<24;
    }

    private static boolean limb(IntBinaryOperator pixel, int u, int v, int du, int dv) {
        int covered = 0, vivid = 0;
        for (int y=v;y<v+12;y++) {
            for (int x=u;x<u+3;x++) {
                int c = composite(pixel,x,y,du,dv);
                if ((c>>>24)>=128) covered++;
                if (saturated(c)) vivid++;
            }
        }
        return covered>=33 && vivid<18;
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
