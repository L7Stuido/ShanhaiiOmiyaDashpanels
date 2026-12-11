package jp.omiyalab.omiyasignals.model;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

public record StationZone(
    UUID id,
    String name,
    String color,
    String group,
    String dimension,
    List<ZonePoint> polygon,
    double minX,
    double minZ,
    double maxX,
    double maxZ,
    List<StationApproach> approaches,
    List<StationTrack> tracks,
    PassengerSigns.Station passenger
) {
    // Create interpolates straight track positions using float fractions.
    private static final double BOUNDARY_EPSILON = 1e-6;

    public StationZone {
        polygon = List.copyOf(polygon);
        approaches = List.copyOf(approaches);
        tracks = List.copyOf(tracks);
    }
    public StationZone(UUID id, String name, String color, String group, String dimension, List<ZonePoint> polygon,
                       double minX, double minZ, double maxX, double maxZ, List<StationApproach> approaches, List<StationTrack> tracks) {
        this(id,name,color,group,dimension,polygon,minX,minZ,maxX,maxZ,approaches,tracks,null);
    }

    public StationZone withTracks(List<StationTrack> updated) {
        return new StationZone(id,name,color,group,dimension,polygon,minX,minZ,maxX,maxZ,approaches,updated,passenger);
    }
    public StationZone normalized() {
        List<ZonePoint> normalizedPolygon = new ArrayList<>(polygon);
        if (normalizedPolygon.size() < 3) {
            double left = Math.min(minX, maxX);
            double top = Math.min(minZ, maxZ);
            double right = Math.max(minX, maxX);
            double bottom = Math.max(minZ, maxZ);
            normalizedPolygon = List.of(
                new ZonePoint(left, top), new ZonePoint(right, top),
                new ZonePoint(right, bottom), new ZonePoint(left, bottom)
            );
        }

        double polygonMinX = normalizedPolygon.stream().mapToDouble(ZonePoint::x).min().orElse(minX);
        double polygonMinZ = normalizedPolygon.stream().mapToDouble(ZonePoint::z).min().orElse(minZ);
        double polygonMaxX = normalizedPolygon.stream().mapToDouble(ZonePoint::x).max().orElse(maxX);
        double polygonMaxZ = normalizedPolygon.stream().mapToDouble(ZonePoint::z).max().orElse(maxZ);
        return new StationZone(
            id, name, color, group == null ? "" : group, dimension, normalizedPolygon,
            polygonMinX, polygonMinZ, polygonMaxX, polygonMaxZ, approaches, tracks, passenger
        );
    }

    public double area() {
        double twiceArea = 0;
        ZonePoint origin = polygon.getFirst();
        for (int i = 2; i < polygon.size(); i++) {
            ZonePoint a = polygon.get(i-1), b = polygon.get(i);
            twiceArea += (a.x()-origin.x())*(b.z()-origin.z()) - (a.z()-origin.z())*(b.x()-origin.x());
        }
        return Math.abs(twiceArea) / 2;
    }

    /** Includes the boundary. Splitting at polygon crossings also handles a concave platform area. */
    public boolean coversSegment(double x1, double z1, double x2, double z2) {
        if (Math.min(x1,x2) < minX - BOUNDARY_EPSILON || Math.max(x1,x2) > maxX + BOUNDARY_EPSILON
                || Math.min(z1,z2) < minZ - BOUNDARY_EPSILON || Math.max(z1,z2) > maxZ + BOUNDARY_EPSILON) return false;
        if (!coversPoint(x1,z1) || !coversPoint(x2,z2)) return false;
        double dx = x2-x1, dz = z2-z1;
        List<Double> crossings = new ArrayList<>();
        for (int i = 0, j = polygon.size()-1; i < polygon.size(); j=i++) {
            ZonePoint a = polygon.get(j), b = polygon.get(i);
            double ex = b.x()-a.x(), ez = b.z()-a.z(), determinant = dx*ez-dz*ex;
            if (Math.abs(determinant) < 1e-12) continue;
            double ax = a.x()-x1, az = a.z()-z1;
            double t = (ax*ez-az*ex)/determinant, u = (ax*dz-az*dx)/determinant;
            if (t > 0 && t < 1 && u >= -1e-10 && u <= 1+1e-10) crossings.add(t);
        }
        crossings.sort(Double::compare);
        double previous = 0;
        for (double t : crossings) {
            double mid = (previous+t)/2;
            if (t > previous && !coversPoint(x1+mid*dx,z1+mid*dz)) return false;
            previous = t;
        }
        double mid = (previous+1)/2;
        return coversPoint(x1+mid*dx,z1+mid*dz);
    }

    private boolean coversPoint(double x, double z) {
        if (contains(x,z)) return true;
        for (int i = 0, j = polygon.size()-1; i < polygon.size(); j=i++) {
            ZonePoint a = polygon.get(j), b = polygon.get(i);
            double dx = b.x()-a.x(), dz = b.z()-a.z(), lengthSq = dx*dx+dz*dz;
            double t = lengthSq == 0 ? 0 : Math.clamp(((x-a.x())*dx+(z-a.z())*dz)/lengthSq, 0, 1);
            if (Math.hypot(x-a.x()-t*dx, z-a.z()-t*dz) <= BOUNDARY_EPSILON) return true;
        }
        return false;
    }

    public boolean contains(double x, double z) {
        boolean inside = false;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            ZonePoint a = polygon.get(i);
            ZonePoint b = polygon.get(j);
            if ((a.z() > z) != (b.z() > z)
                && x < (b.x() - a.x()) * (z - a.z()) / (b.z() - a.z()) + a.x()) {
                inside = !inside;
            }
        }
        return inside;
    }
}
