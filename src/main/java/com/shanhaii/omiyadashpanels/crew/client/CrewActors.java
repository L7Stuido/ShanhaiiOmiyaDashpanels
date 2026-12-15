package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrewFrame;
import com.shanhaii.omiyadashpanels.crew.CabinDuty;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.ElectricControllerModule;
import com.shanhaii.dashpanels.reverser.content.MultiValveModule;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Passive actors in the model's coordinate frame. A snapshot never issues vehicle commands. */
public final class CrewActors {
    private record Sample(ClientLevel level, long received, CrewFrame frame, CrewFrame.Placed layout) {}
    private static final Map<UUID, Sample> samples = new HashMap<>();
    private static final float PI = (float)Math.PI;

    public static void register() {
        com.shanhaii.omiyadashpanels.crew.CrowdFrame.receive = CrowdRenderer::accept;
        com.shanhaii.omiyadashpanels.crew.CabinPlan.Snapshot.receive = packet -> {
            if (Minecraft.getInstance().screen instanceof CrewScreen screen) screen.receiveCabin(packet);
        };
        com.shanhaii.omiyadashpanels.crew.TrafficSchedule.Reply.receive = packet -> {
            if (Minecraft.getInstance().screen instanceof TrafficScreen screen) screen.receive(packet);
        };
        CrewFrame.receive = frame -> {
            var level = Minecraft.getInstance().level;
            if (level != null) samples.put(frame.body(), new Sample(level, level.getGameTime(), frame, null));
        };
        CrewFrame.Placed.receive = packet -> {
            var level = Minecraft.getInstance().level;
            var frame = packet.motion();
            if (level!=null) samples.put(packet.train(),new Sample(level,level.getGameTime(),frame,packet));
        };
        NeoForge.EVENT_BUS.addListener(CrewActors::render);
        NeoForge.EVENT_BUS.addListener(CrewActors::logout);
    }

    private static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        samples.clear();
        PassengerSkin.clear();
        CrowdRenderer.clear();
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        CrowdRenderer.draw(event);
        if (samples.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        long now = level.getGameTime();
        samples.values().removeIf(s -> s.level() != level || now - s.received() > 12);
        for (var sample : samples.values()) {
            var frame = sample.frame();
            var layout = sample.layout;
            var rearId = layout==null ? frame.body() : layout.rearBody();
            var rearFacing = layout==null ? frame.facing()+2 : layout.rearFacing();
            boolean visibleHead = loaded(level,frame.anchor(),frame.body());
            boolean visibleTail = loaded(level,frame.tail(),rearId);
            if (!visibleHead && !visibleTail) continue;
            Matrix4f base = visibleHead ? transform(event,frame.anchor(),frame.facing()) : null;
            Matrix4f rear = visibleTail ? transform(event,frame.tail(),rearFacing) : null;
            double tick = frame.tick() + now - sample.received() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
            renderCar(base,rear,frame,layout,tick);
        }
    }

    private static boolean loaded(ClientLevel level, BlockPos anchor, UUID id) {
        return SableCompanion.INSTANCE.getContaining(level,anchor) instanceof ClientSubLevel body
                && body.getUniqueId().equals(id);
    }

    private static Matrix4f transform(RenderLevelStageEvent event, BlockPos anchor, int facing) {
        return new Matrix4f(event.getPoseStack().last().pose())
                .mul(CrewWorld.relativePose(event,anchor,1.54))
                .translate(.5f,0,.5f).rotateY(-facing*PI/2);
    }

    // The old renderer's origin is .54 above the parent top. Undo its yaw for storage-local marks.
    private static Vector3f point(CabinDuty cab, CabinDuty.Mark mark) {
        return new Vector3f(mark.x()/16f,mark.y()/16f-.54f,mark.z()/16f)
                .rotateY(cab.facing().get2DDataValue()*PI/2);
    }

    private static float ramp(double t, double duration) {
        float f = (float)Math.clamp(t/duration,0,1);
        return f*f*(3-2*f);
    }

    private static float pulse(double t, long start, int length) {
        if (start == 0) return 0;
        return ramp(t-start,6)*ramp(start+length-t,6);
    }

    private static BlockPos desk(CrewFrame frame, boolean throttle) {
        var forward = Direction.from2DDataValue(frame.facing());
        var panel = frame.anchor().relative(forward,11).above(3);
        return throttle ? panel.relative(forward.getCounterClockWise()) : panel;
    }

    private static float angle(CrewFrame frame, boolean throttle) {
        return throttle ? -270*Math.clamp(frame.power(),0,1) : 22.5f-112.5f*frame.brake();
    }

    /** The automatic desk animation changes neither the module notch nor its output. */
    public static float handle(BlockPos panel, boolean throttle, float manual) {
        for (var sample : samples.values()) {
            var frame = sample.frame();
            if (sample.layout()!=null && sample.layout().driver()!=null) continue;
            if ((frame.occupied() & 2) == 0 && desk(frame,throttle).equals(panel)) return angle(frame,throttle);
        }
        return manual;
    }

