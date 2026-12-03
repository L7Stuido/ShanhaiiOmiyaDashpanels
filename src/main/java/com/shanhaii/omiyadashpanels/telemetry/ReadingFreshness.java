package com.shanhaii.omiyadashpanels.telemetry;

import moth.boxxed.panels.api.module.Module;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import java.util.*;

/** Runtime-only receipt times: restored NBT is never proof that a source is currently reporting. */
public final class ReadingFreshness {
    private static final Map<Module,Map<String,Long>> TIMES=new WeakHashMap<>();
    public static void touch(Module module,String channel){var level=level(module);if(level!=null)TIMES.computeIfAbsent(module,m->new HashMap<>()).put(channel,level.getGameTime());}
    public static boolean fresh(Module module,String channel){var level=level(module);Long time=TIMES.getOrDefault(module,Map.of()).get(channel);return level!=null&&time!=null&&level.getGameTime()>=time&&level.getGameTime()-time<=40;}
    public static long age(Module module,String channel){var level=level(module);Long time=TIMES.getOrDefault(module,Map.of()).get(channel);return level==null||time==null?-1:Math.max(0,level.getGameTime()-time);}
    private static net.minecraft.world.level.Level level(Module module){return module==null||module.parentBlockEntity==null?null:CouplingPanels.root(module);}
    public static void clear(){TIMES.clear();}
}
