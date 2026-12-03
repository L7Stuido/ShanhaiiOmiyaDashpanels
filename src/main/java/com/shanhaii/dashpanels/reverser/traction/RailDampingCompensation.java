package com.shanhaii.dashpanels.reverser.traction;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.IdentityHashMap;
import java.util.Map;

/** Removes duplicate engine damping only along axles driven by the rail model this physics step. */
public final class RailDampingCompensation {
    private record Contact(Vector3d direction, double share) {}
    private final Map<Object, Contact> contacts = new IdentityHashMap<>();

    public void clear() { contacts.clear(); }
    public boolean hasContacts() { return !contacts.isEmpty(); }

    public void record(Object axle, Vector3dc localDirection, int totalAxles) {
        if (axle == null || totalAxles <= 0 || !localDirection.isFinite() || localDirection.lengthSquared() < 1e-12) return;
        contacts.put(axle, new Contact(new Vector3d(localDirection).normalize(), 1.0 / totalAxles));
    }

    /** Called after rail impulses, before Rapier integrates gravity and divides velocity by (1 + d*dt).
     * Returns a local impulse at the center of mass, leaving sideways/vertical and angular damping intact.
     * Each axle contributes its load share, so airborne/disabled axles cannot cancel a whole body's drag.
     */
    public Vector3d consume(Pose3dc pose, double mass, Vector3dc worldVelocity, Vector3dc gravity,
                            double damping, double dt) {
        var impulse = new Vector3d();
        try {
            if (contacts.isEmpty() || !Double.isFinite(mass) || mass <= 0 || !Double.isFinite(damping) || damping <= 0
                    || !Double.isFinite(dt) || dt <= 0 || dt > .25 || !worldVelocity.isFinite() || !gravity.isFinite()) return impulse;
            var predicted = new Vector3d(gravity).mul(dt).add(worldVelocity);
            pose.transformNormalInverse(predicted);
            double shares = contacts.values().stream().mapToDouble(Contact::share).sum();
            for (var contact : contacts.values()) {
                impulse.fma(predicted.dot(contact.direction) * contact.share / Math.max(1, shares), contact.direction);
            }
            impulse.mul(mass * damping * dt);
            if (!impulse.isFinite()) impulse.zero();
            return impulse;
        } finally {
            clear();
        }
    }
}
