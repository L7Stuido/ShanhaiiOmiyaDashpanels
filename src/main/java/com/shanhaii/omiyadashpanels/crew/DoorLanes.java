package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Closed leaf geometry in car-local blocks. Distinct leaves must both clear a shared aperture. */
record DoorLanes(ModelSeats.Door first, ModelSeats.Door second, List<ModelSeats.Door> lanes) {
    static int capacity(double width) {
        if (!Double.isFinite(width) || width<=0) return 1;
        int lanes=Math.clamp((int)Math.floor(width/.60 + 1e-6),1,10);
        return lanes*2;
    }

    boolean open(ModelSeats car,long now) {
        return car.open(first,now) && (second==null || car.open(second,now));
    }

    private static double middle(ModelSeats.Door door,Direction along) {
        var box=door.leaf().bounds();
        var p=box==null ? door.point() : box.getCenter();
        return along.getAxis()==Direction.Axis.Z ? p.z : p.x;
    }

    private static double width(AABB box,Direction along) {
        if (box==null) return 0;
        return along.getAxis()==Direction.Axis.Z ? box.getZsize() : box.getXsize();
    }

    static boolean pair(ModelSeats.Door a,ModelSeats.Door b,Direction along) {
        var left=a.leaf().bounds();
        var right=b.leaf().bounds();
        if (left==null || right==null || a.side(along)!=b.side(along)
                || width(left,along)<=0 || width(right,along)<=0) return false;
        var delta=left.getCenter().subtract(right.getCenter());
        double gap=Math.abs(middle(a,along)-middle(b,along))-(width(left,along)+width(right,along))/2;
        double lateral=along.getAxis()==Direction.Axis.Z ? delta.x : delta.z;
        return Math.abs(lateral)<.20 && Math.abs(delta.y)<.30 && gap>=-.14 && gap<=.12;
    }

    static List<DoorLanes> layout(List<ModelSeats.Door> doors,Direction travel) {
        var result=new ArrayList<DoorLanes>();
        var along=travel.getAxis()==Direction.Axis.Z ? Direction.SOUTH : Direction.EAST;
        var sorted=new ArrayList<>(doors);
        sorted.sort(Comparator.comparingInt((ModelSeats.Door d)->d.side(along))
                .thenComparingDouble(d->middle(d,along)));
        for (int i=0;i<sorted.size();i++) {
            var first=sorted.get(i);
            var box=first.leaf().bounds();
            ModelSeats.Door second=null;
            if (i+1<sorted.size() && pair(first,sorted.get(i+1),along)) {
                second=sorted.get(++i);
                box=box.minmax(second.leaf().bounds());
            }
            int count=capacity(width(box,along));
            var center=second==null ? first.point() : first.point().lerp(second.point(),.5);
            var lanes=new ArrayList<ModelSeats.Door>(count);
            for (int j=0;j<count;j++) {
                double offset=((j+.5)/count-.5)*width(box,along);
                lanes.add(count==1 && second==null ? first
                        : new ModelSeats.Door(first.leaf(),center.relative(along,offset)));
            }
            result.add(new DoorLanes(first,second,List.copyOf(lanes)));
        }
        return List.copyOf(result);
    }
}
