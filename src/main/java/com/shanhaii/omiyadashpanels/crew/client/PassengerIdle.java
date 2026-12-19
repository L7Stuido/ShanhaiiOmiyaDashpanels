package com.shanhaii.omiyadashpanels.crew.client;

/** Absolute game time lets observers sample the same pose without per-rider clocks or random state. */
final class PassengerIdle {
    private static final float DEG = (float)(Math.PI / 180);

    // Angles in degrees relative to an upright humanoid. Positive arm reach is forward.
    private record Pose(float lean, float tilt, float look, float nod, float left, float right) {}
    private static final Pose[] SEATED = {
            new Pose(1, 0, 0, 2, 33, 33),
            new Pose(6, 0, 3, 19, 52, 49),
            new Pose(2, -2, -22, 0, 29, 45),
            new Pose(0, 2, 24, -4, 46, 28),
            new Pose(4, 1, -6, 12, 36, 56),
            new Pose(1, -1, 9, 5, 55, 35)
    };
    private static final Pose[] STANDING = {
            new Pose(0, 0, 0, 1, 1, 1),
            new Pose(2, 1, -8, 18, 39, 34),
            new Pose(1, -2, -22, 3, 3, 12),
            new Pose(1, 2, 24, -4, 11, 1),
            new Pose(2, 0, 11, 13, 2, 42),
            new Pose(0, 1, -11, 9, 36, 4)
    };

    enum Activity { REST, PHONE, BOOK, HEADPHONES, CAMERA, LANDSCAPE }

    static Activity activity(int id) {
        int draw = Math.floorMod(mix(id ^ 0x327af51),100);
        if (draw<26) return Activity.PHONE;
        if (draw<40) return Activity.BOOK;
        if (draw<55) return Activity.HEADPHONES;
        return Activity.REST;
    }

    float lean, tilt, look, nod, left, right, inward, tap, phoneGrip;
    Activity activity;

    private static int mix(int x) {
        x = (x ^ (x >>> 16)) * 0x7feb352d;
        x = (x ^ (x >>> 15)) * 0x846ca68b;
        return x ^ (x >>> 16);
    }

    static float seatYaw(int id) {
        return mix(id ^ 0x78ac51) * (5 * DEG / 2147483648f);
    }

    static float ease(float t) {
        return t * t * (3 - 2 * t);
    }

    void photograph(int id, double tick, float weight, boolean onboard) {
        boolean tripod = !onboard && (mix(id ^ 0x57ee) & 1)==0;
        activity = tripod ? Activity.CAMERA : Activity.LANDSCAPE;
        tap = (float)Math.max(0,Math.sin((tick+(id & 255))*.13)) * weight;
        lean = (tripod ? 5 : 1) * DEG * weight;
        tilt = look = nod = 0;
        left = right = -(tripod ? 106 : 102) * DEG * weight;
        inward = 14 * DEG * weight;
    }

    // A reusable render-thread sample. The legs and the seat / floor anchor never move.
    void sample(int id, boolean seated, double tick, float weight) {
        int seed = mix(id ^ 0x521cd5);
        int duration = 120 + (seed & 127);
        double local = tick + ((seed >>> 7) & 4095);
        long slot = (long)Math.floor(local / duration);
        float blend = ease((float)Math.min((local - slot * duration) / 40, 1));
        Pose[] poses = seated ? SEATED : STANDING;
        Pose from = poses[Math.floorMod(mix(seed + (int)slot), poses.length)];
        Pose to = poses[Math.floorMod(mix(seed + (int)slot + 1), poses.length)];
        float breath = (float)Math.sin(local * (0.062 + (seed >>> 26) * 0.00054));
        float glance = (float)Math.sin(local * 0.034);
        float scale = DEG * weight;
        lean = (from.lean + (to.lean - from.lean) * blend + .45f * breath) * scale;
        tilt = (from.tilt + (to.tilt - from.tilt) * blend) * scale;
        look = (from.look + (to.look - from.look) * blend + 2 * glance) * scale;
        nod = (from.nod + (to.nod - from.nod) * blend + .8f * breath) * scale;
        float rest = seated ? 32 : 0;
        left = (rest - from.left - (to.left - from.left) * blend - .6f * breath) * scale;
        right = (rest - from.right - (to.right - from.right) * blend - .6f * breath) * scale;
        activity = activity(id);
        inward = tap = phoneGrip = 0;
        if (activity==Activity.HEADPHONES) {
            nod += (float)Math.sin(local*.21) * 2 * scale;
        } else if (activity==Activity.PHONE || activity==Activity.BOOK) {
            boolean book = activity==Activity.BOOK;
            float beat = (float)Math.max(0, Math.sin(local*.117));
            tap = beat*beat*beat*beat * weight;
            nod = ((seated || book ? 29 : 34) + 2*breath) * scale;
            look = (book ? 5*glance : 9+2*glance) * scale;
            inward = (book ? 14 : 22) * scale;
            right = (rest - (book ? 65 : 69) - 2*breath) * scale;
            if (book) left = right;
            else if (!seated) {
                // Texting alternates between one-handed scrolling and a second hand tapping.
                float reach = ease((float)Math.clamp(.5+.8*Math.sin(local*.026),0,1));
                left = -(5+59*reach+.6f*breath)*scale;
                right -= (3+2*tap)*scale;
                inward += 5*scale;
                phoneGrip = reach * (38+3*tap) * scale;
            }
        }
    }
}
