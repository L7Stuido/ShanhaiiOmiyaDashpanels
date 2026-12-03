package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.world.phys.Vec3;

/** Bounded damped inertial modes. Render-only state; no world or client classes required. */
public final class CableMotion {
    private Vec3 lastA, lastB, lastVelocity = Vec3.ZERO;
    private Vec3 sway = Vec3.ZERO, velocity = Vec3.ZERO;
    public Vec3 sway() { return sway; }
    public Vec3 step(Vec3 a, Vec3 b, double dt) {
        if (!finite(a) || !finite(b)) { lastA = lastB = null; sway = velocity = lastVelocity = Vec3.ZERO; return sway; }
        if (dt == 0 && lastA != null) return sway;
        if (lastA == null || !Double.isFinite(dt) || dt < 0 || dt > .25
                || a.distanceToSqr(lastA) > 64 || b.distanceToSqr(lastB) > 64) {
            lastA = a; lastB = b; lastVelocity = Vec3.ZERO; sway = velocity = Vec3.ZERO; return sway;
        }
        Vec3 movement = a.subtract(lastA).add(b.subtract(lastB)).scale(.5 / dt);
        Vec3 acceleration = clamp(movement.subtract(lastVelocity).scale(1 / dt), 30);
        lastA = a; lastB = b; lastVelocity = movement;
        int steps = Math.max(1, (int) Math.ceil(dt * 120));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            Vec3 force = sway.scale(-42).add(velocity.scale(-5.5)).add(acceleration.scale(-.35));
            velocity = velocity.add(force.scale(h)); sway = sway.add(velocity.scale(h));
            double limit = Math.min(.6, Math.max(.08, a.distanceTo(b) * .18));
            if (sway.lengthSqr() > limit * limit) { sway = clamp(sway, limit); velocity = velocity.scale(.5); }
        }
        return sway;
    }
    private static boolean finite(Vec3 p) { return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z); }
    private static Vec3 clamp(Vec3 value, double max) {
        return value.lengthSqr() > max * max ? value.normalize().scale(max) : value;
    }
    /** Zero value and derivative at the anchors preserve the downward plug leads. */
    public Vec3 offset(double t) {
        double u = 1 - Math.clamp(t, 0, 1); t = Math.clamp(t, 0, 1);
        return sway.scale(16 * t * t * u * u);
    }
}
