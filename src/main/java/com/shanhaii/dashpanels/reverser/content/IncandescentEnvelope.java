package com.shanhaii.dashpanels.reverser.content;

/** Visual filament temperature only. Never changes an electrical signal or enters saved data. */
public final class IncandescentEnvelope {
    public static final double WARM_SECONDS=.18, COOL_SECONDS=.28;
    private double temperature, time=Double.NaN;
    private boolean powered;
    public float sample(boolean nextPowered,double seconds){
        if(!Double.isFinite(seconds))return brightness();
        // An offscreen/unloaded lamp must not revive stale heat on its first frame.
        if(Double.isFinite(time) && seconds-time>2){temperature=nextPowered?1:0;time=seconds;powered=nextPowered;return brightness();}
        if(Double.isFinite(time)&&seconds>=time){
            double target=powered?1:0;
            temperature+=(target-temperature)*(-Math.expm1(-(seconds-time)/(powered?WARM_SECONDS:COOL_SECONDS)));
        }
        time=seconds;powered=nextPowered;
        return brightness();
    }
    private float brightness(){float value=(float)Math.pow(Math.clamp(temperature,0,1),1.35);return value<=.001f?0:value;}
}
