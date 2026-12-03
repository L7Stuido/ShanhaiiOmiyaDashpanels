package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;


/** Client-only flexible coupling cables with local visual contact correction. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class CouplingCableRenderer {
    public static final ResourceLocation CABLE = ResourceLocation.fromNamespaceAndPath(ReverserAddon.MOD_ID, "textures/block/coupling_cable.png");
    private static final double HALF_WIDTH = CableContacts.RADIUS;
    private static final int SIDES = 8;
    private record CableKey(java.util.UUID a, java.util.UUID b) { }
    private static final class MotionState {
        final CableMotion motion = new CableMotion();
        final CableContacts.Path path;
        MotionState(CableKey key) { path = new CableContacts.Path(key.a, key.b); }
        long time;
    }
    private static final java.util.Map<CableKey, MotionState> MOTION = new java.util.HashMap<>();
    private static net.minecraft.world.level.Level lastLevel;
    private CouplingCableRenderer() { }

    /** Collect before solving, so contacts are independent of panel iteration order. */
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) { MOTION.clear(); lastLevel = mc.level; }
        if (mc.level == null || mc.isPaused()) return;
        long now = System.nanoTime();
        MOTION.values().removeIf(state -> now - state.time > 2_000_000_000L);
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        float partial = 1;
        java.util.List<Frame> frames = new java.util.ArrayList<>();
        java.util.List<CouplingPort> ports = new java.util.ArrayList<>();
        for (var panel : CouplingPanels.loaded(mc.level)) for (var module : panel.getModules().values()) {
            if (module instanceof CouplingSocketModule socket) for (var port : socket.ports()) {
                ports.add(port);
                Frame frame = prepare(port, camera, partial, now, true);
                if (frame != null) frames.add(frame);
            }
        }
        frames.sort(java.util.Comparator.comparingDouble(Frame::distance).thenComparing(f -> f.state.path.a));
        java.util.List<CableContacts.Path> active = new java.util.ArrayList<>();
        for (Frame f : frames) {
            if (f.distance < 32 * 32 && active.size() < CableContacts.MAX_CABLES) active.add(f.state.path);
            else f.state.path.clear();
        }
        {
            java.util.List<CableContacts.Obstacle> obstacles = new java.util.ArrayList<>();
            // Occupancy is cheap and only rebuilt at solver frequency, not once per wire/segment.
            for (CouplingPort port : ports) {
                Vector3d point = worldMatrix(port,partial).transformPosition(new Vector3d());
                if (point.distanceSquared(camera.x, camera.y, camera.z) < 40 * 40)
                    obstacles(port, partial, obstacles);
            }
            active.sort(java.util.Comparator.comparing((CableContacts.Path p) -> p.a).thenComparing(p -> p.b));
            CableContacts.solve(active, obstacles);

        }
    }

    /** Called from the panel BER: normal and shader shadow passes share the same mesh.
     * Rendering never steps the simulation, even if a shader draws the scene multiple times. */
    public static void renderPanel(AbstractPanelBlockEntity panel,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        if(lastLevel!=mc.level){MOTION.clear();lastLevel=mc.level;}
        var anchor=Vec3.atLowerCornerOf(panel.getBlockPos());
        var body=SableCompanion.INSTANCE.getContainingClient(panel);
        stack.pushPose();
        if(body!=null){
            var pose=body.renderPose(partial);
            anchor=pose.transformPosition(anchor);
            var x=pose.transformNormalInverse(new Vec3(1,0,0));
            var y=pose.transformNormalInverse(new Vec3(0,1,0));
            var z=pose.transformNormalInverse(new Vec3(0,0,1));
            stack.mulPose(new Matrix4f().set((float)x.x,(float)x.y,(float)x.z,0,
                    (float)y.x,(float)y.y,(float)y.z,0,(float)z.x,(float)z.y,(float)z.z,0,0,0,0,1));
        }
        var camera=mc.gameRenderer.getMainCamera().getPosition();
        for(var module:panel.getModules().values())if(module instanceof CouplingSocketModule socket)for(var port:socket.ports()){
            var frame=prepare(port,camera,partial,System.nanoTime(),false);
            if(frame!=null)draw(frame.state.path,Math.clamp(partial,0,1),stack,buffers.getBuffer(RenderType.entityCutout(CABLE)),light,anchor);
        }
        stack.popPose();
    }
    public static boolean hasCable(AbstractPanelBlockEntity panel){
        for(var module:panel.getModules().values())if(module instanceof CouplingSocketModule socket)
            for(var port:socket.ports())if(port.isCoverOpen()&&(port.linkedEndpoint()!=null||port.holder()!=null))return true;
        return false;
    }
    /** Keep normal chunk membership: Sodium/Iris shadow lists omit globally rendered BEs.
     * Grow the frustum box to the cable instead of marking the panel render-off-screen. */
    public static net.minecraft.world.phys.AABB renderBounds(AbstractPanelBlockEntity panel,net.minecraft.world.phys.AABB bounds){
        var body=SableCompanion.INSTANCE.getContainingClient(panel);
        for(var module:panel.getModules().values())if(module instanceof CouplingSocketModule socket)for(var port:socket.ports()){
            var link=port.linkedEndpoint();var end=port.holder()!=null?port.holder():link==null?null:link.socketId();
            if(end==null)continue;
            var state=MOTION.get(new CableKey(port.socketId(),end));if(state==null)continue;
            for(int i=0;i<=CableContacts.SEGMENTS;i++)for(int alpha=0;alpha<=1;alpha++){
                var v=state.path.sample(i,alpha,new Vector3d());var p=new Vec3(v.x,v.y,v.z);
                if(body!=null)p=body.renderPose().transformPositionInverse(p);
                bounds=bounds.minmax(new net.minecraft.world.phys.AABB(p,p).inflate(.5));
            }
        }
        return bounds;
    }
    private record Frame(MotionState state, int light, double distance) { }

    private static Frame prepare(CouplingPort port, Vec3 camera, float partial, long now, boolean advance) {
        var socket = port.module();
        var level = CouplingPanels.root(socket);
        if (level == null || !level.isClientSide() || !socket.isCoverOpen()) return null;
        var link = port.linkedEndpoint();
        CouplingPort other = link == null ? null : CouplingNetworkSavedData.resolvePort(level, link);
        var holder = port.holder() == null ? null : level.getPlayerByUUID(port.holder());
        if (holder == null && (other == null || port.socketId().compareTo(other.socketId()) > 0
                || !other.isCoverOpen() || other.linkedEndpoint() == null
                || !other.linkedEndpoint().socketId().equals(port.socketId()))) return null;
        org.joml.Matrix4d source = worldMatrix(port,partial);
        // Actual flat underside of the plug: no artificial one-pixel gap or straight lead.
        Vector3d start = source.transformPosition(new Vector3d(1.5/16, 3.125/16, .5/16));
        Vector3d down = source.transformDirection(new Vector3d(0,0,-1)).normalize();
        Vector3d outward = source.transformDirection(new Vector3d(0,1,0)).normalize();
        Vector3d end, endDown;
        java.util.UUID endId;
        if (holder != null) {
            Vec3 eye = SableCompanion.INSTANCE.getEyePositionInterpolated(holder, partial);
            Vec3 view = holder.getViewVector(partial);
            Vec3 side = view.cross(new Vec3(0, 1, 0)).normalize().scale(holder.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? .23 : -.23);
            Vec3 hand = eye.add(view.scale(.45)).add(side).add(0, -.35, 0);
            end = JOMLConversion.toJOML(hand); endDown = new Vector3d(0,-1,0); endId = holder.getUUID();
        } else {
            org.joml.Matrix4d target = worldMatrix(other,partial);
            end = target.transformPosition(new Vector3d(1.5/16,3.125/16,.5/16));
            endDown = target.transformDirection(new Vector3d(0,0,-1)).normalize();
            endId = other.socketId();
        }
        double distance = start.distance(end);
        if (!Double.isFinite(distance) || distance < .001 || distance > 128) return null;
        CableKey key = new CableKey(port.socketId(), endId);
        MotionState state = MOTION.computeIfAbsent(key, ignored -> new MotionState(key));
        if(advance)state.motion.step(new Vec3(start.x,start.y,start.z), new Vec3(end.x,end.y,end.z), .05);
        state.time = now;
        state.path.outward.set(outward);
        double slack=socket.cableSlack(port.index());
        if(other!=null)slack=CableLengthEditor.preview(port,other,slack);
        curve(state.path, start, end, down, endDown, state.motion,slack);
        state.path.resetIfTeleported();
        // Distance to the sampled curve, so a long wire crossing the view stays eligible.
        double nearest = Double.POSITIVE_INFINITY;
        for (Vector3d p : state.path.base) nearest = Math.min(nearest, p.distanceSquared(camera.x,camera.y,camera.z));
        if(nearest > 128*128)return null;
        return new Frame(state, LevelRenderer.getLightColor(socket.parentBlockEntity.getLevel(),socket.getParentPos()), nearest);
    }

    public static void curve(CableContacts.Path path, Vector3d start, Vector3d end,
                             Vector3d down, Vector3d endDown, CableMotion motion) {
        curve(path,start,end,down,endDown,motion,CableCurve.AUTOMATIC);
    }
    public static void curve(CableContacts.Path path,Vector3d start,Vector3d end,Vector3d down,Vector3d endDown,CableMotion motion,double slack){
        CableCurve.build(path.base,start,end,down,endDown,slack);
        for(int i=0;i<=CableContacts.SEGMENTS;i++){
            Vec3 sway=motion.offset(i/(double)CableContacts.SEGMENTS);path.base[i].add(sway.x,sway.y,sway.z);
        }
    }
    public static double automaticSlack(CouplingPort port){
        var level=CouplingPanels.root(port.module());
        var other=CouplingNetworkSavedData.resolvePort(level,port.linkedEndpoint());if(other==null)return .25;
        var a=worldMatrix(port,1);var b=worldMatrix(other,1);
        var start=a.transformPosition(new Vector3d(1.5/16,3.125/16,.5/16));
        var end=b.transformPosition(new Vector3d(1.5/16,3.125/16,.5/16));
        var path=new CableContacts.Path(port.socketId(),other.socketId());
        CableCurve.build(path.base,start,end,a.transformDirection(new Vector3d(0,0,-1)),b.transformDirection(new Vector3d(0,0,-1)),CableCurve.AUTOMATIC);
        return Math.clamp(CableCurve.length(path.base)-start.distance(end),0,CableCurve.MAX_SLACK);
    }

    /** Module coordinates to interpolated world coordinates, retaining double precision. */
    private static org.joml.Matrix4d worldMatrix(CouplingPort port,float partial) {
        var socket=port.module();var pos=socket.getParentPos();var o=port.offset();
        var matrix=new org.joml.Matrix4d().translation(pos.getX(),pos.getY(),pos.getZ())
                .mul(new org.joml.Matrix4d(CouplingGeometry.moduleMatrix(socket))).translate(o.x,o.y,o.z);
        SubLevel source=Sable.HELPER.getContainingClient(socket.parentBlockEntity);
        if(source instanceof ClientSubLevel sub) {
            Vector3d origin=matrix.transformPosition(new Vector3d());sub.renderPose(partial).transformPosition(origin);
            Vector3d x=matrix.transformPosition(new Vector3d(1,0,0));sub.renderPose(partial).transformPosition(x);x.sub(origin);
            Vector3d y=matrix.transformPosition(new Vector3d(0,1,0));sub.renderPose(partial).transformPosition(y);y.sub(origin);
            Vector3d z=matrix.transformPosition(new Vector3d(0,0,1));sub.renderPose(partial).transformPosition(z);z.sub(origin);
            matrix.set(x.x,x.y,x.z,0,y.x,y.y,y.z,0,z.x,z.y,z.z,0,origin.x,origin.y,origin.z,1);
        }
        return matrix;
    }

    private static void obstacles(CouplingPort port,float partial,java.util.List<CableContacts.Obstacle> out) {
        org.joml.Matrix4d raw=worldMatrix(port,partial).translate(1.5/16,0,0).rotateY(Math.PI).translate(-1.5/16,0,0).rotateX(-Math.PI/2);
        box(out,port,raw,0,0,-.9,3,3,1.1);
        if(port.isCoverOpen()&&(port.linkedEndpoint()!=null||port.holder()!=null))box(out,port,raw,0,0,1,3,3,4);
        org.joml.Matrix4d lid=new org.joml.Matrix4d(raw).translate(1.5/16,2.9875/16,.25/16)
                .rotateX(Math.toRadians(port.module().coverRenderAngle(partial))).translate(-1.5/16,-2.9875/16,-.25/16);
        box(out,port,lid,0,0,.25,3,3.25,1.5);
    }
    private static void box(java.util.List<CableContacts.Obstacle> out,CouplingPort port,org.joml.Matrix4d raw,
                            double x,double y,double z,double xx,double yy,double zz) {
        out.add(new CableContacts.Obstacle(port.socketId(),new org.joml.Matrix4d(raw)
                .translate(x/16,y/16,z/16).scale((xx-x)/16,(yy-y)/16,(zz-z)/16)));
    }

    /** Closed octagonal tube with shared rings and transported frames: no crossed ribbons. */
    public static void draw(CableContacts.Path path,double alpha,PoseStack stack,VertexConsumer consumer,int light,Vec3 origin) {
        draw(path,alpha,stack,consumer,light,origin,HALF_WIDTH);
    }
    /** Shared tube mesh; callers choose the physical radius. */
    public static void draw(CableContacts.Path path,double alpha,PoseStack stack,VertexConsumer consumer,int light,Vec3 origin,double radius) {
        int count=CableContacts.SEGMENTS;
        Vector3d[] centers=new Vector3d[count+1],tangents=new Vector3d[count+1];
        Vector3d[][] rings=new Vector3d[count+1][SIDES];
        Vector3d right=new Vector3d(),up=new Vector3d();
        for(int i=0;i<=count;i++)centers[i]=path.sample(i,alpha,new Vector3d()).sub(origin.x,origin.y,origin.z);
        for(int i=0;i<=count;i++){
            var tangent=centers[Math.min(count,i+1)].sub(centers[Math.max(0,i-1)],new Vector3d());
            if(tangent.lengthSquared()<1e-12)tangent.set(i>0?tangents[i-1]:new Vector3d(0,-1,0));
            tangent.normalize();tangents[i]=tangent;
            // Project the previous cross-section instead of flipping the frame at a fixed Y threshold.
            right.fma(-right.dot(tangent),tangent);
            if(right.lengthSquared()<1e-8)tangent.cross(Math.abs(tangent.y)<.9?new Vector3d(0,1,0):new Vector3d(1,0,0),right);
            right.normalize();tangent.cross(right,up).normalize();
            for(int side=0;side<SIDES;side++){
                double angle=side*Math.PI*2/SIDES;
                rings[i][side]=new Vector3d(centers[i]).fma(radius*Math.cos(angle),right).fma(radius*Math.sin(angle),up);
            }
        }
        float length=0;
        for(int i=0;i<count;i++){
            float next=length+(float)centers[i].distance(centers[i+1])*4;
            for(int side=0;side<SIDES;side++){
                int j=(side+1)%SIDES;
                var normal=new Vector3d(rings[i][side]).add(rings[i][j]).sub(new Vector3d(centers[i]).mul(2)).normalize();
                vertex(consumer,stack,rings[i][side],side/(float)SIDES,length,light,normal);
                vertex(consumer,stack,rings[i][j],(side+1)/(float)SIDES,length,light,normal);
                vertex(consumer,stack,rings[i+1][j],(side+1)/(float)SIDES,next,light,normal);
                vertex(consumer,stack,rings[i+1][side],side/(float)SIDES,next,light,normal);
            }
            length=next;
        }
        for(int end:new int[]{0,count})for(int side=0;side<SIDES;side++){
            int j=(side+1)%SIDES;var normal=new Vector3d(tangents[end]).mul(end==0?-1:1);
            vertex(consumer,stack,centers[end],.5f,.5f,light,normal);
            vertex(consumer,stack,rings[end][end==0?j:side],0,0,light,normal);
            vertex(consumer,stack,rings[end][end==0?side:j],1,0,light,normal);
            vertex(consumer,stack,centers[end],.5f,.5f,light,normal);
        }
    }
    private static void vertex(VertexConsumer buffer,PoseStack stack,Vector3d value,float u,float v,int light,Vector3d normal) {
        buffer.addVertex(stack.last().pose(),(float)value.x,(float)value.y,(float)value.z)
                .setColor(0xffffffff).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(stack.last(),(float)normal.x,(float)normal.y,(float)normal.z);
    }
}
