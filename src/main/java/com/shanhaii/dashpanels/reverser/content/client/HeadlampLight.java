package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.RoundLightModule;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.lang.reflect.Method;

/** Client light-engine sources for headlamps without a shader pack. No world blocks are placed. */
@EventBusSubscriber(modid="reverser_addon",value=Dist.CLIENT)
public final class HeadlampLight {
    private HeadlampLight() {}
    private record Frame(Object engine,Long2IntOpenHashMap sources) {}
    private static volatile Frame frame;
    private static final Method SHADERS = optional("net.irisshaders.iris.api.v0.IrisApi","isShaderPackInUse");
    private static final Method POWER = optional("jp.omiyalab.trainlighting.RoundLampSettings","omiyaLightBrightness");
    private static final Method ANGLE = optional("jp.omiyalab.trainlighting.RoundLampSettings","omiyaBeamAngle");

    private static Method optional(String type,String name) {
        try { return Class.forName(type,false,HeadlampLight.class.getClassLoader()).getMethod(name); }
        catch (ReflectiveOperationException | LinkageError absent) { return null; }
    }
    private static boolean shaders() {
        if (SHADERS==null) return false;
        try {
            var api=SHADERS.getDeclaringClass().getMethod("getInstance").invoke(null);
            return (boolean)SHADERS.invoke(api);
        } catch (ReflectiveOperationException | LinkageError unavailable) { return false; }
    }
    private static double option(Method getter,RoundLightModule lamp,double fallback) {
        if (getter==null || !getter.getDeclaringClass().isInstance(lamp)) return fallback;
        try {return (double)getter.invoke(lamp);}
        catch (ReflectiveOperationException exception) {return fallback;}
    }

    public static int emission(Object engine,long pos,int original) {
        var current=frame;
        return current==null || current.engine!=engine ? original : Math.max(original,current.sources.get(pos));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var level=mc.level;
        if (level==null) {frame=null;return;}
        var engine=level.getLightEngine();
        Object block=engine.getLayerListener(LightLayer.BLOCK);
        var previous=frame;
        if (previous!=null && previous.engine!=block) frame=previous=null;
        boolean enabled=!shaders();
        if (!enabled && previous==null) return;
        var next=new Long2IntOpenHashMap();
        if (enabled) {
            var camera=mc.gameRenderer.getMainCamera().getPosition();
            for (var panel:CouplingPanels.loaded(level)) for (var entry:panel.getModules()) {
                if (entry.getValue() instanceof RoundLightModule lamp && lamp.powered()
                        && !lamp.getName().startsWith("客室预烘灯")
                        && RoundLightModule.flashOn(level.getGameTime(),lamp.flashHz()))
                    collect(level,camera,lamp,next);
            }
        }
        if (previous==null && next.isEmpty()) return;
        if (previous!=null && previous.sources.equals(next)) return;
        frame=next.isEmpty()?null:new Frame(block,next);
        if (previous!=null) for (long pos:previous.sources.keySet())
            if (!next.containsKey(pos)) engine.checkBlock(BlockPos.of(pos));
        for (long pos:next.keySet())
            if (previous==null || previous.sources.get(pos)!=next.get(pos)) engine.checkBlock(BlockPos.of(pos));
    }

    private static void collect(ClientLevel level,Vec3 camera,RoundLightModule lamp,Long2IntOpenHashMap next) {
        var body=CouplingPanels.body(lamp);
        if(body==null || body.isRemoved())return;
        var pose=PanelGeometry.model(lamp);
        var center=new Vec3(1.25/16,.28/16,.75/16);
        var point=PanelGeometry.point(pose,center);
        var normal=PanelGeometry.point(pose,center.add(0,1,0)).subtract(point).normalize();
        if(Math.abs(normal.y)>=.6 || normal.lengthSqr()<.99)return;
        var world=body.logicalPose();
        var origin=world.transformPosition(point.add(Vec3.atLowerCornerOf(lamp.getParentPos())));
        if(camera.distanceToSqr(origin)>80*80)return;
        if(option(ANGLE,lamp,110)<=0)return;
        var direction=world.transformPosition(point.add(normal).add(Vec3.atLowerCornerOf(lamp.getParentPos())))
                .subtract(origin).normalize();
        double size=lamp.rectangular()?Math.sqrt(lamp.lengthMeters()*lamp.widthMeters())/(2.9/16):lamp.diameter();
        double output=Math.sqrt(size)*option(POWER,lamp,1);
        int reach=(int)Math.clamp(Math.round(12*output),1,20);
        int peak=(int)Math.clamp(Math.round(15*output),1,15);
        for(int step=1;step<=2*reach;step++){
            double distance=step*.5;
            var pos=BlockPos.containing(origin.add(direction.scale(distance)));
            if(!level.hasChunkAt(pos) || level.getBlockState(pos).isSolidRender(level,pos))break;
            if(step!=1 && step%6!=0)continue;
            int value=peak-(int)(distance*.55);
            if(value<=0)break;
            long key=pos.asLong();
            next.put(key,Math.max(next.get(key),value));
        }
    }
}
