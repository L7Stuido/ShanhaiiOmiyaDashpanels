package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The camera follows the closest visible section of a train, including its approach and departure. */
record PlatformPhotography(Vec3 center, double dx, double dz) {
    static boolean enthusiast(int id, int percent) {
        return Math.floorMod(id,100)<percent;
    }

    static float aim(Vec3 feet, List<PlatformPhotography> cars) {
        double nearest = Double.POSITIVE_INFINITY;
        float yaw = Float.NaN;
        for (var car : cars) {
            if (Math.abs(car.center.y-feet.y)>3.5) continue;
            double x = car.center.x-feet.x, z = car.center.z-feet.z;
            double lateral = Math.abs(x*car.dz-z*car.dx);
            if (lateral<1.5 || lateral>13) continue;
            double along = x*car.dx+z*car.dz;
            if (Math.abs(along)>54) continue;
            double offset = Math.clamp(along,-9,9);
            x -= car.dx*offset;
            z -= car.dz*offset;
            double distance = x*x+z*z;
            if (distance<nearest) {
                nearest = distance;
                yaw = (float)Math.atan2(x,z);
            }
        }
        return yaw;
    }
}
