package cn.wanggong.railbrakes;

import net.minecraft.world.phys.Vec3;

/** A hanging chain in the vertical plane, sampled by distance along the chain. */
public final class HangingChain {
    private final Vec3 start, end, horizontal;
    private final double span, length, scale, initialArc, initialHeight, initialSlope;

    public HangingChain(Vec3 start, Vec3 end, double paidOut) {
        this.start=start;
        this.end=end;
        Vec3 delta=end.subtract(start);
        span=delta.horizontalDistance();
        horizontal=span==0 ? Vec3.ZERO : new Vec3(delta.x/span,0,delta.z/span);
        length=Math.max(delta.length(),paidOut);
        if (span<1e-6 || length-delta.length()<1e-6) {
            scale=initialArc=initialHeight=initialSlope=0;
            return;
        }
        // sinh(u)/u = sqrt(L² - dy²)/span, with u = span/(2a).
        double ratio=Math.sqrt((length-delta.y)*(length+delta.y))/span;
        double lo=0, hi=1;
        while (Math.sinh(hi)/hi < ratio) hi*=2;
        for (int i=0;i<30;i++) {
            double mid=(lo+hi)*.5;
            if (Math.sinh(mid)/mid < ratio) lo=mid; else hi=mid;
        }
        scale=span/(hi+lo);
        initialSlope=.5*Math.log((length+delta.y)/(length-delta.y))-(hi+lo)*.5;
        initialArc=scale*Math.sinh(initialSlope);
        initialHeight=Math.hypot(scale,initialArc);
    }

    public Vec3 point(double fraction) {
        if (fraction<=0) return start;
        if (fraction>=1) return end;
        double arc=length*fraction;
        if (scale==0) {
            if (span>=1e-6) return start.lerp(end,fraction);
            double down=(length-(end.y-start.y))*.5;
            return start.lerp(end,fraction).multiply(1,0,1).add(0,start.y+Math.abs(arc-down)-down,0);
        }
        double s=initialArc+arc, v=s/scale;
        double slope=Math.copySign(Math.log(Math.abs(v)+Math.hypot(1,v)),v);
        return start.add(horizontal.scale(scale*(slope-initialSlope))).add(0,Math.hypot(scale,s)-initialHeight,0);
    }
}
