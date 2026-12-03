package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.BpHoseHead;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/** Small eight-sided cast coupling: bent neck, collar, recessed mouth and side locking claw. */
final class BpHoseHeadMesh {
    // Axial distance, neck bend and radius, in texture pixels. Maximum section is 2.1 px.
    private static final double[][] PROFILE={
            {-3.4,1,.95},{-3.15,1,1.05},{-2.75,.9,1.05},{-2.6,.8,.84},
            {-1.2,.3,.90},{-.45,0,1.05},{-.15,0,1.05},{0,0,.83}};
    private BpHoseHeadMesh() { }
    static void draw(BpConnectorBlockEntity c,float partial,PoseStack stack,VertexConsumer vertices,int light) {
        var mesh=new Writer(c,partial,stack,vertices,light);
        for(int j=0;j<PROFILE.length-1;j++)for(int i=0;i<8;i++)
            mesh.quad(ring(PROFILE[j],i),ring(PROFILE[j],i+1),ring(PROFILE[j+1],i+1),ring(PROFILE[j+1],i),0xffffffff);
        for(int i=0;i<8;i++) {
            mesh.quad(ring(new double[]{0,0,.83},i),ring(new double[]{0,0,.83},i+1),
                    ring(new double[]{0,0,.55},i+1),ring(new double[]{0,0,.55},i),0xff8a8a8a);
            mesh.quad(new Vec3(0,0,-.06/16),ring(new double[]{-.06,0,.55},i),
                    ring(new double[]{-.06,0,.55},i+1),new Vec3(0,0,-.06/16),0xff454545);
        }
        // Opposing frames put the two claws on opposite sides when the mouths meet.
        mesh.box(.78,-.30,-1.05,1.05,.30,.30);
        mesh.box(.55,-.30,.05,1.05,.30,.30);
    }
    private static Vec3 ring(double[] section,int i){double angle=i*Math.PI/4;return new Vec3(Math.cos(angle)*section[2]/16,(section[1]+Math.sin(angle)*section[2])/16,section[0]/16);}
    private static final class Writer {
        final BpConnectorBlockEntity owner;final float partial;final PoseStack stack;final VertexConsumer vertices;final int light;
        final BpHoseHead.Frame frame;
        Writer(BpConnectorBlockEntity c,float partial,PoseStack stack,VertexConsumer vertices,int light){owner=c;this.partial=partial;this.stack=stack;this.vertices=vertices;this.light=light;frame=BpHoseHead.frame(c,partial);}
        Vec3 local(Vec3 p){
            p=frame.point(p.x,p.y,p.z);var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(owner);
            if(body!=null)p=body.renderPose(partial).transformPositionInverse(p);
            return p.subtract(Vec3.atLowerCornerOf(owner.getBlockPos()));
        }
        void quad(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int color){
            Vec3[] p={local(a),local(b),local(c),local(d)};
            Vec3 n=p[1].subtract(p[0]).cross(p[2].subtract(p[0])).normalize();
            for(int i=0;i<4;i++)vertices.addVertex(stack.last().pose(),(float)p[i].x,(float)p[i].y,(float)p[i].z)
                    .setColor(color).setUv(i==1||i==2?1:0,i>=2?1:0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(stack.last(),(float)n.x,(float)n.y,(float)n.z);
        }
        void box(double x0,double y0,double z0,double x1,double y1,double z1){
            Vec3[] p=new Vec3[8];for(int i=0;i<8;i++)p[i]=new Vec3(((i&1)==0?x0:x1)/16,((i&2)==0?y0:y1)/16,((i&4)==0?z0:z1)/16);
            for(int[] f:new int[][]{{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}})quad(p[f[0]],p[f[1]],p[f[2]],p[f[3]],0xffffffff);
        }
    }
}
