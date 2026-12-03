package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.util.FlatAABB;
import org.joml.Matrix4f;
import org.joml.Vector2i;
import org.joml.Vector3f;

import java.util.Locale;

/** A named physical cockpit face and its logical DashPanels grid rectangle. */
public enum ELControllerSurface {
    YELLOW_MAIN("yellow_main", 0, 0, 6, 9,
            point(14.0f, 18.025f, 16.0f),
            point(1.0f, 0.0f, 0.0f), point(0.0f, 0.0f, -1.0f)),
    RED_LOWER("red_lower", 16, 0, 3, 3,
            point(2.0f, 17.0f, 12.25f),
            point(1.0f, 0.0f, 0.0f), point(0.0f, 0.0f, -1.0f)),
    BLUE_STATUS("blue_status", 16, 5, 2, 2,
            // The speedometer's backing face follows the adjacent blue Blockbench
            // reference square: centered on its driver-facing side and yawed -45 degrees around Y.
            point(1.25f, 23.0f, 5.4571068f),
            point(0.7071068f, 0.0f, -0.7071068f),
            point(0.0f, 1.0f, 0.0f),
            0.18f, 1.25f),
    RED_UPPER("red_upper", 20, 0, 3, 3,
            point(0.0f, 21.0f, 10.25f),
            point(1.0f, 0.0f, 0.0f), point(0.0f, 0.0f, -1.0f)),
    YELLOW_RIGHT_TOP("yellow_right_top", 8, 0, 6, 5,
            point(14.0f, 18.034868f, 7.058263f),
            point(1.0f, 0.0f, 0.0f),
            point(0.0f, 0.7372773f, -0.6755902f)),
    YELLOW_RIGHT_BOTTOM("yellow_right_bottom", 0, 11, 11, 7,
            point(3.0f, 17.025126f, 6.2319803f),
            point(1.0f, 0.0f, 0.0f),
            point(0.0f, 0.7071068f, -0.7071068f));

    private static final float MODEL_SCALE = 1.0f / 16.0f;
    private static final float MODEL_Y_OFFSET = 2.0f;

    private final String id;
    private final int atlasX;
    private final int atlasY;
    private final int width;
    private final int height;
    private final Vector3f origin;
    private final Vector3f u;
    private final Vector3f v;
    private final Vector3f normal;
    private final float minimumHitPlaneTolerance;
    private final float hitEdgeMargin;

    ELControllerSurface(String id, int atlasX, int atlasY, int width, int height,
                        Vector3f modelOrigin, Vector3f modelU, Vector3f modelV) {
        this(id, atlasX, atlasY, width, height, modelOrigin, modelU, modelV, 0.0f, 0.5f);
    }

    ELControllerSurface(String id, int atlasX, int atlasY, int width, int height,
                        Vector3f modelOrigin, Vector3f modelU, Vector3f modelV,
                        float minimumHitPlaneTolerance, float hitEdgeMargin) {
        this.id = id;
        this.atlasX = atlasX;
        this.atlasY = atlasY;
        this.width = width;
        this.height = height;
        this.minimumHitPlaneTolerance = minimumHitPlaneTolerance;
        this.hitEdgeMargin = hitEdgeMargin;
        // DashPanels module coordinates use a right-handed local frame:
        // X follows U, Y points out of the face, and Z follows V. The
        // Blockbench edge supplied as V points the opposite way for that
        // frame, so move the origin to the far edge and reverse V.
        this.origin = new Vector3f(modelOrigin)
                .add(0.0f, -MODEL_Y_OFFSET, 0.0f)
                .fma(height, modelV)
                .mul(MODEL_SCALE);
        this.u = new Vector3f(modelU).normalize();
        this.v = new Vector3f(modelV).normalize().negate();
        // u x normal = v gives the basis determinant +1, avoiding a
        // reflection that breaks baked geometry and face culling.
        this.normal = new Vector3f(this.v).cross(this.u).normalize();
    }

    private static Vector3f point(float x, float y, float z) {
        return new Vector3f(x, y, z);
    }

    public String id() {
        return this.id;
    }

    public int atlasX() {
        return this.atlasX;
    }

    public int atlasY() {
        return this.atlasY;
    }

    public int width() {
        return this.width;
    }

    public int height() {
        return this.height;
    }

    public Vector3f origin() {
        return new Vector3f(this.origin);
    }

    public Vector3f normal() {
        return new Vector3f(this.normal);
    }

    public boolean containsPoint(Vector3f point, float planeTolerance) {
        Vector3f relative = new Vector3f(point).sub(this.origin);
        float distance = relative.dot(this.normal);
        float localU = relative.dot(this.u) / MODEL_SCALE;
        float localV = relative.dot(this.v) / MODEL_SCALE;
        return Math.abs(distance) <= Math.max(planeTolerance, this.minimumHitPlaneTolerance)
                && localU >= -this.hitEdgeMargin && localU <= this.width + this.hitEdgeMargin
                && localV >= -this.hitEdgeMargin && localV <= this.height + this.hitEdgeMargin;
    }

    public Vector2i positionForPoint(Vector3f point) {
        Vector3f relative = new Vector3f(point).sub(this.origin);
        int localU = Math.round(relative.dot(this.u) / MODEL_SCALE);
        int localV = Math.round(relative.dot(this.v) / MODEL_SCALE);
        return new Vector2i(this.atlasX + localU, this.atlasY + localV);
    }

    public boolean containsModule(Module module) {
        FlatAABB bounds = module.getShape()
                .move(module.getPos().x, module.getPos().y)
                .getBounds();
        return bounds.minX >= this.atlasX
                && bounds.minY >= this.atlasY
                && bounds.maxX <= this.atlasX + this.width
                && bounds.maxY <= this.atlasY + this.height;
    }

    /** Applies the model-space plane basis; local module X/Y/Z map to U/normal/V. */
    public void apply(PoseStack stack, Module module) {
        stack.mulPose(moduleMatrix(module));
    }

    /** Common-side geometry for cable endpoints; does not load client rendering classes. */
    public Matrix4f moduleMatrix(Module module) {
        float localU = (module.getPos().x - this.atlasX) * MODEL_SCALE;
        float localV = (module.getPos().y - this.atlasY) * MODEL_SCALE;
        Vector3f translation = new Vector3f(this.origin)
                .fma(localU, this.u)
                .fma(localV, this.v);
        return new Matrix4f()
                .m00(this.u.x).m01(this.u.y).m02(this.u.z).m03(0.0f)
                .m10(this.normal.x).m11(this.normal.y).m12(this.normal.z).m13(0.0f)
                .m20(this.v.x).m21(this.v.y).m22(this.v.z).m23(0.0f)
                .m30(translation.x)
                .m31(translation.y)
                .m32(translation.z)
                .m33(1.0f);
    }

    public static ELControllerSurface byId(String id) {
        String normalized = id.toLowerCase(Locale.ROOT);
        for (ELControllerSurface surface : values()) {
            if (surface.id.equals(normalized)) {
                return surface;
            }
        }
        return null;
    }

    public static ELControllerSurface forModule(Module module) {
        for (ELControllerSurface surface : values()) {
            if (surface.containsModule(module)) {
                return surface;
            }
        }
        return null;
    }
}
