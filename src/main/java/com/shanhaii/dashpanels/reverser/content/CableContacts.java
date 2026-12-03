package com.shanhaii.dashpanels.reverser.content;

import org.joml.Matrix4d;
import org.joml.Vector3d;
import java.util.*;

/** Bounded visual contact solver. No entities, packets, forces on vehicles or server state. */
public final class CableContacts {
    public static final int SEGMENTS = 16;
    public static final double RADIUS = 1.75 / 32.0;
    public static final double CLEARANCE = 0.5 / 16.0;
    public static final int MAX_CABLES = 32;
    private static final int ITERATIONS = 4;
    private static final int MAX_CHECKS = 8192;
    private static final double MAX_OFFSET = 0.35;
    public static final double MAX_TICK_STEP = 0.05;
    private static final double CONTACT_COMPLIANCE = 0.2;

    public static final class Path {
        public final UUID a, b;
        public final Vector3d[] base = vectors(), points = vectors(), previous = vectors(), offset = vectors();
        public final Vector3d outward = new Vector3d(0, 0, 1);
        private final Vector3d lastStart = new Vector3d(Double.NaN), lastEnd = new Vector3d(Double.NaN);
        public Path(UUID a, UUID b) { this.a = a; this.b = b; }
        public void resetIfTeleported() {
            if (!lastStart.isFinite() || lastStart.distanceSquared(base[0]) > 16
                    || lastEnd.distanceSquared(base[SEGMENTS]) > 16) clear();
            lastStart.set(base[0]); lastEnd.set(base[SEGMENTS]);
        }
        public void clear() {
            for (int i = 0; i <= SEGMENTS; i++) { offset[i].zero(); previous[i].zero(); }
        }
        public Vector3d sample(int i, double alpha, Vector3d result) {
            return result.set(previous[i]).lerp(offset[i], alpha).add(base[i]);
        }
    }

    /** Oriented unit-cube obstacle with panel/module/body and animated lid transforms. */
    public static final class Obstacle {
        public final UUID owner;
        private final Matrix4d inverse, matrix;
        private final double padding, px, py, pz;
        private final double minX, minY, minZ, maxX, maxY, maxZ;
        public Obstacle(UUID owner, Matrix4d cubeToWorld) {
            this.owner = owner;
            matrix = new Matrix4d(cubeToWorld); inverse = new Matrix4d(matrix).invert();
            // Row norms expand the box by a world-space sphere even when it is rotated.
            padding = RADIUS + CLEARANCE;
            px=padding*Math.sqrt(sq(inverse.m00())+sq(inverse.m10())+sq(inverse.m20()));
            py=padding*Math.sqrt(sq(inverse.m01())+sq(inverse.m11())+sq(inverse.m21()));
            pz=padding*Math.sqrt(sq(inverse.m02())+sq(inverse.m12())+sq(inverse.m22()));
            Vector3d p = new Vector3d();
            double ax = Double.POSITIVE_INFINITY, ay = ax, az = ax, bx = -ax, by = -ax, bz = -ax;
            for (int i = 0; i < 8; i++) {
                matrix.transformPosition(p.set((i&1)==0?0:1, (i&2)==0?0:1, (i&4)==0?0:1));
                ax=Math.min(ax,p.x); ay=Math.min(ay,p.y); az=Math.min(az,p.z);
                bx=Math.max(bx,p.x); by=Math.max(by,p.y); bz=Math.max(bz,p.z);
            }
            minX=ax-padding; minY=ay-padding; minZ=az-padding;
            maxX=bx+padding; maxY=by+padding; maxZ=bz+padding;
        }
        private boolean near(Vector3d a, Vector3d b) {
            return Math.max(a.x,b.x)>=minX && Math.min(a.x,b.x)<=maxX
                    && Math.max(a.y,b.y)>=minY && Math.min(a.y,b.y)<=maxY
                    && Math.max(a.z,b.z)>=minZ && Math.min(a.z,b.z)<=maxZ;
        }
    }

    public record Stats(int checks, int contacts, boolean limited) { }
    private static Vector3d[] vectors() {
        Vector3d[] result = new Vector3d[SEGMENTS+1]; Arrays.setAll(result, i -> new Vector3d()); return result;
    }

