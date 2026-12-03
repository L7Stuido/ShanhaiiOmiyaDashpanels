package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.BpHoseHead;
import cn.wanggong.railbrakes.HangingChain;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

/** Forged lug, bolted footplate and oval links, shaded with the coupling casting texture. */
final class BpRackMesh {
    private static final int STEEL=0xffddd8cf, EDGE=0xfffff2dd, DARK=0xff9b978f;
    private static final Vec3[][] LINK=roundLink();
    private final PoseStack pose;
    private final VertexConsumer vertices;
    private final int light;

    private BpRackMesh(PoseStack pose,VertexConsumer vertices,int light) {
        this.pose=pose; this.vertices=vertices; this.light=light;
    }

    static void draw(BpConnectorBlockEntity connector,float partial,PoseStack pose,VertexConsumer vertices,int light) {
        var mesh=new BpRackMesh(pose,vertices,light);
        var origin=Vec3.atLowerCornerOf(connector.getBlockPos());
        Vec3 localEye=connector.rackAnchor().subtract(origin);
        Vec3 front=Vec3.atLowerCornerOf(BpHose.face(connector).getNormal());
        pose.pushPose();
        pose.translate(localEye.x,localEye.y,localEye.z);
        pose.mulPose(new Quaternionf().rotationY((float)Math.atan2(front.x,front.z)));
        mesh.box(0,.032,-.082,.21,.23,.027,DARK);
        for (int sign : new int[]{-1,1}) {
            mesh.bolt(sign*.066,.103);
            mesh.bolt(sign*.066,-.044);
            mesh.box(sign*.044,.010,-.028,.030,.065,.096,STEEL);
        }
        // Through-pin, proud of both cheeks, with a retaining head on the outer end.
        pose.pushPose();
        pose.translate(0,.006,.010);
        pose.mulPose(new Quaternionf().rotationY((float)(Math.PI*.5)));
        mesh.cylinder(.019,-.068,.068,8,EDGE);
        mesh.cylinder(.025,.061,.074,8,STEEL);
        pose.popPose();
        pose.popPose();

        if (connector.hoseJoined() || connector.hoseState().holder!=null) return;
        Vec3 rack=BpHose.world(connector,connector.rackAnchor(),partial);
        var frame=BpHoseHead.frame(connector,partial);
        Vec3 collar=BpHoseHead.collarEye(frame,rack);
        var body=SableCompanion.INSTANCE.getContainingClient(connector);
        // Draw in a world-oriented basis so slack always hangs under gravity on a banked vehicle.
        pose.pushPose();
        pose.translate(localEye.x,localEye.y,localEye.z);
        if (body!=null) {
            var transform=body.renderPose(partial);
            Vec3 x=transform.transformPositionInverse(rack.add(1,0,0)).subtract(connector.rackAnchor());
            Vec3 y=transform.transformPositionInverse(rack.add(0,1,0)).subtract(connector.rackAnchor());
            pose.mulPose(basis(x,y));
        }
        double length=connector.chainLength();
        // Include a short interpolation tolerance for the four-tick endpoint updates.
        boolean reachable=rack.distanceTo(collar)<=length+.035;
        Vec3 end=reachable?collar.subtract(rack):new Vec3(0,-length,0);
        var curve=new HangingChain(Vec3.ZERO,end,length);
        Vec3 normal=new Vec3(-end.z,0,end.x).normalize();
        if (normal.lengthSqr()<.5) normal=new Vec3(1,0,0);
        int count=Math.max(2,(int)Math.round(length/.052));
        Vec3 a=Vec3.ZERO;
        for(int i=0;i<count;i++) {
            Vec3 b=curve.point((i+1.)/count);
            Vec3 tangent=b.subtract(a);
            if (tangent.lengthSqr()>1e-10) {
                Vec3 along=tangent.normalize();
                Vec3 side=(i%2==0?normal:along.cross(normal));
                mesh.link(a.lerp(b,.5),side,along,tangent.length(),i%2==0?EDGE:STEEL);
            }
            a=b;
        }
        if (reachable) {
            // A smaller captive eye on the crimp collar leaves the sealing face clear.
            Vec3 radial=collar.subtract(frame.point(0,.95/16.,-3.05/16.)).normalize();
            mesh.link(end.add(radial.scale(-.012)),frame.forward(),radial,.042,EDGE);
        }
        pose.popPose();
    }