    // Reuse the panel renderer's transform, including the module adjustment from the wrench.
    private static Vector3f grip(CrewFrame frame, boolean throttle) {
        var pos = desk(frame,throttle);
        if (!(Minecraft.getInstance().level.getBlockEntity(pos) instanceof AbstractPanelBlockEntity panel)) return null;
        for (var module : panel.getModules().values()) {
            if (throttle ? !(module instanceof ElectricControllerModule) : !(module instanceof MultiValveModule)) continue;
            var offset = pos.subtract(frame.anchor());
            var matrix = new Matrix4f().rotateY(frame.facing()*PI/2)
                    .translate(offset.getX()-.5f,offset.getY()-1.54f,offset.getZ()-.5f)
                    .mul(PanelGeometry.model(module)).translate(1.5f/16,0,1.5f/16)
                    .rotateY(PI+(float)Math.toRadians(angle(frame,throttle)));
            var point = throttle ? new Vector3f(0,1.6f,2) : new Vector3f(3.8f,2.3f,0);
            return matrix.transformPosition(point.div(16));
        }
        return null;
    }

    private static void renderCar(Matrix4f base, Matrix4f rear, CrewFrame frame, CrewFrame.Placed layout, double tick) {
        var source = Minecraft.getInstance().renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        var frontCab = layout==null ? null : layout.driver();
        var rearCab = layout==null ? null : layout.guard();
        boolean driver = base!=null && (frame.occupied() & 2) == 0;
        boolean conductor = rear!=null && (layout!=null || !frame.anchor().equals(frame.tail())) && (frame.occupied() & 4) == 0;
        if (driver && frontCab==null) CrewPreview.seat(CrewPreview.drivingSeat(base),source.getBuffer(layer));
        if (conductor && rearCab==null) CrewPreview.seat(new Matrix4f(rear).translate(.88f,1.38f,10.18f).scale(.88f),source.getBuffer(layer));
        source.endBatch(layer);
        var outfit = frame.uniforms();
        if (driver) {
            var jacket = UniformMesh.layer(outfit.driver(),true);
            var origin = frontCab==null ? CrewPreview.tnSeat() : seat(frontCab);
            CrewPreview.driver(base,source.getBuffer(jacket),outfit.driver(),origin,
                    frontCab==null ? grip(frame,true) : null,frontCab==null ? grip(frame,false) : null,
                    pulse(tick,frame.point(),28));
            source.endBatch(jacket);
        }
        int side = frame.side() == 0 ? 1 : frame.side();
        if (conductor) {
            double elapsed = frame.rise() == 0 ? 0 : tick-frame.rise();
            double away = frame.depart() == 0 ? 0 : tick-frame.depart();
            float standing = ramp(elapsed,12)*(1-ramp(away-84,12));
            float walk = ramp(elapsed-12,54)*(1-ramp(away-30,54));
            float stride = (float)Math.sin(19*walk)*4*walk*(1-walk);
            float lean = frame.close()==0 ? 0 : ramp(tick-frame.close()-16,12)*(1-ramp(away-16,13));
            float press = Math.max(pulse(tick,frame.open(),17),pulse(tick,frame.close(),15));
            Matrix4f guard = rearCab==null ? tnGuard(rear,walk,side,lean) : guard(rear,rearCab,walk,side,lean);
            var jacket = UniformMesh.layer(outfit.conductor(),false);
            CrewPreview.guard(guard,source.getBuffer(jacket),outfit.conductor(),standing,press,side*lean,stride);
            source.endBatch(jacket);
        }
        if (base!=null && frame.board()!=0 && (frame.occupied() & 1)==0) passenger(base,frame,side,tick);
    }

    private static Vector3f seat(CabinDuty cab) {
        return point(cab,cab.seat()).sub(0,8.7f*.05859375f*.88f,0);
    }

    private static Matrix4f guard(Matrix4f rear, CabinDuty cab, float walk, int side, float lean) {
        float leave = ramp(walk,.52);
        float cross = ramp(walk-.52,.48);
        var duty = point(cab,cab.duty());
        var window = point(cab,cab.rearWindow(side));
        var at = seat(cab).lerp(duty,leave).lerp(window,cross);
        float yaw = -side*PI*cross*(.5f+.5f*lean);
        return new Matrix4f(rear).translate(at).rotateY(yaw).scale(.88f+.08f*leave);
    }

    private static Matrix4f tnGuard(Matrix4f rear, float walk, int side, float lean) {
        float descend = ramp(walk-.22,.4);
        float across = ramp(walk-.58,.42);
        float x = .88f*(1-ramp(walk,.24))-side*(1.07f+.19f*lean)*across;
        return new Matrix4f(rear).translate(x,1.38f*(1-descend),10.18f+.19f*ramp(walk,.22)-.70f*descend)
                .rotateY(-PI*.5f*ramp(walk,.19f)*(1-across) -side*PI*across*(.47f+.53f*lean)).scale(.88f+.08f*descend);
    }

    private static void passenger(Matrix4f base, CrewFrame frame, int side, double tick) {
        boolean leaving = frame.alight()!=0;
        double pace = com.shanhaii.omiyadashpanels.crew.PlatformPlan.pace(frame.passenger());
        double t = leaving ? 114-(tick-frame.alight())*pace : (tick-frame.board())*pace;
        if (t < 0) return;
        float crossing = (float)Math.clamp(t/51,0,1);
        float aisle = (float)Math.clamp((t-45)/50,0,1);
        float row = ramp(t-92,12);
        float sit = ramp(t-104,10);
        float x = side*4.25f*(1-crossing)+.7578125f*row;
        float z = -7.5625f+3.265625f*aisle;
        float yaw = -side*(1-ramp(t-44,8))*PI/2;
        if (leaving) yaw += PI*(1-ramp(t-92,12));
        float swing = (float)Math.sin(t*.37)*(1-sit);
        var position = new Matrix4f(base).translate(x,0,z).rotateY(yaw);
        PassengerSkin.draw(position,frame.passenger(),swing,sit);
    }
}
