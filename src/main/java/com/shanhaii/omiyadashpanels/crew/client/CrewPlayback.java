package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrewFrame;

/** A per-train presentation clock, corrected gradually at each server snapshot. */
final class CrewPlayback {
    static final int STALE_TICKS = 40;
    private final CrewFrame frame;
    private final double received, start;
    private final float power, brake;
    private final double releaseStart;
    private final float releaseLean;

    CrewPlayback(CrewFrame frame, double now, CrewPlayback previous) {
        this.frame = frame;
        received = now;
        start = previous == null ? frame.tick() : previous.time(now);
        power = previous == null ? frame.power() : previous.command(true,now);
        brake = previous == null ? frame.brake() : previous.command(false,now);
        // Reopening clears the server's close timestamp. Withdraw from the actual pose.
        if (previous!=null && frame.close()==0 && previous.frame.close()!=0 && frame.rise()==previous.frame.rise()) {
            releaseStart = start;
            releaseLean = previous.lean(start);
        } else if (previous!=null && frame.close()==0 && frame.rise()==previous.frame.rise()) {
            releaseStart = previous.releaseStart;
            releaseLean = previous.releaseLean;
        } else {
            releaseStart = start;
            releaseLean = 0;
        }
    }

    double time(double now) {
        // Do not promote the absolute world clock to a float when adding the partial tick.
        double elapsed = Math.max(0,now-received);
        double correction = Math.clamp(frame.tick()-start,-elapsed*.25,elapsed*.25);
        return start + elapsed + correction;
    }

    float command(boolean throttle, double now) {
        float from = throttle ? power : brake;
        float to = throttle ? frame.power() : frame.brake();
        return from+(to-from)*ramp(now-received,2);
    }

    static float ramp(double t, double duration) {
        float f = (float)Math.clamp(t/duration,0,1);
        return f*f*(3-2*f);
    }

    static float pulse(double tick, long start, int length) {
        if (start == 0) return 0;
        return ramp(tick-start,6)*ramp(start+length-tick,6);
    }

    float lean(double tick) {
        if (frame.close()==0) return releaseLean*(1-ramp(tick-releaseStart,13));
        double away = frame.depart()==0 ? 0 : tick-frame.depart();
        return ramp(tick-frame.close()-16,12)*(1-ramp(away-16,13));
    }

    float walk(double tick) {
        if (frame.rise()==0) return 0;
        double away = frame.depart()==0 ? 0 : tick-frame.depart();
        return ramp(tick-frame.rise()-12,54)*(1-ramp(away-30,54));
    }

    float standing(double tick) {
        if (frame.rise()==0) return 0;
        double away = frame.depart()==0 ? 0 : tick-frame.depart();
        return ramp(tick-frame.rise(),12)*(1-ramp(away-84,12));
    }
}
