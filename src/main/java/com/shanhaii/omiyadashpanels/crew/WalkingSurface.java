package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.reflect.Method;
import java.util.List;

/** Feet and head clearance use the same player-solid mask as the Workshop importer. */
public final class WalkingSurface {
    private record Workshop(Method at, Method shape) {
        static Workshop load() {
            try {
                var type = Class.forName("jp.omiyalab.trainlighting.vehicle.PlacedDoors");
                return new Workshop(type.getMethod("at", net.minecraft.world.level.BlockGetter.class, BlockPos.class),
                        type.getMethod("shape",BlockPos.class,boolean.class));
            } catch (ReflectiveOperationException | LinkageError missing) {
                return null;
            }
        }
    }
    private static final Workshop WORKSHOP = Workshop.load();

    public static boolean marked(Level level,BlockPos anchor) {
        if (WORKSHOP==null) return false;
        try {
            var car=WORKSHOP.at.invoke(null,level,anchor);
            if (car==null) return false;
            var model=car.getClass().getField("model").get(car);
            return (boolean)model.getClass().getMethod("hasMarkedSolids").invoke(model);
        } catch (ReflectiveOperationException | LinkageError missing) {
            return false;
        }
    }

    static Object model(Level level,BlockPos anchor) {
        if (WORKSHOP==null) return null;
        try {
            return WORKSHOP.at.invoke(null,level,anchor);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    static List<AABB> boxes(Level level,BlockPos pos,Object owner) {
        var state = level.getBlockState(pos);
        if (WORKSHOP!=null) {
            try {
                if (owner!=null) {
                    var actual=(VoxelShape)WORKSHOP.shape.invoke(owner,pos,false);
                    if (!actual.isEmpty()) return actual.toAabbs();
                }
                var vehicle = WORKSHOP.at.invoke(null,level,pos);
                if (vehicle!=null) return ((VoxelShape)WORKSHOP.shape.invoke(vehicle,pos,false)).toAabbs();
                if (state.hasBlockEntity() && CabinPlan.isWorkshop(level.getBlockEntity(pos))) return List.of();
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                // Older Workshop builds expose only the ordinary collision shape.
            }
        }
        return state.getCollisionShape(level,pos).toAabbs();
    }

    /** Return an actual supported surface near the painted plane, or NaN for a gap/obstacle. */
    public static double height(Level level, BlockPos cell, double plane) {
        if (!level.hasChunkAt(cell)) return Double.NaN;
        double top = Double.NEGATIVE_INFINITY;
        double ceiling = Double.POSITIVE_INFINITY;
        for (int y = (int)Math.floor(plane-.52); y <= Math.floor(plane+2.32); y++) {
            var pos = cell.atY(y);
            for (var box : boxes(level,pos,null)) {
                if (box.maxX<=.25 || box.minX>=.75 || box.maxZ<=.25 || box.minZ>=.75) continue;
                if (box.maxY+y <= plane+.51 && box.minX<=.5 && box.maxX>=.5 && box.minZ<=.5 && box.maxZ>=.5)
                    top = Math.max(top,box.maxY+y);
                else if (box.maxY+y>plane+.51) ceiling = Math.min(ceiling,box.minY+y);
            }
        }
        return top>=plane-.51 && ceiling-top>=1.8 ? top : Double.NaN;
    }
}
