package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Persistent transform in the panel's facing-relative coordinate system. Units are blocks/degrees. */
public record PanelTransform(Vec3 offset, Vec3 rotation, Vec3 pivot) {
    public static final PanelTransform IDENTITY = new PanelTransform(Vec3.ZERO, Vec3.ZERO, new Vec3(.5, .5, .5));
    public PanelTransform {
        if (!valid(offset, 16) || !valid(rotation, 36000) || !valid(pivot, 16))
            throw new IllegalArgumentException("Invalid panel transform");
    }
    private static boolean valid(Vec3 v, double limit) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z)
                && Math.abs(v.x) <= limit && Math.abs(v.y) <= limit && Math.abs(v.z) <= limit;
    }
    public Matrix4f matrix() {
        return new Matrix4f().translate(offset.toVector3f())
                .rotateAround(new Quaternionf().rotationXYZ((float)Math.toRadians(rotation.x),
                        (float)Math.toRadians(rotation.y), (float)Math.toRadians(rotation.z)),
                        (float)pivot.x, (float)pivot.y, (float)pivot.z);
    }
    public CompoundTag save() {
        var n = new CompoundTag(); put(n, "offset", offset); put(n, "rotation", rotation); put(n, "pivot", pivot); return n;
    }
    public static PanelTransform load(CompoundTag n) {
        if (n.isEmpty()) return IDENTITY;
        try { return new PanelTransform(get(n, "offset"), get(n, "rotation"), get(n, "pivot")); }
        catch (IllegalArgumentException invalid) { return IDENTITY; }
    }
    private static void put(CompoundTag n, String k, Vec3 v) {
        var t = new CompoundTag(); t.putDouble("x", v.x); t.putDouble("y", v.y); t.putDouble("z", v.z); n.put(k, t);
    }
    private static Vec3 get(CompoundTag n, String k) {
        var t = n.getCompound(k); return new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"));
    }
}
