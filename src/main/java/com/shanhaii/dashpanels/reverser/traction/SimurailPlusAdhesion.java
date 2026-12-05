package com.shanhaii.dashpanels.reverser.traction;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.neoforged.fml.ModList;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.lang.reflect.*;
import java.util.Arrays;

/** Calls Plus's native peak/sliding limiter, spin/lock and telemetry before submitting our forces. */
public final class SimurailPlusAdhesion {
    private record Bridge(Method begin,Method capture,Method limit){}
    private static volatile Bridge bridge;
    private static boolean attempted;
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SimurailPlusAdhesion.class);
    private SimurailPlusAdhesion(){}
    public static boolean enable(){
        if(!attempted){attempted=true;
            if(ModList.get().isLoaded("simurail_brake_weakener"))try{
                Class<?> c=PhysicsBogeyAxle.class;
                bridge=new Bridge(method(c,"simurail$beginAdhesionStep",ServerSubLevel.class,double.class,CallbackInfo.class),
                    method(c,"simurail$captureTractionRequest",Vector3dc.class),method(c,"simurail$limitBrakeAndTraction",Vector3dc.class));
            }catch(ReflectiveOperationException e){LOG.error("SimuRail Plus adhesion bridge unavailable; using vehicle adhesion only",e);}
        }
        return bridge != null;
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
            ((WeatherLimit)axle).traction$weatherLimit(weather);
            b.begin.invoke(axle,body,dt,new CallbackInfo("updateTrackForces",false));
            b.capture.invoke(axle,traction);
            b.limit.invoke(axle,brake);
            if(!traction.isFinite()||!brake.isFinite())throw new IllegalStateException("Nonfinite Plus impulse");
            return true;
        }catch(ReflectiveOperationException|RuntimeException e){
            traction.set(originalTraction);brake.set(originalBrake);bridge=null;
            LOG.error("SimuRail Plus adhesion bridge failed; retaining vehicle adhesion",e);return false;
        } finally {
            ((WeatherLimit)axle).traction$weatherLimit(1);
        }
    }

    public interface WeatherLimit { void traction$weatherLimit(double factor); }
}
