package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.CouplingCableRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import java.util.*;

/** Bounded local contact corrections reuse the coupling jumper solver; never push a vehicle. */
@EventBusSubscriber(modid=RailBrakes.MOD_ID,value=Dist.CLIENT)
public final class BpHoseRenderer {
    private static final ResourceLocation RUBBER=ResourceLocation.fromNamespaceAndPath("reverser_addon","textures/block/coupling_cable.png");
    private static final ResourceLocation HEAD=ResourceLocation.fromNamespaceAndPath("railbrakes","textures/block/bp_hose_head.png");
    private static final Map<BpConnectorBlockEntity,Motion> STATES=new IdentityHashMap<>();
    private static final UUID STRUCTURE=new UUID(0,0);
    private static net.minecraft.world.level.Level level;
    private static class Motion {
        final CableMotion inertia=new CableMotion();
        final CableContacts.Path path;
        List<AABB> structure=List.of();
        Motion(BpConnectorBlockEntity c){var id=UUID.nameUUIDFromBytes((c.endpointReference().subLevelId()+":"+c.getBlockPos()).getBytes(java.nio.charset.StandardCharsets.UTF_8));path=new CableContacts.Path(id,id);}
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();if(mc.level!=level){STATES.clear();level=mc.level;}
        if(level==null||mc.player==null||mc.isPaused())return;
        STATES.keySet().removeIf(c->c.isRemoved()||!PneumaticLinkManager.isCurrentBlockEntity(c)||!BpHose.visible(c));
        var near=PneumaticLinkManager.getBpConnectors(level).stream().filter(c->PneumaticLinkManager.isCurrentBlockEntity(c)
                &&BpHose.root(c)==level&&BpHose.visible(c)&&BpHose.anchor(c,1).distanceToSqr(mc.player.position())<32*32)
                .sorted(Comparator.comparingDouble(c->BpHose.anchor(c,1).distanceToSqr(mc.player.position()))).limit(CableContacts.MAX_CABLES).toList();
        var paths=new ArrayList<CableContacts.Path>();var obstacles=new ArrayList<CableContacts.Obstacle>();
        for(var c:near){var m=STATES.computeIfAbsent(c,Motion::new);prepare(c,m,1,true);paths.add(m.path);
            var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(c);
            AABB bounds=null;
            for(var p:m.path.base){var v=new Vec3(p.x,p.y,p.z);if(body!=null)v=body.renderPose(1).transformPositionInverse(v);var b=new AABB(v,v);bounds=bounds==null?b:bounds.minmax(b);}
            var anchor=BpHose.anchor(c,1);if(body!=null)anchor=body.renderPose(1).transformPositionInverse(anchor);
            final var localAnchor=anchor;
            m.structure=BpHoseCollision.boxes(c,bounds.inflate(.4)).stream().filter(b->!b.inflate(.005).contains(localAnchor)).toList();
            for(var box:m.structure)addObstacle(c,box,STRUCTURE,obstacles);
            for(var box:c.getBlockState().getShape(c.getLevel(),c.getBlockPos()).toAabbs()) {
                addObstacle(c,box.move(c.getBlockPos()),m.path.a,obstacles);
            }
        }
        paths.sort(Comparator.comparing(p->p.a));CableContacts.solve(paths,obstacles);
    }
    private static void addObstacle(BpConnectorBlockEntity c,AABB box,UUID owner,List<CableContacts.Obstacle> obstacles) {
        var min=new Vec3(box.minX,box.minY,box.minZ);var start=BpHose.world(c,min,1);
        var x=BpHose.world(c,min.add(box.getXsize(),0,0),1).subtract(start);var y=BpHose.world(c,min.add(0,box.getYsize(),0),1).subtract(start);var z=BpHose.world(c,min.add(0,0,box.getZsize()),1).subtract(start);
        obstacles.add(new CableContacts.Obstacle(owner,new Matrix4d().set(x.x,x.y,x.z,0,y.x,y.y,y.z,0,z.x,z.y,z.z,0,start.x,start.y,start.z,1)));
    }
    private static void prepare(BpConnectorBlockEntity c,Motion m,float partial,boolean advance) {
        var a=BpHose.anchor(c,partial);var b=BpHoseHead.tail(c,partial);
        if(advance)m.inertia.step(a,b,.05);
        var out=BpHose.outward(c,partial);
        var length=Math.max(0,c.hoseLength()-BpHoseHead.LENGTH-a.distanceTo(b));
        BpHoseCurve.build(m.path.base,BpHose.vec(a),BpHose.vec(b),BpHose.vec(out),BpHose.vec(BpHoseHead.frame(c,partial).forward()),length);
        // Endpoint inertia already simulates loose hoses. A second world-space sway would
        // stretch them and push them back into the vehicle during acceleration.
        if(c.hoseJoined())for(int i=0;i<=CableContacts.SEGMENTS;i++){var sway=m.inertia.offset(i/(double)CableContacts.SEGMENTS);m.path.base[i].add(sway.x*.25,sway.y*.25,sway.z*.25);}
        m.path.outward.set(out.x,out.y,out.z);
    }
    public static void render(BpConnectorBlockEntity c,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        if(!PneumaticLinkManager.isCurrentBlockEntity(c)||!BpHose.visible(c))return;
        var mc=Minecraft.getInstance();if(level!=mc.level){STATES.clear();level=mc.level;}
        if(BpHose.anchor(c,partial).distanceToSqr(mc.gameRenderer.getMainCamera().getPosition())>96*96)return;
        var m=STATES.computeIfAbsent(c,Motion::new);prepare(c,m,partial,false);
        var local=new CableContacts.Path(m.path.a,m.path.b);var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(c);
        for(int i=0;i<=CableContacts.SEGMENTS;i++){
            var point=m.path.sample(i,partial,new Vector3d());
            if(body!=null)body.renderPose(partial).transformPositionInverse(point);
            local.base[i].set(point);
        }
        if(!c.hoseJoined()) {
            var anchor=BpHose.anchor(c,partial);var out=BpHose.outward(c,partial);
            if(body!=null){out=body.renderPose(partial).transformPositionInverse(anchor.add(out)).subtract(body.renderPose(partial).transformPositionInverse(anchor));anchor=body.renderPose(partial).transformPositionInverse(anchor);}
            // Contact interpolation must also respect the mounting plane. Preserve both ends.
            for(int i=1;i<CableContacts.SEGMENTS;i++) {
                var p=local.base[i];double front=new Vec3(p.x,p.y,p.z).subtract(anchor).dot(out);
                if(front<0)p.add(out.x*-front,out.y*-front,out.z*-front);
            }
            // Retire stale contact offsets rather than manufacture length near the fittings.
            double limit=CableCurve.length(m.path.base)*1.08+.01;
            if(CableCurve.length(local.base)>limit) {
                m.path.clear();
                for(int i=0;i<=CableContacts.SEGMENTS;i++){local.base[i].set(m.path.base[i]);if(body!=null)body.renderPose(partial).transformPositionInverse(local.base[i]);}
            }
        }
        CouplingCableRenderer.draw(local,1,stack,buffers.getBuffer(RenderType.entityCutout(RUBBER)),light,Vec3.atLowerCornerOf(c.getBlockPos()),BpHose.RADIUS);
        if(c.rackEnabled()) BpRackMesh.draw(c,partial,stack,buffers.getBuffer(RenderType.entityCutoutNoCull(HEAD)),light);
        BpHoseHeadMesh.draw(c,partial,stack,buffers.getBuffer(RenderType.entityCutout(HEAD)),light);
    }
}
