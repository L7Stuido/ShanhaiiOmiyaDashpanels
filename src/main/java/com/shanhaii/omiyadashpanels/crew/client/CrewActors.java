package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrewFrame;
import com.shanhaii.omiyadashpanels.crew.CabinDuty;
import com.shanhaii.omiyadashpanels.crew.FiremanFrame;
import com.shanhaii.omiyadashpanels.crew.Uniforms;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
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

import static com.shanhaii.omiyadashpanels.crew.client.CrewPlayback.pulse;
import static com.shanhaii.omiyadashpanels.crew.client.CrewPlayback.ramp;

/** Passive actors in the model's coordinate frame. A snapshot never issues vehicle commands. */
public final class CrewActors {
    private record Sample(ClientLevel level, long received, CrewFrame frame, CrewFrame.Placed layout,
                          CrewPlayback playback) {}
    private record Assistant(ClientLevel level, long received, FiremanFrame frame) {}
    private static final Map<UUID, Assistant> firemen = new HashMap<>();
    private static long clientTicks;
    private static double lastRender;
    private static final Map<UUID, Sample> samples = new HashMap<>();
    private static final float PI = (float)Math.PI;

    private static void accept(UUID id, ClientLevel level, CrewFrame frame, CrewFrame.Placed layout) {
        var old = samples.get(id);
        CrewPlayback previous = null;
        if (old!=null && old.level()==level && clientTicks-old.received()<=CrewPlayback.STALE_TICKS) {
            var prior = old.frame();
            if (prior.tick()>frame.tick()) return;
            if (prior.body().equals(frame.body()) && prior.facing()==frame.facing()
                    && prior.anchor().equals(frame.anchor()) && prior.tail().equals(frame.tail())) {
                previous = old.playback();
            }
        }
        // A network task can run between two renders of the very same client tick.
        // Anchor at least as late as the already displayed fractional frame.
        var playback = new CrewPlayback(frame,Math.max(clientTicks,lastRender),previous);
        samples.put(id,new Sample(level,clientTicks,frame,layout,playback));
    }

