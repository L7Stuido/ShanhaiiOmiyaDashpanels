package com.shanhaii.omiyadashpanels.crew.client;

/** Small role-specific gestures. Explicit service actions always take priority. */
record CrewIdle(float lean, float turn, float nod, float left, float right) {
    static final CrewIdle STILL = new CrewIdle(0,0,0,0,0);
    private static final CrewIdle[] DRIVER = {
            new CrewIdle(2, -9, 12, 0, 0),   // instruments
            new CrewIdle(0, 14, 1, 0, 0),
            new CrewIdle(1, -15, -2, 0, 0),
            new CrewIdle(-2, 1, -3, 0, 0)
    };
    private static final CrewIdle[] GUARD = {
            new CrewIdle(1, 25, 2, 0, 0),
            new CrewIdle(2, -23, 0, 0, 0),
            new CrewIdle(3, 10, 19, 34, 6),  // check wrist
            new CrewIdle(0, -6, -4, 7, 18)
    };

    static CrewIdle sample(int id, boolean driver, double tick, float busy) {
        if (busy>=1) return STILL;
        int seed = Integer.rotateLeft(id * 0x7feb352d,13) ^ (driver ? 0x64031 : 0x1b3cd);
        double local = tick + (seed & 4095);
        int length = 94 + ((seed >>> 12) & 63);
        long slot = (long)Math.floor(local / length);
        double time = local - slot*length;
        float fade = 1 - busy;
        float pulse = PassengerIdle.ease((float)Math.clamp(Math.min(time,74-time)/20,0,1)) * fade;
        int index = (seed + (int)slot) * 0x9e3779b9;
        var pose = (driver ? DRIVER : GUARD)[(index ^ (index >>> 15)) & 3];
        float breath = (float)Math.sin(local * .069) * fade;
        return new CrewIdle(pose.lean*pulse+.5f*breath,pose.turn*pulse,
                pose.nod*pulse+.7f*breath,pose.left*pulse,pose.right*pulse);
    }
}
