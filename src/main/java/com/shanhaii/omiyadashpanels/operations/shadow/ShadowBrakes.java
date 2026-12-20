package com.shanhaii.omiyadashpanels.operations.shadow;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only pneumatic measurements in kPa at a parking handoff. Front points toward the first
 * car in the list. A connected end denotes a verified hose to that specific adjacent car.
 * Reservoir is the measured MR supplying this car's BP. For a reservoirless C_AIR car, the
 * caller reads the supplying locomotive through the verified pipe. The caller also checks
 * standstill, emergency state and equipment identity against the authoritative simulation.
 */
public record ShadowBrakes(UUID body, double bp, double bc, double reservoir,
                           boolean frontConnected, boolean rearConnected,
                           boolean frontValve, boolean rearValve) {
    // Vehicle.30 pressure ranges and lowest non-emergency stepped BP set point.
    private static final double BP_MAX = 500;
    private static final double BC_MAX = 400;
    private static final double MR_MAX = 900;
    private static final double MIN_SERVICE_BP = 70;
    private static final double MR_SUPPLY_CUTOFF = 450;
    // AutomaticDriving uses 100 kPa of measured BC for its anti-roll confirmation.
    private static final double MIN_HOLD_BC = 100;
    private static final double RESTORE_TOLERANCE = 0.5;

    public ShadowBrakes {
        Objects.requireNonNull(body, "body");
        checkPressure("BP", bp, BP_MAX);
        checkPressure("BC", bc, BC_MAX);
        checkPressure("MR", reservoir, MR_MAX);
    }

    private static void checkPressure(String channel, double value, double maximum) {
        if (!Double.isFinite(value) || value < 0 || value > maximum) {
            throw new IllegalArgumentException(channel + " outside [0, " + maximum + "] kPa: " + value);
        }
    }

    /** Tests the pneumatic part of the handoff on an ordered, complete consist snapshot. */
    public static boolean ready(List<ShadowBrakes> cars) {
        if (cars == null || cars.isEmpty()) return false;
        var bodies = new HashSet<UUID>();
        int index = 0;
        int last = cars.size() - 1;
        for (var car : cars) {
            if (car == null || !bodies.add(car.body)) return false;
            boolean hasFrontNeighbour = index > 0;
            boolean hasRearNeighbour = index < last;
            if (car.frontConnected != hasFrontNeighbour || car.frontValve != hasFrontNeighbour
                    || car.rearConnected != hasRearNeighbour || car.rearValve != hasRearNeighbour) return false;
            if (car.bp < MIN_SERVICE_BP || car.bc < MIN_HOLD_BC || car.reservoir <= MR_SUPPLY_CUTOFF) return false;
            index++;
        }
        return true;
    }

    /** Compares two independently captured snapshots in consist order. End states must match exactly. */
    public static boolean restored(List<ShadowBrakes> before, List<ShadowBrakes> after) {
        if (before == null || after == null || before.size() != after.size()) return false;
        if (!ready(before) || !ready(after)) return false;
        // ready fixes both end connections and both cocks for each position in this complete consist.
        var actual = after.iterator();
        for (var saved : before) {
            var car = actual.next();
            if (!saved.body.equals(car.body)
                    || Math.abs(saved.bp - car.bp) > RESTORE_TOLERANCE
                    || Math.abs(saved.bc - car.bc) > RESTORE_TOLERANCE
                    || Math.abs(saved.reservoir - car.reservoir) > RESTORE_TOLERANCE) return false;
        }
        return true;
    }
}
