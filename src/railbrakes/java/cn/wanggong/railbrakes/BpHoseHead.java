package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Shared coupling-face frame for the model, hose attachment and interaction bounds. */
public final class BpHoseHead {
    public static final double RADIUS=2.1/32., LENGTH=3.4/16., BEND=1./16., HOOK=.3/16.;
    public record Frame(Vec3 face,Vec3 right,Vec3 up,Vec3 forward) {
        public Vec3 point(double x,double y,double z){return face.add(right.scale(x)).add(up.scale(y)).add(forward.scale(z));}
    }
    private BpHoseHead() { }
    public static Frame frame(BpConnectorBlockEntity c,float partial) {
        Vec3 face=BpHose.head(c,partial);var peer=BpHose.peer(c);
        Vec3 forward=(peer==null?face.subtract(BpHose.anchor(c,partial)):
                BpHose.anchor(peer,partial).subtract(BpHose.anchor(c,partial))).normalize();
        if(forward.lengthSqr()<.5)forward=peer==null?new Vec3(0,-1,0):new Vec3(c.getBlockPos().compareTo(peer.getBlockPos())<0?1:-1,0,0);
        return oriented(face, forward, peer==null?BpHose.outward(c,partial):new Vec3(0,0,1));
    }
    static Frame oriented(Vec3 face, Vec3 forward, Vec3 outward) {
        if (forward.lengthSqr() < .5) forward = new Vec3(0,-1,0);
        Vec3 up=Math.abs(forward.y)>.95?outward:new Vec3(0,1,0);
        Vec3 right=up.cross(forward).normalize();
        if(right.lengthSqr()<.5)right=new Vec3(1,0,0).cross(forward).normalize();
        return new Frame(face,right,forward.cross(right).normalize(),forward);
    }
    /** The retaining eye is on the rear collar, just ahead of the rubber hose. */
    public static Vec3 collarEye(Frame frame, Vec3 rack) {
        Vec3 center = frame.point(0,.95/16.,-3.05/16.);
        Vec3 towardRack = rack.subtract(center);
        Vec3 radial = towardRack.subtract(frame.forward.scale(towardRack.dot(frame.forward)));
        if (radial.lengthSqr() < 1e-10) radial = frame.right;
        return center.add(radial.normalize().scale(.082));
    }
    public static Vec3 tail(BpConnectorBlockEntity c,float partial){return frame(c,partial).point(0,BEND,-LENGTH);}
    public static Vec3 center(BpConnectorBlockEntity c,float partial){return frame(c,partial).point(0,BEND*.5,-LENGTH*.5);}
    public static AABB bounds(BpConnectorBlockEntity c,float partial) {
        var f=frame(c,partial);AABB box=null;
        for(int i=0;i<8;i++) {
            Vec3 p=f.point((i&1)==0?-RADIUS:RADIUS,(i&2)==0?-RADIUS:RADIUS+BEND,(i&4)==0?-LENGTH:HOOK);
            var corner=new AABB(p,p);box=box==null?corner:box.minmax(corner);
        }
        return box;
    }
}
