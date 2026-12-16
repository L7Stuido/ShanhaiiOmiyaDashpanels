package com.shanhaii.dashpanels.reverser.traction;

/** Prototype units, independent of Sable block mass. One profile per physical car. */
public record CarPerformance(double tonnes, double powerKW, double forceKN, double brakeKN, double emergency) {
    public boolean valid() {
        return Double.isFinite(tonnes + powerKW + forceKN + brakeKN + emergency)
                && tonnes > 0 && brakeKN > 0 && emergency > 0
                && (powerKW == 0 && forceKN == 0 || powerKW > 0 && forceKN > 0);
    }

    public static double ceiling(double request, double maximum) {
        if (request <= 0) return 0;
        if (request < .38) return Math.min(15, maximum);
        if (request < .64) return Math.min(51, maximum);
        if (request < .90) return Math.min(67.5, maximum);
        return maximum;
    }

    public static double acceleration(double tonnes, double powerKW, double forceKN, double maxAcceleration,
                                      double maximum, double request, double speed) {
        if (request <= 0 || tonnes <= 0 || forceKN <= 0 || powerKW <= 0) return 0;
        double limit = ceiling(request, maximum);
        double taper = Math.clamp((limit - speed * 3.6) / 2.0, 0, 1);
        double force = Math.min(forceKN, powerKW / Math.max(1, Math.abs(speed)));
        return taper * Math.min(maxAcceleration, force / tonnes) * (request < .38 ? .25 : 1);
    }

    public double deceleration(double service, boolean urgent) {
        return urgent ? emergency : Math.min(service, brakeKN / tonnes);
    }
}
