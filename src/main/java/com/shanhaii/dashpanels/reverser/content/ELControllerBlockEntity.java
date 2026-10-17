package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.PanelType;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2i;
import org.joml.Vector3f;

import java.util.function.BiConsumer;

import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;

/** DashPanels module host for the six physical faces of the EL controller. */
public class ELControllerBlockEntity extends AbstractPanelBlockEntity {
    public static final int GRID_WIDTH = 23;
    public static final int GRID_HEIGHT = 18;
    // Hit volumes are thin, reference-face-derived strips. Keep the plane
    // tolerance narrow enough that their bounding corners cannot accept an
    // instrument outside the visible cockpit panel.
    private static final float SURFACE_TOLERANCE = 0.08f;

    public ELControllerBlockEntity(BlockPos pos, BlockState blockState) {
        super(PanelType.DEFAULT, ReverserBlockEntities.ELCONTROLLER.get(), pos, blockState);
    }

    @Override
    public boolean tryAddModule(String name, Module module) {
        return ELControllerSurface.forModule(module) != null && super.tryAddModule(name, module);
    }

    @Override
    public boolean collidesWithOther(Module module) {
        if (ELControllerSurface.forModule(module) == null) {
            return true;
        }
        return super.collidesWithOther(module);
    }

    @Override
    public void transformPanelClipping(PoseStack stack) {
        // The renderer and placement path apply the selected surface basis per module.
    }

    @Override
    public boolean canPlaceModuleOnSurface(Vec3 position, Direction face) {
        Vector3f modelPoint = new Vector3f((float) position.x + 0.5f,
                (float) position.y, (float) position.z + 0.5f);
        for (ELControllerSurface surface : ELControllerSurface.values()) {
            if (surface.containsPoint(modelPoint, SURFACE_TOLERANCE)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Vector2i getPosForModule(Vec3 localSpace) {
        Vector3f modelPoint = new Vector3f((float) localSpace.x + 0.5f,
                (float) localSpace.y, (float) localSpace.z + 0.5f);
        ELControllerSurface closest = null;
        float closestDistance = Float.MAX_VALUE;
        for (ELControllerSurface surface : ELControllerSurface.values()) {
            Vector3f relative = new Vector3f(modelPoint).sub(surface.origin());
            float distance = Math.abs(relative.dot(surface.normal()));
            if (distance < closestDistance && surface.containsPoint(modelPoint, SURFACE_TOLERANCE)) {
                closest = surface;
                closestDistance = distance;
            }
        }
        return closest == null ? new Vector2i(-1000, -1000) : closest.positionForPoint(modelPoint);
    }

    @Override
    public BiConsumer<Module, PoseStack> getIndividualModuleTransform() {
        return (module, stack) -> {
            ELControllerSurface surface = ELControllerSurface.forModule(module);
            if (surface != null) {
                surface.apply(stack, module);
            }
        };
    }

    @Override
    public void renderTransform(PoseStack poseStack) {
        // Surface transforms are applied by ELControllerRenderer.
    }

    @Override
    public Vector2i getContentArea() {
        return new Vector2i(GRID_WIDTH, GRID_HEIGHT);
    }

    public static PolyVoxel surfaceShape(ELControllerSurface surface) {
        return new PolyVoxel(surface.atlasX(), surface.atlasY(),
                surface.atlasX() + surface.width(), surface.atlasY() + surface.height());
    }
}
