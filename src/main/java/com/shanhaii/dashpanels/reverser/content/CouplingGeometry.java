package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.PanelType;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Quaternionf;

/** The same panel, module and user transforms used for rendering, without a client dependency. */
public final class CouplingGeometry {
    // Stable logical connection anchor one pixel below the plug underside.
    // Rendering starts at the actual underside and no longer draws a rigid lead.
    // Socket render rotation maps raw (x,y,z) to module (3-x,z,y)/16.
    public static final Vec3 PORT = new Vec3(1.5 / 16.0, 3.125 / 16.0, -.5 / 16.0);
    private static final Vec3 LEAD_END = PORT.add(0, 0, -3.0 / 16.0);
    private CouplingGeometry() { }

    public static Matrix4f moduleMatrix(CouplingSocketModule socket) {
        return PanelGeometry.model(socket);
    }

    private static float radians(double degrees) { return (float) Math.toRadians(degrees); }

    public static Vec3 localPort(CouplingSocketModule socket) {
        return localPort(socket.port(0));
    }

    /** Legacy direction probe, following every module/mount rotation; not a rendered segment. */
    public static Vec3 localLeadEnd(CouplingSocketModule socket) {
        return localLeadEnd(socket.port(0));
    }

    public static Vec3 localPort(CouplingPort port) { return localPoint(port.module(), PORT.add(port.offset())); }
    public static Vec3 localLeadEnd(CouplingPort port) { return localPoint(port.module(), LEAD_END.add(port.offset())); }

    public static CouplingPort pickPort(CouplingSocketModule socket, net.minecraft.world.entity.player.Player player) {
        Vec3 eye = player.getEyePosition(), end = eye.add(player.getViewVector(1).scale(player.blockInteractionRange()));
        var body = CouplingPanels.body(socket);
        if (body != null) {
            org.joml.Vector3d e = new org.joml.Vector3d(eye.x, eye.y, eye.z), t = new org.joml.Vector3d(end.x, end.y, end.z);
            body.logicalPose().transformPositionInverse(e); body.logicalPose().transformPositionInverse(t);
            eye = new Vec3(e.x, e.y, e.z); end = new Vec3(t.x, t.y, t.z);
        }
        Matrix4f inverse = moduleMatrix(socket).invert();
        Vector3f e = inverse.transformPosition(eye.subtract(Vec3.atLowerCornerOf(socket.getParentPos())).toVector3f());
        Vector3f t = inverse.transformPosition(end.subtract(Vec3.atLowerCornerOf(socket.getParentPos())).toVector3f());
        Vec3 start = new Vec3(e.x, e.y, e.z), finish = new Vec3(t.x, t.y, t.z);
        CouplingPort best = null; double distance = Double.POSITIVE_INFINITY;
        for (var port : socket.ports()) {
            Vec3 offset = port.offset();
            var hit = net.minecraft.world.level.block.Block.box(0, 0, 0, 3, 4, 4).move(offset.x, offset.y, offset.z)
                    .clip(start, finish, net.minecraft.core.BlockPos.ZERO);
            if (hit != null && hit.getLocation().distanceToSqr(start) < distance) {
                best = port; distance = hit.getLocation().distanceToSqr(start);
            }
        }
        return best;
    }

    private static Vec3 localPoint(CouplingSocketModule socket, Vec3 local) {
        Vector3f point = moduleMatrix(socket).transformPosition(local.toVector3f());
        return new Vec3(point.x, point.y, point.z).add(Vec3.atLowerCornerOf(socket.getParentPos()));
    }
}
