package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.*;

/** One set of coordinates for the selected body and separate Workshop fittings mounted on it. */
final class WorkshopCar {
    private static final String PACKAGE = "jp.omiyalab.trainlighting.vehicle.";
    record Leaf(BlockPos owner, String id, String name, AABB bounds, Object state, Method progress) {
        boolean passenger() {
            String lower=name.toLowerCase(Locale.ROOT);
            return !lower.matches(".*(驾驶|乘务|司机|贯通|内门|運転|乗務|貫通|crew|driver|gangway|cab door).*");
        }
        double opening(long now) {
            try {
                return (double)progress.invoke(state,id,(double)now);
            } catch (ReflectiveOperationException failure) {
                return 0;
            }
        }
        boolean open(long now) { return opening(now)>=.995; }
    }
    final BlockPos anchor;
    final List<Vec3> seats = new ArrayList<>();
    final List<Leaf> leaves = new ArrayList<>();
    private final ServerLevel level;
    private final Class<?> type;
    final boolean marked;
    final boolean alongZ;

    WorkshopCar(ServerLevel level,BlockEntity owner) throws ReflectiveOperationException {
        this.level=level;
        anchor=owner.getBlockPos();
        type=Class.forName(PACKAGE+"PlacedDoors");
        Object vehicle=part(owner);
        if (vehicle==null) throw new IllegalArgumentException("请选择带实体地板、座位或门的工坊车体");
        Object model=type.getField("model").get(vehicle);
        marked=(boolean)model.getClass().getMethod("hasMarkedSolids").invoke(model);
        append(owner,vehicle);
        // Bounds are in Sable storage coordinates. Adjacent cars can share the same plot.
        var shape=new AABB(anchor);
        var cells=type.getDeclaredMethod("sharedCells");
        cells.setAccessible(true);
        for (var pos:(Set<?>)cells.invoke(vehicle)) shape=shape.minmax(new AABB((BlockPos)pos));
        alongZ=shape.getZsize()>=shape.getXsize();
        if (SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ServerSubLevel body && body.getPlot()!=null) {
            var fittings=new TreeMap<BlockPos,BlockEntity>();
            for (var holder:body.getPlot().getLoadedChunks()) {
                for (var part:holder.getChunk().getBlockEntities().values()) {
                    var pos=part.getBlockPos();
                    if (!pos.equals(anchor) && shape.contains(pos.getCenter()) && CabinPlan.isWorkshop(part))
                        fittings.put(pos,part);
                }
            }
            for (var fitting:fittings.values()) {
                Object other=part(fitting);
                if (other!=null) append(fitting,other);
            }
        }
    }

    private Object part(BlockEntity owner) throws ReflectiveOperationException {
        var result=type.getMethod("at",net.minecraft.world.level.BlockGetter.class,BlockPos.class)
                .invoke(null,level,owner.getBlockPos());
        return result!=null && type.getField("owner").get(result)==owner ? result : null;
    }

    private void append(BlockEntity owner,Object vehicle) throws ReflectiveOperationException {
        var positions=Class.forName(PACKAGE+"VehicleSeats").getMethod("positions",ServerLevel.class,BlockPos.class);
        for (var point:(List<?>)positions.invoke(null,level,owner.getBlockPos()))
            seats.add(((Vec3)point).subtract(Vec3.atLowerCornerOf(anchor)));
        Object model=type.getField("model").get(vehicle);
        Object state=type.getField("state").get(vehicle);
        var progress=state.getClass().getMethod("progress",String.class,double.class);
        var rotation=owner.getClass().getMethod("getRotations",net.minecraft.world.level.block.state.BlockState.class)
                .invoke(owner,owner.getBlockState());
        var bounds=model.getClass().getMethod("leafBounds",String.class,double.class,boolean.class,rotation.getClass());
        var specs=(Map<?,?>)model.getClass().getField("doors").get(model);
        var names=(Map<?,?>)model.getClass().getField("groupNames").get(model);
        var offset=owner.getBlockPos().getCenter().subtract(Vec3.atLowerCornerOf(anchor));
        for (var key:specs.keySet()) {
            AABB closed=null;
            for (var box:(List<?>)bounds.invoke(model,key,0d,false,rotation)) {
                var local=((AABB)box).move(offset);
                closed=closed==null ? local : closed.minmax(local);
            }
            if (closed!=null) leaves.add(new Leaf(owner.getBlockPos(),key.toString(),
                    Objects.toString(names.get("door-"+key),""),closed,state,progress));
        }
    }

    private static CabinPlan.Point point(double x,double z) {
        return new CabinPlan.Point((int)Math.round((x-.5)*16),(int)Math.round((z-.5)*16));
    }

    CabinPlan.Detection detect() {
        var doors=new ArrayList<CabinPlan.Point>();
        var entries=new ArrayList<CabinPlan.Point>();
        var aisle=new TreeMap<Integer,CabinPlan.Point>();
        var heights=new ArrayList<Double>();
        for (var leaf:leaves) {
            if (!leaf.passenger()) continue;
            var p=leaf.bounds.getCenter();
            if (Math.abs((alongZ?p.x:p.z)-.5)<.35) continue;
            doors.add(point(p.x,p.z));
            addAisle(aisle,p);
            heights.add(leaf.bounds.minY);
        }
        for (var seat:seats) heights.add(seat.y-.5);
        if (heights.isEmpty()) throw new IllegalArgumentException("本车没有可识别的座位或客门");
        heights.sort(Double::compare);
        double deck=heights.get(heights.size()/2);
        if (marked) {
            double actual=WalkingSurface.height(level,anchor,anchor.getY()+deck);
            if (Double.isFinite(actual)) deck=actual-anchor.getY();
        }
        for (var seat:seats) {
            double side=(alongZ?seat.x:seat.z)-.5;
            double inward=Math.copySign(Math.min(.64,Math.abs(side)*.55),side);
            entries.add(point(seat.x-(alongZ?inward:0),seat.z-(alongZ?0:inward)));
            addAisle(aisle,seat);
        }
        return new CabinPlan.Detection((int)Math.round((deck-1)*16),List.copyOf(aisle.values()),
                doors,entries,leaves.size());
    }

    private void addAisle(Map<Integer,CabinPlan.Point> aisle,Vec3 p) {
        var at=point(alongZ?.5:p.x,alongZ?p.z:.5);
        aisle.put(alongZ?at.z():at.x(),at);
    }
}
