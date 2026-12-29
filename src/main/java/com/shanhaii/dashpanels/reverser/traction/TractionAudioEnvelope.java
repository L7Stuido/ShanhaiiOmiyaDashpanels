package com.shanhaii.dashpanels.reverser.traction;

/** A single envelope per vehicle, updated once per client tick for all persistent loops. */
public final class TractionAudioEnvelope {
    private final double[] pitches={1,1,1,1},gains=new double[4];
    private double filteredLoad;
    public static double freshness(double ageSeconds){return Math.clamp((2-ageSeconds)/1.25,0,1);}
    public TractionAudioModel.Frame step(int profile,double speed,double load,double brake,double request,double ageSeconds,double dt){
        return step(profile, speed, load, brake, request, ageSeconds, dt, true);
    }
    public TractionAudioModel.Frame step(int profile, double speed, double load, double brake, double request,
                                         double ageSeconds, double dt, boolean engineRunning) {
        double demand=request>0&&Double.isFinite(load)?Math.clamp(load,0,1):0;
        // A released throttle is an explicit power cut.  Clear the inverter
        // envelope immediately so a stale high-load packet cannot leave motor
        // layers audible while the vehicle coasts.  Wheel and wind layers are
        // still generated from speed below.
        filteredLoad=request>0?follow(filteredLoad,demand,.4,dt):0;
        var target=TractionAudioModel.frame(profile,speed,filteredLoad,brake);
        double fresh=freshness(ageSeconds);
        for(int i=0;i<4;i++){
            var layer=target.layer(i);boolean power=i==1||i==2;
            pitches[i]=follow(pitches[i],layer.pitch(),i==1?.1:.25,dt);
            // Suppress fast regulator/load chatter, but release promptly on an intentional power cut.
            boolean diesel = profile == 4 && i == 1;
            double tau=diesel ? .35 : power?(request>0?.35:.12):.4;
            double gain = diesel && !engineRunning ? 0 : layer.gain() * fresh;
            gains[i]=follow(gains[i],gain,tau,dt);
        }
        return new TractionAudioModel.Frame(layer(0),layer(1),layer(2),layer(3));
    }
    private TractionAudioModel.Layer layer(int index){return new TractionAudioModel.Layer(pitches[index],gains[index]);}
    private static double follow(double value,double target,double tau,double dt){return value+(target-value)*(-Math.expm1(-Math.clamp(dt,0,.25)/tau));}
}
