package com.shanhaii.omiyadashpanels.crew.client;

/** Present two samples behind the producer. Wall time is monotonic even when the server
 * resynchronizes the world's game time or several packets land in the same client tick. */
final class CrowdPlayback {
    private double lastArrival, lastDraw, cursor, millisPerTick=50;
    private long newest;
    private boolean started;

    void receive(long tick, double now) {
        if (!started) {
            cursor=tick;
            lastDraw=now;
            started=true;
        } else {
            double interval=(now-lastArrival)/(tick-newest);
            millisPerTick+=.12*(Math.clamp(interval,20,150)-millisPerTick);
        }
        newest=tick;
        lastArrival=now;
    }

    boolean stale(double now) {
        return started && now-lastArrival>Math.max(2000,32*millisPerTick);
    }

    double sample(double now) {
        double elapsed=Math.clamp(now-lastDraw,0,65);
        lastDraw=now;
        double ahead=newest-cursor;
        double rate=Math.clamp(1+(ahead-8)*.045,.55,1.35);
        cursor+=Math.min(ahead,elapsed/millisPerTick*rate);
        return cursor;
    }
}