    public static void register() {
        com.shanhaii.omiyadashpanels.crew.CrowdFrame.receive = CrowdRenderer::accept;
        com.shanhaii.omiyadashpanels.crew.CrowdPlan.receive = CrowdRenderer::plan;
        com.shanhaii.omiyadashpanels.crew.CrowdDelta.receive = CrowdRenderer::delta;
        com.shanhaii.omiyadashpanels.crew.CabinPlan.Snapshot.receive = packet -> {
            if (Minecraft.getInstance().screen instanceof CrewScreen screen) screen.receiveCabin(packet);
        };
        com.shanhaii.omiyadashpanels.crew.PlatformEditor.Reply.receive = packet -> {
            var screen = Minecraft.getInstance().screen;
            if (screen instanceof CrewScreen crew) crew.receivePlatform(packet);
            if (screen instanceof TrafficScreen hours) hours.receivePlatform(packet);
        };
        FiremanFrame.receive = frame -> {
            var level = Minecraft.getInstance().level;
            if (level==null) return;
            var previous = firemen.get(frame.body());
            if (previous!=null && previous.level()==level && previous.frame().tick()>frame.tick()) return;
            if (frame.direction()<0) firemen.remove(frame.body());
            else firemen.put(frame.body(),new Assistant(level,clientTicks,frame));
        };
        CrewFrame.receive = frame -> {
            var level = Minecraft.getInstance().level;
            if (level != null) accept(frame.body(),level,frame,null);
        };
        CrewFrame.Placed.receive = packet -> {
            var level = Minecraft.getInstance().level;
            var frame = packet.motion();
            if (level==null) return;
            var previous=samples.get(packet.train());
            if (previous!=null && previous.level()==level && previous.frame().tick()>frame.tick()) return;
            // A newly elected cab may use a different train UUID. Remove the old
            // pair before drawing either role at a reassigned physical endpoint.
            samples.entrySet().removeIf(entry->{
                if (entry.getKey().equals(packet.train())) return false;
                var old=entry.getValue();
                UUID head=old.frame().body();
                UUID tail=old.layout()==null ? head : old.layout().rearBody();
                return head.equals(frame.body()) || tail.equals(frame.body())
                        || head.equals(packet.rearBody()) || tail.equals(packet.rearBody());
            });
            accept(packet.train(),level,frame,packet);
        };
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
            if (!Minecraft.getInstance().isPaused()) clientTicks++;
            PassengerSkin.tick();
        });
        NeoForge.EVENT_BUS.addListener(CrewActors::render);
        NeoForge.EVENT_BUS.addListener(CrewActors::logout);
    }

    private static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        samples.clear();
        firemen.clear();
        lastRender = 0;
        PassengerSkin.clear();
        CrowdRenderer.clear();
    }

    // Iris can defer the world buffer past the opaque entity pass. Keep
    // actor vertices local and submit them before translucent train windows.
    static final MultiBufferSource.BufferSource ACTORS = MultiBufferSource.immediate(new ByteBufferBuilder(65536));

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        ActorLight.begin(event);
        CrowdRenderer.draw(event);
        if (samples.isEmpty() && firemen.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        double now = clientTicks + (double)event.getPartialTick().getGameTimeDeltaPartialTick(false);
        lastRender = now;
        if (!firemen.isEmpty()) renderFiremen(event,level,now);
        samples.values().removeIf(s -> s.level() != level || clientTicks - s.received() > CrewPlayback.STALE_TICKS);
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
            renderCar(base,rear,sample,now);
        }
    }

    private static void renderFiremen(RenderLevelStageEvent event, ClientLevel level, double now) {
        firemen.values().removeIf(s -> s.level()!=level || clientTicks-s.received()>15
                || !loaded(level,s.frame().anchor(),s.frame().body()));
        if (firemen.isEmpty()) return;
        var style = Uniforms.Style.JAPAN;
        var jacket = UniformMesh.layer(style,false);
        var vertices = ACTORS.getBuffer(jacket);
        for (var s : firemen.values()) {
            var frame = s.frame();
            var seat = frame.cushion();
            var pose = new Matrix4f(event.getPoseStack().last().pose())
                    .mul(CrewWorld.relativePose(event,frame.anchor(),0))
                    .translate((float)seat.x,(float)seat.y-SEAT_HEIGHT,(float)seat.z)
                    .rotateY(-frame.direction()*PI/2).scale(.88f);
            double tick = frame.tick() + (now-s.received());
            var idle = CrewIdle.sample(frame.body().hashCode() ^ 0x5f31,false,tick,0);
            CrewPreview.guard(pose,vertices,style,0,0,0,0,idle);
        }
        ACTORS.endBatch(jacket);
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

    private static BlockPos desk(CrewFrame frame, boolean throttle) {
        var forward = Direction.from2DDataValue(frame.facing());
        var panel = frame.anchor().relative(forward,11).above(3);
        return throttle ? panel.relative(forward.getCounterClockWise()) : panel;
    }

    private static float angle(Sample sample, boolean throttle, double now) {
        float command = sample.playback().command(throttle,now);
        return throttle ? -270*Math.clamp(command,0,1) : 22.5f-112.5f*command;
    }

    /** The automatic desk animation changes neither the module notch nor its output. */
    public static float handle(BlockPos panel, boolean throttle, float manual) {
        for (var sample : samples.values()) {
            var frame = sample.frame();
            if (sample.layout()!=null && sample.layout().driver()!=null) continue;
            if ((frame.occupied() & 2) == 0 && desk(frame,throttle).equals(panel)) {
                double now = clientTicks + (double)Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
                return angle(sample,throttle,now);
            }
        }
        return manual;
    }

    // Reuse the panel renderer's transform, including the module adjustment from the wrench.
    private static Vector3f grip(Sample sample, boolean throttle, double now) {
        var frame = sample.frame();
        var pos = desk(frame,throttle);
        if (!(Minecraft.getInstance().level.getBlockEntity(pos) instanceof AbstractPanelBlockEntity panel)) return null;
        for (var module : panel.getModules().values()) {
            if (throttle ? !(module instanceof ElectricControllerModule) : !(module instanceof MultiValveModule)) continue;
            var offset = pos.subtract(frame.anchor());
            var matrix = new Matrix4f().rotateY(frame.facing()*PI/2)
                    .translate(offset.getX()-.5f,offset.getY()-1.54f,offset.getZ()-.5f)
                    .mul(PanelGeometry.model(module)).translate(1.5f/16,0,1.5f/16)
                    .rotateY(PI+(float)Math.toRadians(angle(sample,throttle,now)));
            var point = throttle ? new Vector3f(0,1.6f,2) : new Vector3f(3.8f,2.3f,0);
            return matrix.transformPosition(point.div(16));
        }
        return null;
    }

    private static void renderCar(Matrix4f base, Matrix4f rear, Sample sample, double now) {
        var frame = sample.frame();
        var layout = sample.layout();
        var playback = sample.playback();
        double tick = playback.time(now);
        var source = ACTORS;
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
            float point = pulse(tick,frame.point(),28);
            var idle = CrewIdle.sample(frame.body().hashCode(),true,tick,point);
            CrewPreview.driver(base,source.getBuffer(jacket),outfit.driver(),origin,
                    frontCab==null ? grip(sample,true,now) : null,frontCab==null ? grip(sample,false,now) : null,
                    point,idle);
            source.endBatch(jacket);
        }
        int side = frame.side() == 0 ? 1 : frame.side();
        if (conductor) {
            float standing = playback.standing(tick);
            float walk = playback.walk(tick);
            float lean = playback.lean(tick);
            float stride = (float)Math.sin(19*walk)*4*walk*(1-walk);
            float press = Math.max(pulse(tick,frame.open(),17),pulse(tick,frame.close(),15));
            Matrix4f guard = rearCab==null ? tnGuard(rear,walk,side,lean) : guard(rear,rearCab,walk,side,lean);
            var jacket = UniformMesh.layer(outfit.conductor(),false);
            float busy = Math.max(Math.max(standing,press),Math.max(walk,lean));
            var idle = CrewIdle.sample((layout==null ? frame.body() : layout.rearBody()).hashCode(),false,tick,busy);
            CrewPreview.guard(guard,source.getBuffer(jacket),outfit.conductor(),standing,press,side*lean,stride,idle);
            source.endBatch(jacket);
        }
        if (base!=null && frame.board()!=0 && (frame.occupied() & 1)==0) passenger(base,frame,side,tick);
    }

    private static final float SEAT_HEIGHT = 8.7f*.05859375f*.88f;

    private static Vector3f seat(CabinDuty cab) {
        return point(cab,cab.seat()).sub(0,SEAT_HEIGHT,0);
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
        yaw += PassengerIdle.seatYaw(frame.passenger()) * sit;
        var position = new Matrix4f(base).translate(x,0,z).rotateY(yaw);
        PassengerSkin.draw(position,frame.passenger(),swing,sit,true,tick,sit,false,false);
    }
}