    private static Quaternionf basis(Vec3 x,Vec3 y) {
        var basis=new Matrix3f().setColumn(0,x.toVector3f()).setColumn(1,y.toVector3f())
                .setColumn(2,x.cross(y).toVector3f());
        return new Quaternionf().setFromNormalized(basis);
    }

    private void link(Vec3 center,Vec3 side,Vec3 along,double pitch,int color) {
        pose.pushPose();
        pose.translate(center.x,center.y,center.z);
        pose.mulPose(basis(side,along));
        pose.scale(.052f,(float)pitch,.052f);
        for(var face:LINK) quad(face[0],face[1],face[2],face[3],face[4],color);
        pose.popPose();
    }

    /** Cache oval rings with a four-sided wire section. Each ring overlaps its neighbours. */
    private static Vec3[][] roundLink() {
        int sides=12;
        Vec3[][] points=new Vec3[sides][4];
        for(int i=0;i<sides;i++) {
            double t=2*Math.PI*i/sides;
            Vec3 center=new Vec3(.31*Math.cos(t),.62*Math.sin(t),0);
            Vec3 outward=new Vec3(Math.cos(t)/.31,Math.sin(t)/.62,0).normalize();
            for(int k=0;k<4;k++) {
                double phi=(2*k+1)*Math.PI/4;
                points[i][k]=center.add(outward.scale(.112*Math.cos(phi))).add(0,0,.112*Math.sin(phi));
            }
        }
        var faces=new Vec3[sides*4][];
        for(int i=0;i<sides;i++) for(int k=0;k<4;k++) {
            int j=(i+1)%sides, n=(k+1)%4;
            faces[4*i+k]=face(points[i][k],points[j][k],points[j][n],points[i][n]);
        }
        return faces;
    }

    private static Vec3[] face(Vec3 a,Vec3 b,Vec3 c,Vec3 d) {
        return new Vec3[]{a,b,c,d,b.subtract(a).cross(c.subtract(a)).normalize()};
    }
    private void bolt(double x,double y) {
        pose.pushPose();
        pose.translate(x,y,-.061);
        cylinder(.020,-.009,.01,6,EDGE);
        pose.popPose();
    }

    /** Small polygonal bolts and the machined cross-pin are oriented along local Z. */
    private void cylinder(double radius,double back,double front,int facets,int color) {
        for(int i=0;i<facets;i++) {
            double a=2*Math.PI*i/facets, b=2*Math.PI*(i+1)/facets;
            Vec3 p=new Vec3(radius*Math.cos(a),radius*Math.sin(a),back);
            Vec3 q=new Vec3(radius*Math.cos(b),radius*Math.sin(b),back);
            Vec3 r=q.add(0,0,front-back), s=p.add(0,0,front-back);
            Vec3 normal=new Vec3(Math.cos((a+b)*.5),Math.sin((a+b)*.5),0);
            quad(p,q,r,s,normal,color);
            Vec3 cap=new Vec3(0,0,front);
            quad(cap,s,r,cap,new Vec3(0,0,1),color);
            Vec3 base=new Vec3(0,0,back);
            quad(base,q,p,base,new Vec3(0,0,-1),color);
        }
    }

    private void box(double x,double y,double z,double w,double h,double depth,int color) {
        Vec3[] p=new Vec3[8];
        for(int i=0;i<8;i++) p[i]=new Vec3(x+((i&1)-.5)*w,y+(((i>>1)&1)-.5)*h,z+(((i>>2)&1)-.5)*depth);
        for(int[] f:new int[][]{{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}}) {
            Vec3[] v=face(p[f[0]],p[f[1]],p[f[2]],p[f[3]]);
            quad(v[0],v[1],v[2],v[3],v[4],color);
        }
    }
    private void quad(Vec3 a,Vec3 b,Vec3 c,Vec3 d,Vec3 n,int color) {
        vertex(a,n,color,0,0); vertex(b,n,color,1,0); vertex(c,n,color,1,1); vertex(d,n,color,0,1);
    }
    private void vertex(Vec3 v,Vec3 n,int color,float u,float t) {
        vertices.addVertex(pose.last().pose(),(float)v.x,(float)v.y,(float)v.z)
                .setColor(color).setUv(u,t).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(pose.last(),(float)n.x,(float)n.y,(float)n.z);
    }
}
