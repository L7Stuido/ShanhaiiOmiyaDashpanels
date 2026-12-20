package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrowdFrame;
import com.shanhaii.omiyadashpanels.crew.CrowdDelta;
import com.shanhaii.omiyadashpanels.crew.CrowdPlan;
import com.shanhaii.omiyadashpanels.crew.LocalTraffic;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

final class CrowdRenderer {
    private static final double MAX_STEP_SQUARED = 9;
    record Motion(CrowdFrame.Person from, CrowdFrame.Person to, double phase) {
        static Motion advance(Motion previous, CrowdFrame.Person person) {
            if (previous == null) return new Motion(person, person, 0);
            var last = previous.to();
            // A doorway crosses coordinate systems. Compare it in render space below.
            if (!last.anchor().equals(person.anchor())) return new Motion(last, person, previous.phase());
            double distance = last.offset().distanceToSqr(person.offset());
            if (distance >= MAX_STEP_SQUARED) return new Motion(person, person, 0);
            return new Motion(last, person, previous.phase() + Math.sqrt(distance) * 5);
        }
    }

    private static Map<LocalCrowd.Track, Motion> motions = Map.of();
    private static CrowdFrame frame;
    private static ClientLevel level;
    private static final ArrayDeque<CrowdFrame> buffer=new ArrayDeque<>();
    private static CrowdPlayback clock=new CrowdPlayback();
    private static long fromTick;

    private static LocalTraffic traffic = new LocalTraffic();
    private static CrowdDelta.Receiver receiver = new CrowdDelta.Receiver();
    private static double density;
    private static int limit;

    static void delta(CrowdDelta delta) {
        var current = Minecraft.getInstance().level;
        if (current == null) return;
        if (current != level) clear();
        level = current;
        var plan = receiver.apply(delta);
        if (plan != null) plan(plan);
    }

    static void plan(CrowdPlan plan) {
        var current = Minecraft.getInstance().level;
        if (current == null) return;
        double configured = PassengerConfig.ENABLED.get() ? PassengerConfig.DENSITY.get() : 0;
        int maximum = PassengerConfig.MAX_PER_GROUP.get();
        if (level != current || density != configured || limit != maximum) {
            // A density change reseeds the simulation from the restored plan. Keep the wire baseline.
            if (current != level) receiver = new CrowdDelta.Receiver();
            traffic = new LocalTraffic();
            resetPlayback();
            level = current;
            density = configured;
            limit = maximum;
        }
        if (clock.stale(Util.getNanos()/1e6)) resetPlayback();
        var next = traffic.simulate(current,plan,density,limit);
        if (next != null) accept(next);
    }

    static void clear() {
        receiver = new CrowdDelta.Receiver();
        traffic = new LocalTraffic();
        resetPlayback();
        level = null;
    }

    private static void resetPlayback() {
        motions = Map.of();
        buffer.clear();
        clock=new CrowdPlayback();
        frame = null;
        LocalCrowd.clear();
    }

    static void accept(CrowdFrame next) {
        var current = Minecraft.getInstance().level;
        if (current==null) return;
        double now=Util.getNanos()/1e6;
        if (current!=level || clock.stale(now)) clear();
        var latest=buffer.isEmpty() ? frame : buffer.getLast();
        if (latest!=null && next.tick()<=latest.tick()) return;
        if (latest!=null && next.tick()-latest.tick()>40) resetPlayback();
        level=current;
        clock.receive(next.tick(),now);
        if (frame==null) present(next);
        else {
            if (buffer.size()>=8) buffer.removeFirst();
            buffer.addLast(next);
        }
    }

    private static void present(CrowdFrame next) {
        fromTick=frame==null ? next.tick() : frame.tick();
        var updated = new LinkedHashMap<LocalCrowd.Track, Motion>();
        LocalCrowd.expand(next, (track, person) ->
                updated.put(track, Motion.advance(motions.get(track), person)));
        motions = updated;
        frame = next;
    }

