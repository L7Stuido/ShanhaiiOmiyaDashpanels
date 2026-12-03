package com.shanhaii.dashpanels.reverser.content;

import org.joml.Vector3d;

/** Visual length only; never changes the installed cable's break distance. */
public final class CableCurve {
    public static final double AUTOMATIC = -1, MAX_SLACK = 3;
    public static double sanitize(double value) {
        return Double.isFinite(value) && value >= 0 ? Math.clamp(value,0,MAX_SLACK) : AUTOMATIC;
    }
    public static void build(Vector3d[] points,Vector3d start,Vector3d end,Vector3d down,Vector3d endDown,double slack) {
        double distance=start.distance(end);
        double bend=Math.clamp(distance*.12,.04,.3), sag=Math.min(distance*.25,2);
        slack=sanitize(slack);
        if(slack>=0){
            bend=Math.min(bend,slack*.2);
            double low=0,high=distance+slack;
            // Fixed bounded work and the same sampled arc used by the mesh.
            for(int pass=0;pass<18;pass++){
                sag=(low+high)*.5;
                fill(points,start,end,down,endDown,bend,sag);
                if(length(points)>distance+slack)high=sag;else low=sag;
            }
            sag=(low+high)*.5;
        }
        fill(points,start,end,down,endDown,bend,sag);
    }
    private static void fill(Vector3d[] points,Vector3d start,Vector3d end,Vector3d down,Vector3d endDown,double bend,double sag){
        var c1=new Vector3d(start).fma(bend,down);var c2=new Vector3d(end).fma(bend,endDown);
        for(int i=0;i<points.length;i++){
            double t=i/(double)(points.length-1),u=1-t;
            points[i].set(start).mul(u*u*u).fma(3*u*u*t,c1).fma(3*u*t*t,c2).fma(t*t*t,end).add(0,-16*sag*t*t*u*u,0);
        }
    }
    public static double length(Vector3d[] points){double length=0;for(int i=1;i<points.length;i++)length+=points[i-1].distance(points[i]);return length;}
}