    /** Four bounded projection passes at 20 Hz; callers interpolate the resulting offsets. */
    public static Stats solve(List<Path> paths, List<Obstacle> obstacles) {
        int count = Math.min(paths.size(), MAX_CABLES), checks = 0, contacts = 0;
        Vector3d delta = new Vector3d(), a = new Vector3d(), b = new Vector3d();
        Vector3d d1 = new Vector3d(), d2 = new Vector3d(), r = new Vector3d();
        for (int c=0;c<count;c++) {
            Path p=paths.get(c); p.resetIfTeleported();
            for (int i=0;i<=SEGMENTS;i++) p.previous[i].set(p.offset[i]);
            for (int i=1;i<SEGMENTS;i++) {
                p.offset[i].set(p.previous[i]).mul(.78)
                        .fma(.08,p.previous[i-1]).fma(.08,p.previous[i+1]);
            }
            for (int i=0;i<=SEGMENTS;i++) p.points[i].set(p.base[i]).add(p.offset[i]);
        }
        boolean limited=false;
        outer: for (int pass=0;pass<ITERATIONS;pass++) {
            for (int c=0;c<count;c++) {
                Path p=paths.get(c);
                for (Obstacle box:obstacles) {
                    // Only the attached port is exempt, not the other port on a dual socket.
                    if (box.owner.equals(p.a)||box.owner.equals(p.b)) continue;
                    for (int i=0;i<SEGMENTS;i++) {
                        if (!box.near(p.points[i],p.points[i+1])) continue;
                        if (++checks>MAX_CHECKS) { limited=true; break outer; }
                        box.inverse.transformPosition(p.points[i],a);
                        box.inverse.transformPosition(p.points[i+1],b);
                        // Inflate in the box's local units, preserving rotated and scaled occupancy.
                        double px=box.px,py=box.py,pz=box.pz;
                        double t=intersection(a,b,px,py,pz);
                        if (t<0) continue;
                        a.lerp(b,t);
                        double[] distances={a.x+px,1+px-a.x,a.y+py,1+py-a.y,a.z+pz,1+pz-a.z};
                        int face=0; for(int k=1;k<6;k++)if(distances[k]<distances[face])face=k;
                        delta.zero().setComponent(face/2,(face%2==0?-1:1)*(distances[face]+.001));
                        box.matrix.transformDirection(delta);
                        push(p,i,t,delta); contacts++;
                    }
                }
            }
            for(int c=0;c<count;c++)for(int e=c+1;e<count;e++) {
                Path p=paths.get(c), q=paths.get(e);
                double gap=2*RADIUS+CLEARANCE;
                if(!overlap(p.points,q.points,gap))continue;
                for(int i=0;i<SEGMENTS;i++)for(int j=0;j<SEGMENTS;j++) {
                    Vector3d p0=p.points[i], p1=p.points[i+1], q0=q.points[j], q1=q.points[j+1];
                    if(!near(p0,p1,q0,q1,gap))continue;
                    if(++checks>MAX_CHECKS){limited=true;break outer;}
                    p1.sub(p0,d1); q1.sub(q0,d2); p0.sub(q0,r);
                    double aa=d1.lengthSquared(), ee=d2.lengthSquared(), bb=d1.dot(d2), cc=d1.dot(r), ff=d2.dot(r);
                    double s,t;
                    if(aa<1e-12&&ee<1e-12){s=t=0;}
                    else if(aa<1e-12){s=0;t=clamp(ff/ee);}
                    else if(ee<1e-12){t=0;s=clamp(-cc/aa);}
                    else {
                        double denom=aa*ee-bb*bb;
                        s=denom>1e-12?clamp((bb*ff-cc*ee)/denom):.5;
                        t=(bb*s+ff)/ee;
                        if(t<0){t=0;s=clamp(-cc/aa);}else if(t>1){t=1;s=clamp((bb-cc)/aa);}
                    }
                    delta.set(p0).fma(s,d1).sub(q0).fma(-t,d2);
                    double dist=delta.length(); if(dist>=gap)continue;
                    if(dist<1e-8) {
                        // Stable external normal for coincident curves; never choose a random direction.
                        delta.set(p.outward).add(q.outward);
                        if(delta.lengthSquared()<1e-8)delta.set(0,0,1);
                        Vector3d tangent=d1.lengthSquared()>1e-12?d1:d2;
                        if(tangent.lengthSquared()>1e-12)delta.fma(-delta.dot(tangent)/tangent.lengthSquared(),tangent);
                        if(delta.lengthSquared()<1e-8) {
                            delta.set(1,0,0);
                            if(tangent.lengthSquared()>1e-12)delta.fma(-delta.dot(tangent)/tangent.lengthSquared(),tangent);
                            if(delta.lengthSquared()<1e-8)delta.set(0,1,0);
                        }
                        delta.normalize();
                    } else delta.div(dist);
                    double wp=weight(i,s),wq=weight(j,t), total=wp+wq;
                    if(total<1e-9)continue;
                    delta.mul((gap-dist+.001)/Math.max(CONTACT_COMPLIANCE,total));
                    pushWeighted(p,i,s,delta); delta.negate(); pushWeighted(q,j,t,delta); contacts++;
                }
            }
            // Contacts must bend a cable, not manufacture arbitrary length near a pinned plug.
            for(int c=0;c<count;c++)constrainLength(paths.get(c));
        }
        for(int c=0;c<count;c++) {
            Path p=paths.get(c);
            // The contact budget may exit a pass early. Always finish geometric constraints.
            for(int sweep=0;sweep<4;sweep++)constrainLength(p);
            double blend=1;
            for(int i=1;i<SEGMENTS;i++){
                double step=delta.set(p.points[i]).sub(p.base[i]).sub(p.previous[i]).length();
                if(step>MAX_TICK_STEP)blend=Math.min(blend,MAX_TICK_STEP/step);
            }
            for(int i=1;i<SEGMENTS;i++) {
                p.offset[i].set(p.points[i]).sub(p.base[i]);
                if(!p.offset[i].isFinite())p.offset[i].zero();
                if(p.offset[i].lengthSquared()>MAX_OFFSET*MAX_OFFSET)p.offset[i].normalize(MAX_OFFSET);
                // A common blend preserves the shape constraints; per-node clamps create kinks.
                p.offset[i].lerp(p.previous[i],1-blend);
            }
            p.offset[0].zero();p.offset[SEGMENTS].zero();
        }
        return new Stats(checks,contacts,limited);
    }
    private static double sq(double x){return x*x;}
    private static double clamp(double v){return Math.clamp(v,0,1);}
    private static double weight(int i,double t){return (i==0?0:sq(1-t))+(i+1==SEGMENTS?0:sq(t));}
    private static void push(Path p,int i,double t,Vector3d delta){
        double w=weight(i,t);if(w>1e-9){delta.div(Math.max(CONTACT_COMPLIANCE,w));pushWeighted(p,i,t,delta);}
    }
    private static void pushWeighted(Path p,int i,double t,Vector3d delta){
        if(i>0){p.points[i].fma(1-t,delta);bound(p,i);}
        if(i+1<SEGMENTS){p.points[i+1].fma(t,delta);bound(p,i+1);}
    }
    private static void bound(Path p,int i){
        Vector3d point=p.points[i],base=p.base[i];
        double max=Math.min(MAX_OFFSET,Math.min(base.distance(p.base[0]),base.distance(p.base[SEGMENTS]))*.65);
        double distance=point.distance(base);
        if(!Double.isFinite(distance))point.set(base);
        else if(distance>max)point.sub(base).mul(max/distance).add(base);
    }
    private static void constrainLength(Path p){
        Vector3d delta=new Vector3d();
        for(int sweep=0;sweep<2;sweep++)for(int n=0;n<SEGMENTS;n++){
            int i=sweep==0?n:SEGMENTS-1-n;
            double max=p.base[i].distance(p.base[i+1])*1.25+.005;
            p.points[i+1].sub(p.points[i],delta);double length=delta.length();
            if(length<=max||length<1e-9)continue;
            double wa=i==0?0:1,wb=i+1==SEGMENTS?0:1;
            delta.mul((length-max)/length/(wa+wb));
            if(wa>0){p.points[i].add(delta);bound(p,i);}
            if(wb>0){p.points[i+1].sub(delta);bound(p,i+1);}
        }
    }
    private static boolean near(Vector3d a,Vector3d b,Vector3d c,Vector3d d,double g){
        return Math.max(a.x,b.x)+g>=Math.min(c.x,d.x)&&Math.max(c.x,d.x)+g>=Math.min(a.x,b.x)
                &&Math.max(a.y,b.y)+g>=Math.min(c.y,d.y)&&Math.max(c.y,d.y)+g>=Math.min(a.y,b.y)
                &&Math.max(a.z,b.z)+g>=Math.min(c.z,d.z)&&Math.max(c.z,d.z)+g>=Math.min(a.z,b.z);
    }
    private static boolean overlap(Vector3d[] p,Vector3d[] q,double gap){
        for(int axis=0;axis<3;axis++){
            double lo=Double.POSITIVE_INFINITY,hi=-lo,lo2=lo,hi2=hi;
            for(int i=0;i<=SEGMENTS;i++){double a=p[i].get(axis),b=q[i].get(axis);lo=Math.min(lo,a);hi=Math.max(hi,a);lo2=Math.min(lo2,b);hi2=Math.max(hi2,b);}
            if(hi+gap<lo2||hi2+gap<lo)return false;
        }return true;
    }
    private static double intersection(Vector3d a,Vector3d b,double x,double y,double z){
        double low=0,high=1;
        for(int axis=0;axis<3;axis++){
            double pad=axis==0?x:axis==1?y:z, start=a.get(axis),dir=b.get(axis)-start;
            if(Math.abs(dir)<1e-12){if(start < -pad||start > 1+pad)return -1;}
            else {double t0=(-pad-start)/dir,t1=(1+pad-start)/dir;
                low=Math.max(low,Math.min(t0,t1));high=Math.min(high,Math.max(t0,t1));if(low>high)return -1;}
        }return (low+high)*.5;
    }
}
