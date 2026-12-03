package com.shanhaii.dashpanels.reverser.traction;

/** Pure longitudinal model. Gravity is supplied by Sable, never integrated a second time. */
public final class TractionMath {
    private TractionMath(){}
    public static double demand(TractionSettings p,double request,double speed,double direction){
        if(request<=0||direction==0)return 0;
        double limit=p.maxKmh()/3.6*request;
        double taper=Math.clamp((limit-speed*direction)/Math.max(limit,1e-9),0,1);
        return product(Math.min(product(p.forceKN(),1000*request),product(p.powerKW(),1000*request/Math.max(1,Math.abs(speed)))),taper);
    }
    public static double demand(TractionSettings p,double request,double speed,double direction,double totalMass){
        if(request<=0||direction==0||!(totalMass>0)||!Double.isFinite(totalMass))return 0;
        double limit=p.maxKmh()/3.6*request;
        double taper=Math.clamp((limit-speed*direction)/Math.max(limit,1e-9),0,1);
        double forceLimit=product(p.forceKN(),1000*request);
        double powerLimit=product(p.powerKW(),1000*request/Math.max(1,Math.abs(speed)));
        double accelerationLimit=product(totalMass,product(p.maxAcceleration(),taper));
        return Math.min(Math.min(forceLimit,powerLimit),accelerationLimit);
    }
    public static double ramp(double previous,double target,double fullForce,double seconds,double dt){
        // Safety cut and downshift have immediate authority; power build-up is rate limited.
        return target<=previous?target:Math.min(target,previous+fullForce*dt/seconds);
    }
    public static double brakeCapacity(double maxDeceleration,double bc,double axleMass,double adhesionLimit){
        if(!(maxDeceleration>0)||!(axleMass>0)||!Double.isFinite(maxDeceleration)||!Double.isFinite(axleMass)
                ||!Double.isFinite(bc)||!Double.isFinite(adhesionLimit))return 0;
        double pressureFraction=Math.clamp(bc/400,0,1);
        double requested=product(axleMass,product(maxDeceleration,pressureFraction));
        return Math.min(requested,Math.max(0,adhesionLimit));
    }
    // The reference curve is for a 120 t vehicle. A lightweight Sable body must not
    // receive the same fixed 120 t aerodynamic load, which previously made all
    // power notches settle at the same low adhesion-limited speed.
    public static double resistance(double mass,double speed){return product(mass,9.81*.0015+(5*Math.abs(speed)+4*speed*speed)/120000);}
    /** Saturates arithmetic overflow only, without imposing a configuration maximum. */
    public static double product(double a,double b){if(a==0||b==0)return 0;double v=a*b;return Double.isInfinite(v)?Math.copySign(Double.MAX_VALUE,v):v;}
    public static double brake(double capacity,double velocity,double massShare,double dt,double slopeForce){
        if(!(dt>0)||!Double.isFinite(velocity))return 0;
        // Cancels at most the current longitudinal momentum plus downhill gravity.
        return Math.clamp(-velocity*massShare/dt-slopeForce,-capacity,capacity);
    }
}
