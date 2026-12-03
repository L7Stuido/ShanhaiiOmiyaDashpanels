package com.shanhaii.dashpanels.reverser.compat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;

/** Server-side Astra contact API. Neither SimuRail nor its add-on is required to load DashPanels. */
public final class ElectricCouplerCompat {
    private ElectricCouplerCompat() {}

    private record Api(Method addToGraph, Method connected, Method equipment, Method electric,
                       Method tongueOpen, Method openTongue) {}
    private static final Api API = findApi();

    private static Api findApi() {
        if (!ModList.get().isLoaded("simurail_brake_weakener")) return null;
        String pkg = "com.crystaelix.simurail.addon.";
        try {
            Class<?> links = Class.forName(pkg + "ElectricCouplerLinks");
            Class<?> coupler = Class.forName("com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity");
            Method equipment = Class.forName(pkg + "AutomaticCouplerOffset").getMethod("simurail$equipment");
            Class<?> latch = Class.forName(pkg + "KnuckleLatch");
            return new Api(links.getMethod("addToGraph", ServerLevel.class, Map.class),
                    links.getMethod("connected", coupler, coupler), equipment, equipment.getReturnType().getMethod("electric"),
                    latch.getMethod("simurail$tongueOpen"), latch.getMethod("simurail$tongueOpen", boolean.class));
        } catch (ClassNotFoundException olderRelease) {
            return null;
        } catch (NoSuchMethodException | LinkageError incompatible) {
            com.mojang.logging.LogUtils.getLogger().warn("SimuRail Plus electric coupler API unavailable", incompatible);
            return null;
        }
    }

    private static Object call(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("SimuRail Plus 电联钩接口调用失败：" + method.getName(), failure);
        }
    }

    public static void addToGraph(ServerLevel level, Map<String, Set<String>> graph) {
        if (API != null) call(API.addToGraph, null, level, graph);
    }

    public static boolean equipped(BlockEntity end) {
        return API != null && (boolean) call(API.electric, call(API.equipment, end));
    }

    public static boolean connected(BlockEntity a, BlockEntity b) {
        return API != null && (boolean) call(API.connected, null, a, b);
    }

    public static void openTongue(BlockEntity end) {
        if (API == null || (boolean) call(API.tongueOpen, end)) return;
        call(API.openTongue, end, true);
        end.setChanged();
        end.getLevel().sendBlockUpdated(end.getBlockPos(), end.getBlockState(), end.getBlockState(), 2);
    }
}