    static void draw(RenderLevelStageEvent event) {
        if (frame==null) return;
        var mc=Minecraft.getInstance();
        double now=Util.getNanos()/1e6;
        if (mc.level!=level) { clear(); return; }
        if (!mc.isPaused() && clock.stale(now)) { resetPlayback(); return; }
        double tick=clock.sample(now);
        while (!buffer.isEmpty() && tick>=frame.tick()) present(buffer.removeFirst());
        if (motions.isEmpty()) return;
        float blend=frame.tick()==fromTick ? 1 : (float)Math.clamp((tick-fromTick)/(frame.tick()-fromTick),0,1);
        var transforms = new HashMap<BlockPos,Matrix4f>();
        for (var motion : motions.values()) {
            var p = motion.to();
            Matrix4f origin = transforms.computeIfAbsent(p.anchor(),anchor -> {
                if (p.riding() && !(SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ClientSubLevel)) return null;
                return new Matrix4f(event.getPoseStack().last().pose()).mul(CrewWorld.relativePose(event,anchor,0));
            });
            if (origin==null) continue;
            var last = motion.from();
            if (!last.anchor().equals(p.anchor())) {
                var old=transforms.computeIfAbsent(last.anchor(),anchor ->
                        new Matrix4f(event.getPoseStack().last().pose()).mul(CrewWorld.relativePose(event,anchor,0)));
                var relative=new Matrix4f(origin).invert().mul(old);
                var from=relative.transformPosition(last.offset().toVector3f());
                var point=new Vec3(from.x,from.y,from.z);
                if (point.distanceToSqr(p.offset())<MAX_STEP_SQUARED) {
                    last=new CrowdFrame.Person(last.id(),p.anchor(),point,last.yaw()+(float)Math.atan2(relative.m20(),relative.m22()),last.sit(),p.riding(),last.settled(),last.action());
                } else last=p;
            }
            Vec3 point = last.offset().lerp(p.offset(),blend);
            var pose = new Matrix4f(origin).translate((float)point.x,(float)point.y,(float)point.z);
            float range = pose.m30()*pose.m30()+pose.m31()*pose.m31()+pose.m32()*pose.m32();
            if (range>96*96) continue;
            float yaw = last.yaw()+blend*(float)Math.IEEEremainder(p.yaw()-last.yaw(),2*Math.PI);
            float sit = Mth.lerp(blend,last.sit(),p.sit());
            float idle = last.settled()==p.settled() ? (p.settled() ? 1 : 0)
                    : PassengerIdle.ease(p.settled() ? blend : 1-blend);
            boolean seated = (p.settled() ? p : last).sit() == 1;
            if (seated && idle>0) yaw += PassengerIdle.seatYaw(p.id()) * idle;
            pose.rotateY(yaw);
            double distance = last.offset().distanceTo(p.offset());
            double phase = motion.phase() - (1-blend)*distance*5;
            float swing = distance<.01 ? 0 : (float)Math.sin(phase)*(1-sit);
            if (p.action()==CrowdFrame.Person.STAFF || p.action()==CrowdFrame.Person.WARN) {
                var style = com.shanhaii.omiyadashpanels.crew.Uniforms.Style.JAPAN;
                var jacket = UniformMesh.layer(style,false);
                float signal = Mth.lerp(blend,last.action()==CrowdFrame.Person.WARN ? 1f : 0f,
                        p.action()==CrowdFrame.Person.WARN ? 1f : 0f);
                float wave = signal*(1+.24f*(float)Math.sin(tick*.31));
                CrewPreview.guard(pose,CrewActors.ACTORS.getBuffer(jacket),style,1,wave,0,swing*(1-signal),CrewIdle.STILL);
                CrewActors.ACTORS.endBatch(jacket);
                continue;
            }
            if (range>=32*32) {
                PassengerSkin.distant(pose,p.id(),sit);
                continue;
            }
            boolean filming = (p.settled() ? p : last).action()==CrowdFrame.Person.FILM;
            PassengerSkin.draw(pose,p.id(),swing,sit,seated,tick,idle,!p.riding(),filming);
        }
        PassengerSkin.flush();
    }
}
