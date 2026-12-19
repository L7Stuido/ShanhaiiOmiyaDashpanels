package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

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
        // Use the same displaced model and per-port depth as the highlight. The plug
        // stands proud of the face, the empty receptacle does not.
        var hit = PanelGeometry.serverHit(player, socket);
        double reach = player.blockInteractionRange();
        if (hit == null || hit.distanceSquared() > reach * reach) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(Math.sqrt(hit.distanceSquared())));
        var obstacle = player.level().clip(new net.minecraft.world.level.ClipContext(eye, end,
                net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        if (obstacle.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && !obstacle.getBlockPos().equals(socket.getParentPos())) return null;
        for (var port : socket.ports()) {
            if (socket.portShape(port.index()).bounds().inflate(1e-5).contains(hit.local())) return port;
        }
        return null;
    }

    private static Vec3 localPoint(CouplingSocketModule socket, Vec3 local) {
        Vector3f point = moduleMatrix(socket).transformPosition(local.toVector3f());
        return new Vec3(point.x, point.y, point.z).add(Vec3.atLowerCornerOf(socket.getParentPos()));
    }
}
