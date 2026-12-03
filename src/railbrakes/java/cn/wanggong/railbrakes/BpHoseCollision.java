package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/** Bounded collision work in the connector's own block coordinate system. */
public final class BpHoseCollision {
    private BpHoseCollision() { }

    public static List<AABB> boxes(BpConnectorBlockEntity c, AABB bounds) {
        var result = new ArrayList<AABB>();
        var port=cn.wanggong.railbrakes.block.PneumaticEndpointBlock.cablePortPosition(c,BpHose.face(c));
        // No chunk loads and no unbounded vehicle-wide block scan. Hose reach is at most 3 m.
        int visited = 0;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) {
            if (++visited > 1024) break;
            if (!c.getLevel().hasChunkAt(pos)) continue;
            for (var box : c.getLevel().getBlockState(pos).getCollisionShape(c.getLevel(),pos).toAabbs()) {
                var moved = box.move(pos);
                if(pos.equals(c.getBlockPos())&&moved.inflate(.005).contains(port))continue;
                if (moved.intersects(bounds)) result.add(moved);
            }
        }
        // Offset connectors can live outside the scanned block cells.
        for (var box : c.getBlockState().getCollisionShape(c.getLevel(),c.getBlockPos()).toAabbs()) {
            var moved = box.move(c.getBlockPos());
            if(moved.inflate(.005).contains(port))continue;
            if (moved.intersects(bounds) && !result.contains(moved)) result.add(moved);
        }
        return result;
    }

    /** Clamp reach and keep a loose hose on the outlet side of its mounting plane. */
    public static Vec3 constrain(Vec3 point, Vec3 anchor, Vec3 outward, double length) {
        var d = point.subtract(anchor);
        double clearance = Math.min(.10,length*.3);
        double front = d.dot(outward);
        if (front < clearance) d = d.add(outward.scale(clearance-front));
        if (d.lengthSqr() > length*length) d = d.normalize().scale(length);
        return anchor.add(d);
    }

    /** Swept sphere against expanded boxes, including zero-distance/embedded starts. */
    public static Vec3 sweep(Vec3 start, Vec3 end, List<AABB> boxes, double radius) {
        var movement = end.subtract(start);
        double distance = movement.length();
        double nearest = distance;
        for (var box : boxes) {
            var expanded = box.inflate(radius);
            if (expanded.contains(start)) return start;
            var hit = expanded.clip(start,end);
            if (hit.isPresent()) nearest = Math.min(nearest,start.distanceTo(hit.get()));
        }
        return distance < 1e-9 ? start : nearest>=distance?end:start.add(movement.scale(Math.max(0,nearest-.001)/distance));
    }

    public static boolean clear(Vec3 point, List<AABB> boxes, double radius) {
        for (var box : boxes) if (box.inflate(radius).contains(point)) return false;
        return true;
    }

    /** Recover from an old embedded endpoint via the clear valve outlet, never a far wall face. */
    public static Vec3 resolve(Vec3 previous, Vec3 desired, Vec3 anchor, Vec3 outward,
                                double length, List<AABB> boxes) {
        double radius = Math.min(.14,length*.3);
        var outlet = anchor.add(outward.scale(Math.min(.20,length*.6)));
        desired = constrain(desired,anchor,outward,length);
        previous = constrain(previous,anchor,outward,length);
        var obstacles = boxes;
        if (!clear(previous,obstacles,radius)) previous = outlet;
        var next = sweep(previous,desired,obstacles,radius);
        // Keep gravity and inertia parallel to the mounting wall when the normal motion is blocked.
        double inward = desired.subtract(previous).dot(outward);
        if (inward < 0 && next.distanceToSqr(desired)>1e-8) {
            var slide = sweep(previous,desired.subtract(outward.scale(inward)),obstacles,radius);
            if (slide.distanceToSqr(desired)<next.distanceToSqr(desired)) next = slide;
        }
        next = constrain(next,anchor,outward,length);
        // A length projection or a moving wall may cross a surface: recheck from the outlet.
        next = sweep(outlet,next,obstacles,radius);
        return constrain(next,anchor,outward,length);
    }
}
