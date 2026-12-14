package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrowdFrame;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

final class CrowdRenderer {
    private static final Map<Integer,CrowdFrame.Person> previous = new HashMap<>();
    private static final Map<Integer,Double> phases = new HashMap<>();
    private static CrowdFrame frame;
    private static ClientLevel level;
    private static long received;

    static void clear() {
        previous.clear();
        phases.clear();
        frame = null;
        level = null;
    }

    static void accept(CrowdFrame next) {
        var current = Minecraft.getInstance().level;
        if (current==null) return;
        previous.clear();
        if (level==current && frame!=null && next.tick()-frame.tick()<=8) {
            for (var p : frame.people()) previous.put(p.id(),p);
        }
        phases.keySet().retainAll(previous.keySet());
        for (var p : next.people()) {
            var last = previous.get(p.id());
            if (last==null || !last.anchor().equals(p.anchor())) continue;
            double distance = last.offset().distanceTo(p.offset());
            if (distance>0) phases.merge(p.id(),distance*5,Double::sum);
        }
        frame = next;
        received = current.getGameTime();
        level = current;
    }

    static void draw(RenderLevelStageEvent event) {
        if (frame==null) return;
        if (Minecraft.getInstance().level!=level || level.getGameTime()-received>20) { clear(); return; }
        if (frame.people().isEmpty()) return;
        float dt = level.getGameTime()-received+event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float blend = Math.clamp(dt/4,0,1);
        var transforms = new HashMap<BlockPos,Matrix4f>();
        for (var p : frame.people()) {
            Matrix4f origin = transforms.computeIfAbsent(p.anchor(),anchor -> {
                if (p.riding() && !(SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ClientSubLevel)) return null;
                return new Matrix4f(event.getPoseStack().last().pose()).mul(CrewWorld.relativePose(event,anchor,0));
            });
            if (origin==null) continue;
            var last = previous.get(p.id());
            if (last==null || !last.anchor().equals(p.anchor())) last = p;
            Vec3 point = last.offset().lerp(p.offset(),blend);
            var pose = new Matrix4f(origin).translate((float)point.x,(float)point.y,(float)point.z);
            float range = pose.m30()*pose.m30()+pose.m31()*pose.m31()+pose.m32()*pose.m32();
            if (range>96*96) continue;
            float yaw = last.yaw()+blend*(float)Math.IEEEremainder(p.yaw()-last.yaw(),2*Math.PI);
            float sit = Mth.lerp(blend,last.sit(),p.sit());
            pose.rotateY(yaw);
            if (range>=32*32) {
                PassengerSkin.distant(pose,p.id(),sit);
                continue;
            }
            double distance = last.offset().distanceTo(p.offset());
            double phase = phases.getOrDefault(p.id(),0d) - (1-blend)*distance*5;
            float swing = distance<.01 ? 0 : (float)Math.sin(phase)*(1-sit);
            PassengerSkin.draw(pose,p.id(),swing,sit);
        }
        PassengerSkin.flush();
    }
}
