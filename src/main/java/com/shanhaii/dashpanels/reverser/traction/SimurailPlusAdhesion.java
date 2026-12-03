package com.shanhaii.dashpanels.reverser.traction;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.lang.reflect.*;
import java.util.Arrays;

/** Calls Plus's native peak/sliding limiter, spin/lock and telemetry before submitting our forces. */
public final class SimurailPlusAdhesion {
    private record Bridge(Method begin,Method capture,Method limit,Method resistance,Field step,ModConfigSpec.BooleanValue enabled){}
    private static volatile Bridge bridge;
    private static boolean attempted;
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SimurailPlusAdhesion.class);
    private SimurailPlusAdhesion(){}
    public static boolean enable(){
        if(!attempted){attempted=true;
            if(ModList.get().isLoaded("simurail_brake_weakener"))try{
                Class<?> c=PhysicsBogeyAxle.class;
                var step=c.getDeclaredField("simurail$adhesionTimeStep");step.setAccessible(true);
                var config=Class.forName("com.crystaelix.simurail.addon.SimurailBrakeWeakenerConfig");
                bridge=new Bridge(method(c,"simurail$beginAdhesionStep",ServerSubLevel.class,double.class,CallbackInfo.class),
                    method(c,"simurail$captureTractionRequest",Vector3dc.class),method(c,"simurail$limitBrakeAndTraction",Vector3dc.class),
                    method(c,"simurail$addRunningResistance",Vector3d.class),step,(ModConfigSpec.BooleanValue)config.getField("ADDON_ADHESION_LIMITER_ENABLED").get(null));
            }catch(ReflectiveOperationException e){LOG.error("SimuRail Plus adhesion bridge unavailable; using vehicle adhesion only",e);}
        }
        var b=bridge;if(b==null)return false;
        // Enable the native option for the running server; retain other Plus options.
        if(!b.enabled.get())b.enabled.set(true);
        return true;
    }
    private static Method method(Class<?> c,String name,Class<?>... args)throws ReflectiveOperationException{
        // Mixin prefixes injection handlers (handler$...$simurail$beginAdhesionStep).
        for(var m:c.getDeclaredMethods())if(m.getName().endsWith(name)&&Arrays.equals(m.getParameterTypes(),args)){m.setAccessible(true);return m;}
        throw new NoSuchMethodException(name);
    }
    public static boolean apply(Object axle,ServerSubLevel body,double dt,double weather,Vector3d traction,Vector3d brake){
        var b=bridge;if(b==null)return false;
        var originalTraction=new Vector3d(traction);var originalBrake=new Vector3d(brake);
        try{
            // Plus uses this step for adhesion impulses and running resistance only.
            // Wet peak/sliding limits use 80%; restore the remaining resistance afterward.
            b.begin.invoke(axle,body,dt*weather,new CallbackInfo("updateTrackForces",false));
            b.capture.invoke(axle,traction);b.limit.invoke(axle,brake);
            if(weather<1){b.step.setDouble(axle,dt*(1-weather));b.resistance.invoke(axle,traction);}
            b.step.setDouble(axle,dt);
            if(!traction.isFinite()||!brake.isFinite())throw new IllegalStateException("Nonfinite Plus impulse");
            return true;
        }catch(ReflectiveOperationException|RuntimeException e){
            traction.set(originalTraction);brake.set(originalBrake);bridge=null;
            LOG.error("SimuRail Plus adhesion bridge failed; retaining vehicle adhesion",e);return false;
        }
    }
}
