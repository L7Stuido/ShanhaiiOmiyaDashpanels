package cn.wanggong.railbrakes;

import com.shanhaii.dashpanels.reverser.content.CableCurve;
import org.joml.Vector3d;

/** Visual hose end tangents remain attached to the valve and fitting even when taut. */
public final class BpHoseCurve {
    private BpHoseCurve() { }

    public static void build(Vector3d[] points, Vector3d start, Vector3d end,
                             Vector3d outlet, Vector3d incoming, double slack) {
        double distance = start.distance(end);
        var c1 = new Vector3d(start).fma(Math.min(.45, distance * .65), outlet);
        var c2 = new Vector3d(end).fma(-Math.min(.18, distance * .3), incoming);
        fill(points, start, end, c1, c2, 0);
        // The short outlet bend is visual compliance, including for a fully extended hose.
        // Never move the authoritative coupling face or change pneumatic break distances.
        double minimum = CableCurve.length(points);
        double target = Math.max(minimum, distance + Math.max(0, CableCurve.sanitize(slack)));
        if (target <= minimum + 1e-6) return;
        double low = 0, high = target;
        for (int pass = 0; pass < 18; pass++) {
            double sag = (low + high) * .5;
            fill(points, start, end, c1, c2, sag);
            if (CableCurve.length(points) > target) high = sag; else low = sag;
        }
        fill(points, start, end, c1, c2, (low + high) * .5);
    }

    private static void fill(Vector3d[] points, Vector3d start, Vector3d end,
                             Vector3d c1, Vector3d c2, double sag) {
        for (int i = 0; i < points.length; i++) {
            // Spend more of the existing 16 segments on the two short curved attachments.
            double t = (1 - Math.cos(Math.PI * i / (points.length - 1))) * .5, u = 1 - t;
            points[i].set(start).mul(u*u*u).fma(3*u*u*t, c1).fma(3*u*t*t, c2)
                    .fma(t*t*t, end).add(0, -64*sag*t*t*t*u*u*u, 0);
        }
    }
}
