package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.logging.LogUtils;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Reuse the workshop's camera-relative, per-body light table and its terrain receiver. */
public final class HeadlampProjection {
    private HeadlampProjection() {}

    private record Bridge(Field anchored,Field ground,Method bodyId,Method project) {
        static Bridge resolve() {
            try {
                String name="jp.omiyalab.trainlighting.LocalLights";
                var lights=Class.forName(name);
                var transform=Class.forName(name+"$Transform");
                var anchored=lights.getDeclaredField("anchored");
                var ground=Class.forName(name+"$PackCoordinates").getDeclaredField("ground");
                var owner=transform.getDeclaredMethod("bodyId");
                var project=lights.getDeclaredMethod("projectGround",transform,Vec3.class,float.class,
                        int.class,float.class,float.class,Vec3.class,float.class);
                if(anchored.trySetAccessible() && ground.trySetAccessible() && owner.trySetAccessible()
                        && project.trySetAccessible()) return new Bridge(anchored,ground,owner,project);
            } catch(ReflectiveOperationException | LinkageError ignored) {
                // Workshop versions predating terrain projections still draw their regular lamps.
            }
            return null;
        }
    }
    private static Bridge bridge=Bridge.resolve();

    public static boolean project(Object transform,Vec3 point,float partial,int rgb,float power,float radius,Vec3 axis) {
        if (bridge==null || axis==null || Math.abs(axis.y)>=.6 || axis.lengthSqr()<.99 || power<=.001f) return false;
        try {
            if (!bridge.anchored.getBoolean(null) || !bridge.ground.getBoolean(null)
                    || bridge.bodyId.invoke(transform)==null) return false;
            bridge.project.invoke(null,transform,point,partial,rgb,power,Math.min(48f,2.25f*radius),axis,-5f);
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            bridge=null;
            LogUtils.getLogger().warn("Workshop headlight projection unavailable",error);
            return false;
        }
    }
}
