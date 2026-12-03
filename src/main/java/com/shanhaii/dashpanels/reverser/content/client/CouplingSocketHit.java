package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.*;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import oshi.util.tuples.Pair;

public final class CouplingSocketHit {
    public static Pair<Double, Vec3> clip(CouplingSocketModule socket, Vec3 eye, Vec3 view, float partial) {
        var player = Minecraft.getInstance().player; if (player == null) return null;
        Vector3d origin = new Vector3d(eye.x, eye.y, eye.z), direction = new Vector3d(view.x, view.y, view.z);
        var body = SableCompanion.INSTANCE.getContainingClient(socket.parentBlockEntity);
        if (body != null) {
            body.renderPose(partial).transformPositionInverse(origin);
            body.renderPose(partial).transformNormalInverse(direction);
        }
        var pos = socket.getParentPos(); origin.sub(pos.getX(), pos.getY(), pos.getZ());
        var inverse = CouplingGeometry.moduleMatrix(socket).invert();
        var o = inverse.transformPosition(new org.joml.Vector3f((float) origin.x, (float) origin.y, (float) origin.z));
        var v = inverse.transformDirection(new org.joml.Vector3f((float) direction.x, (float) direction.y, (float) direction.z));
        Vec3 start = new Vec3(o.x, o.y, o.z), end = start.add(v.x * player.blockInteractionRange(), v.y * player.blockInteractionRange(), v.z * player.blockInteractionRange());
        var hit = socket.getVoxelShape().clip(start, end, BlockPos.ZERO);
        if (hit == null) return null;
        Vec3 local = hit.getLocation();
        return new Pair<>(local.distanceToSqr(start), local.add(socket.getPos().x / 16.0, 0, socket.getPos().y / 16.0));
    }
}
