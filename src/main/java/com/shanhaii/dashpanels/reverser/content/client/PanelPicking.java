package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import dev.ryanhcode.sable.companion.SableCompanion;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import oshi.util.tuples.Pair;

public final class PanelPicking {
    private static final ThreadLocal<Boolean> OCCLUSION_PASS = ThreadLocal.withInitial(() -> false);
    public static boolean ignoresPanelAnchors() { return OCCLUSION_PASS.get(); }
    /** Sable creates fresh ClipContexts for plot rays, so a context subclass cannot carry this rule. */
    public static net.minecraft.world.phys.BlockHitResult clipOccluders(net.minecraft.world.entity.player.Player player, Vec3 eye, Vec3 end) {
        boolean previous = OCCLUSION_PASS.get();
        OCCLUSION_PASS.set(true);
        try {
            return player.level().clip(new net.minecraft.world.level.ClipContext(eye, end,
                    net.minecraft.world.level.ClipContext.Block.OUTLINE,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        } finally {
            if (previous) OCCLUSION_PASS.set(true); else OCCLUSION_PASS.remove();
        }
    }
    public record Ray(Vec3 eye, Vec3 end) {}
    public static Ray ray(AbstractPanelBlockEntity panel, Vec3 eye, Vec3 view, float partial) {
        var player = Minecraft.getInstance().player;
        double reach = player == null ? 0 : player.blockInteractionRange();
        var e = new Vector3d(eye.x, eye.y, eye.z);
        var t = new Vector3d(eye.x + view.x * reach, eye.y + view.y * reach, eye.z + view.z * reach);
        var body = SableCompanion.INSTANCE.getContainingClient(panel);
        if (body != null) { body.renderPose(partial).transformPositionInverse(e); body.renderPose(partial).transformPositionInverse(t); }
        var p = Vec3.atLowerCornerOf(panel.getBlockPos());
        return new Ray(new Vec3(e.x,e.y,e.z).subtract(p), new Vec3(t.x,t.y,t.z).subtract(p));
    }
    public static Pair<Double, Vec3> module(Module module, Vec3 eye, Vec3 view, float partial) {
        var ray = ray(module.parentBlockEntity, eye, view, partial);
        var hit = PanelGeometry.clip(module.getVoxelShape(), PanelGeometry.shape(module), ray.eye, ray.end);
        return hit == null ? null : new Pair<>(hit.distanceSquared(), hit.local().add(module.getPos().x/16.0, 0, module.getPos().y/16.0));
    }
    public static Double panel(AbstractPanelBlockEntity panel, Vec3 eye, Vec3 view, float partial) {
        var ray = ray(panel, eye, view, partial);
        var bodyHit = PanelGeometry.clip(panel.getBlockState().getShape(panel.getLevel(),panel.getBlockPos()), PanelGeometry.body(panel), ray.eye, ray.end);
        Double nearest = bodyHit == null ? null : bodyHit.distanceSquared();
        for (var module : panel.getModules().values()) {
            if (PlacementManager.isMovingModule(module)) continue;
            var hit = PanelGeometry.clip(module.getVoxelShape(),PanelGeometry.shape(module),ray.eye,ray.end);
            if (hit != null && (nearest == null || hit.distanceSquared() < nearest)) nearest = hit.distanceSquared();
        }
        return nearest;
    }
}
