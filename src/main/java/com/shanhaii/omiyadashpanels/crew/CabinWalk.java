package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Quarter-block footpaths confined to the imported deck. Reuse sampled columns for a car. */
public final class CabinWalk {
    private final Level level;
    private final BlockPos anchor;
    private final double floor;
    private final Object owner;
    private record Sample(BlockState state, List<AABB> boxes) {}
    private final Map<BlockPos,Sample> collision = new HashMap<>();
    private final Map<Grid,Boolean> passable = new HashMap<>();

    public CabinWalk(Level level,BlockPos anchor,int offset) {
        this.level=level;
        this.anchor=anchor;
        owner=WalkingSurface.model(level,anchor);
        floor=1+offset/16d;
    }

    boolean unchanged() {
        for (var entry : collision.entrySet()) {
            var pos = entry.getKey();
            if (!level.hasChunkAt(pos) || level.getBlockState(pos) != entry.getValue().state) return false;
        }
        return true;
    }

    private Sample sample(BlockPos pos) {
        return new Sample(level.getBlockState(pos), WalkingSurface.boxes(level,pos,owner));
    }

    public boolean clear(Vec3 at) {
        double radius=.19;
        boolean support=false;
        for (int x=(int)Math.floor(at.x-radius); x<=Math.floor(at.x+radius); x++) {
            for (int z=(int)Math.floor(at.z-radius); z<=Math.floor(at.z+radius); z++) {
                for (int y=(int)Math.floor(floor-.13); y<=Math.floor(floor+1.78); y++) {
                    var pos=anchor.offset(x,y,z);
                    var boxes=collision.computeIfAbsent(pos,this::sample).boxes;
                    for (var box:boxes) {
                        if (box.maxY+y<floor-.13 || box.minY+y>=floor+1.78) continue;
                        double dx=at.x-x, dz=at.z-z;
                        if (box.maxY+y<=floor+.055) {
                            if (box.minX<=dx && box.maxX>=dx && box.minZ<=dz && box.maxZ>=dz) support=true;
                        } else if (box.minX<dx+radius && box.maxX>dx-radius && box.minZ<dz+radius && box.maxZ>dz-radius)
                            return false;
                    }
                }
            }
        }
        return support;
    }

    private record Grid(int x,int z) {
        Vec3 at(double y) { return new Vec3(x*.25,y,z*.25); }
        int distance(Grid to) {
            int dx=Math.abs(x-to.x), dz=Math.abs(z-to.z);
            return Math.max(dx,dz)*10+Math.min(dx,dz)*4;
        }
    }
    private record Step(Grid grid,int cost,int estimate,Step previous) {}

    private boolean open(Grid cell) {
        return passable.computeIfAbsent(cell,p->clear(p.at(floor)));
    }

    private Grid nearest(Vec3 target,double range) {
        int cx=(int)Math.round(target.x*4), cz=(int)Math.round(target.z*4);
        Grid best=null;
        double distance=range*range;
        int r=(int)Math.ceil(range*4);
        for (int dx=-r;dx<=r;dx++) for (int dz=-r;dz<=r;dz++) {
            var grid=new Grid(cx+dx,cz+dz);
            double d=target.distanceToSqr(grid.at(floor));
            if (d<distance && open(grid)) {
                best=grid;
                distance=d;
            }
        }
        return best;
    }

    /** Door thresholds may be outside the floor footprint. Only this short crossing is exempt. */
    public List<Vec3> route(List<Vec3> points) {
        if (points.size()<2) return List.of();
        var path=new ArrayList<Vec3>();
        path.add(points.getFirst());
        Grid last=nearest(points.getFirst(),.82);
        if (last==null) return List.of();
        path.add(last.at(floor));
        for (int i=1;i<points.size();i++) {
            var next=nearest(points.get(i),.58);
            if (next==null || !connect(last,next,path)) return List.of();
            last=next;
        }
        var end=points.getLast();
        if (clear(end) && !end.equals(path.getLast())) path.add(end);
        return path;
    }

    private boolean connect(Grid start,Grid end,List<Vec3> path) {
        if (start.equals(end)) return true;
        var frontier=new PriorityQueue<Step>(Comparator.comparingInt(Step::estimate));
        var costs=new HashMap<Grid,Integer>();
        frontier.add(new Step(start,0,start.distance(end),null));
        costs.put(start,0);
        while (!frontier.isEmpty() && costs.size()<=4096) {
            var current=frontier.remove();
            var here=current.grid;
            if (current.cost!=costs.get(here)) continue;
            if (here.equals(end)) {
                var tail=new ArrayDeque<Vec3>();
                for (var step=current;step.previous!=null;step=step.previous) tail.addFirst(step.grid.at(floor));
                path.addAll(tail);
                return true;
            }
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                if (dx==0 && dz==0) continue;
                var cell=new Grid(here.x+dx,here.z+dz);
                int cost=current.cost+here.distance(cell);
                if (cost>=costs.getOrDefault(cell,Integer.MAX_VALUE) || !open(cell)) continue;
                if (dx!=0 && dz!=0 && (!open(new Grid(cell.x,here.z)) || !open(new Grid(here.x,cell.z)))) continue;
                costs.put(cell,cost);
                frontier.add(new Step(cell,cost,cost+cell.distance(end),current));
            }
        }
        return false;
    }
}
