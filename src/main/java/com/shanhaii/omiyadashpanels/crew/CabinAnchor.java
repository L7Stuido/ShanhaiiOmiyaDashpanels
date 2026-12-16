package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Method;

/** Resolve an editor origin from exact Workshop ownership, never from distance to a train. */
public final class CabinAnchor {
    private static final Method LOOKUP = lookup();

    private CabinAnchor() {}

    private static Method lookup() {
        try {
            var type = Class.forName("jp.omiyalab.trainlighting.assembly.AssemblyClearance");
            try {
                return type.getMethod("parentAt", Level.class, BlockPos.class);
            } catch (NoSuchMethodException legacy) {
                // link.6/7 keep the same cell index on the server only.
                var method = type.getDeclaredMethod("owner", ServerLevel.class, BlockPos.class);
                return method.trySetAccessible() ? method : null;
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            return null;
        }
    }

    public static boolean sameBody(Level level, BlockPos hit, BlockPos root) {
        var body = SableCompanion.INSTANCE.getContaining(level,hit);
        return body != null && body == SableCompanion.INSTANCE.getContaining(level,root);
    }

    public static BlockPos resolve(Level level, BlockPos hit) {
        if (!level.isLoaded(hit)) return hit;
        var block = level.getBlockEntity(hit);
        if (block != null && block.getClass().getName().startsWith("moe.plushie.armourers_workshop.")) {
            try {
                if (block.getClass().getMethod("getParent").invoke(block) instanceof BlockEntity parent
                        && CabinPlan.isWorkshop(parent) && !parent.isRemoved()
                        && SableCompanion.INSTANCE.getContaining(level,hit)
                        == SableCompanion.INSTANCE.getContaining(level,parent.getBlockPos()))
                    return parent.getBlockPos();
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Some Workshop blocks have no model parent.
            }
        }
        if (LOOKUP == null || !LOOKUP.getParameterTypes()[0].isInstance(level)
                || SableCompanion.INSTANCE.getContaining(level,hit) == null) return hit;
        try {
            if (LOOKUP.invoke(null,level,hit) instanceof BlockPos root && sameBody(level,hit,root)
                    && level.isLoaded(root) && CabinPlan.isWorkshop(level.getBlockEntity(root))) return root;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Keep the clicked origin for station tools when the optional bridge is absent.
        }
        return hit;
    }
}
