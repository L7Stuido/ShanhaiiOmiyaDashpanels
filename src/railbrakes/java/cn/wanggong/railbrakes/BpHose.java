package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModItems;
import com.shanhaii.dashpanels.reverser.content.CableCurve;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Vector3d;
import java.util.UUID;

/** Physical front hose. Only length and joined state persist; a player's held end never does. */
public final class BpHose {
    public static final int MIN_LENGTH=16, MAX_LENGTH=192, DEFAULT_LENGTH=48;
    public static final double RADIUS=1./16;
    public static final class State {
        public UUID holder;
        Vec3 velocity=Vec3.ZERO, lastAnchor, lastMovement=Vec3.ZERO;
        // Endpoints are stored in the connector plot. Its pose may advance between
        // the block-entity tick and chunk tracking, interaction or packet creation.
        Vec3 tipLocal, publishedLocal;
        Vec3 fromLocal, toLocal;
        long received;
        public Vec3 velocity() { return velocity; }
    }
    private BpHose() {}
    public static Level root(BpConnectorBlockEntity c) {
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(c);return body==null?c.getLevel():body.getLevel();
    }
    public static Direction face(BpConnectorBlockEntity c){return PneumaticEndpointBlock.getFront(c.getBlockState());}
    public static Vec3 world(BpConnectorBlockEntity c,Vec3 local,float partial) {
        if(c.getLevel().isClientSide()) {var body=SableCompanion.INSTANCE.getContainingClient(c);return body==null?local:body.renderPose(partial).transformPosition(local);}
        var body=SableCompanion.INSTANCE.getContaining(c);return body==null?local:body.logicalPose().transformPosition(local);
    }
    public static Vec3 local(BpConnectorBlockEntity c,Vec3 world) {
        var body=SableCompanion.INSTANCE.getContaining(c);return body==null?world:body.logicalPose().transformPositionInverse(world);
    }
    public static Vec3 anchor(BpConnectorBlockEntity c,float partial){return world(c,PneumaticEndpointBlock.cablePortPosition(c,face(c)),partial);}
    public static Vec3 outward(BpConnectorBlockEntity c,float partial) {
        var p=PneumaticEndpointBlock.cablePortPosition(c,face(c));
        return world(c,p.add(Vec3.atLowerCornerOf(face(c).getNormal())),partial).subtract(world(c,p,partial)).normalize();
    }
    public static boolean visible(BpConnectorBlockEntity c) {
        return c.hoseJoined() || c.getLink(face(c))==null&&!c.hasPneumaticNeighbour(face(c));
    }
    public static BpConnectorBlockEntity peer(BpConnectorBlockEntity c) {
        var ref=c.getLink(face(c));
        if(!c.hoseJoined()||ref==null||!(c.resolve(ref) instanceof BpConnectorBlockEntity other)||!other.hoseJoined())return null;
        var reverse=other.getLink(face(other));return reverse!=null&&reverse.matches(c)?other:null;
    }
    public static Vec3 hand(Player p){return p.getEyePosition().add(p.getLookAngle().scale(.55)).add(0,-.35,0);}
    public static Vec3 rest(BpConnectorBlockEntity c,float partial) {
        double lead=Math.min(.18,c.hoseLength()*.4);
        return anchor(c,partial).add(outward(c,partial).scale(lead)).add(0,-Math.sqrt(c.hoseLength()*c.hoseLength()-lead*lead),0);
    }
    public static Vec3 head(BpConnectorBlockEntity c,float partial) {
        var other=peer(c);
        if(other!=null) return joint(c,other,partial);
        var s=c.hoseState();
        if(c.getLevel().isClientSide()&&s.toLocal!=null) {
            double t=Math.clamp((root(c).getGameTime()-s.received+partial)/4.,0,1);
            return world(c,s.fromLocal.lerp(s.toLocal,t).add(Vec3.atLowerCornerOf(c.getBlockPos())),partial);
        }
        return s.tipLocal==null?rest(c,partial):world(c,s.tipLocal,partial);
    }
    /** Both peers use the identical canonical curve; unequal lengths move the meeting point. */
    public static Vec3 joint(BpConnectorBlockEntity c,BpConnectorBlockEntity other,float partial) {
        var a=c;var b=other;
        if(c.getBlockPos().compareTo(other.getBlockPos())>0){a=other;b=c;}
        var points=new Vector3d[17];java.util.Arrays.setAll(points,i->new Vector3d());
        var start=anchor(a,partial);var end=anchor(b,partial);
        CableCurve.build(points,vec(start),vec(end),vec(outward(a,partial)),vec(outward(b,partial)),Math.max(0,a.hoseLength()+b.hoseLength()-start.distanceTo(end)));
        double wanted=CableCurve.length(points)*a.hoseLength()/(a.hoseLength()+b.hoseLength());
        for(int i=1;i<points.length;i++){double d=points[i].distance(points[i-1]);if(wanted<=d){var v=points[i-1].lerp(points[i],d<1e-9?0:wanted/d,new Vector3d());return new Vec3(v.x,v.y,v.z);}wanted-=d;}
        return end;
    }
    public static Vector3d vec(Vec3 p){return new Vector3d(p.x,p.y,p.z);}
    public static void tick(BpConnectorBlockEntity c) {
        var s=c.hoseState();var level=root(c);
        if(!visible(c)||c.hoseJoined()){if(s.holder!=null){s.holder=null;c.sync();}return;}
        Vec3 a=anchor(c,1);
        boolean reset=s.tipLocal==null||s.lastAnchor==null||s.lastAnchor.distanceToSqr(a)>16;
        if(reset){s.tipLocal=local(c,rest(c,1));s.velocity=Vec3.ZERO;s.lastMovement=Vec3.ZERO;}
        var movement=reset?Vec3.ZERO:a.subtract(s.lastAnchor);
        var acceleration=movement.subtract(s.lastMovement);s.lastMovement=movement;
        // Carry the old point with the full vehicle pose first. Relative inertia is bounded,
        // so fast translation/rotation cannot drag a world-space endpoint through its own wall.
        var carried=world(c,s.tipLocal,1);
        s.lastAnchor=a;
        var holder=s.holder==null?null:level.getPlayerByUUID(s.holder);
        boolean carryingItem = holder != null && hasHoseItem(holder);
        boolean handsEmpty = holder != null && holder.getMainHandItem().isEmpty() && holder.getOffhandItem().isEmpty();
        if(s.holder!=null&&(holder==null||!holder.isAlive()||holder.isSpectator()
                ||(!carryingItem&&!handsEmpty)||hand(holder).distanceTo(a)>c.hoseLength()+.75)) {s.holder=null;c.sync();holder=null;}
        Vec3 next;
        if(holder!=null){next=constrain(hand(holder),a,c.hoseLength());s.velocity=Vec3.ZERO;}
        else {
            if(acceleration.lengthSqr()>.25)acceleration=acceleration.normalize().scale(.5);
            s.velocity=s.velocity.scale(.9).subtract(acceleration.scale(.35)).add(0,-.0245,0);
            if(s.velocity.lengthSqr()>.04)s.velocity=s.velocity.normalize().scale(.2);
            next=constrain(carried.add(s.velocity),a,c.hoseLength());
        }
        if(next.distanceToSqr(carried)>1e-8) {
            var hit=level.clip(new ClipContext(carried,next,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if(hit.getType()!=HitResult.Type.MISS) {
                var body=SableCompanion.INSTANCE.getContaining(level,hit.getBlockPos());
                Vec3 point=body==null?hit.getLocation():body.logicalPose().transformPosition(hit.getLocation());
                next=point.add(carried.subtract(next).normalize().scale(RADIUS));s.velocity=Vec3.ZERO;
            }
        }
        var la=local(c,a);var lp=local(c,carried);var ln=local(c,constrain(next,a,c.hoseLength()));
        var out=local(c,a.add(outward(c,1))).subtract(la).normalize();
        var bounds=new AABB(la,lp).minmax(new AABB(ln,ln)).inflate(.35);
        boolean tethered = holder == null && c.rackEnabled();
        if (tethered) bounds = bounds.minmax(new AABB(c.rackAnchor(), c.rackAnchor()).inflate(.35));
        var boxes=BpHoseCollision.boxes(c,bounds);
        Vec3 resolved=BpHoseCollision.resolve(lp,ln,la,out,c.hoseLength(),boxes);
        boolean chainTaut=false;
        Vec3 chainDirection=Vec3.ZERO;
        if (tethered) {
            Vec3 rack = world(c,c.rackAnchor(),1);
            Vec3 forwardOut = outward(c,1);
            Vec3 free = resolved;
            for (int pass=0; pass<20; pass++) {
                Vec3 face = world(c,resolved,1);
                var frame = BpHoseHead.oriented(face,face.subtract(a).normalize(),forwardOut);
                Vec3 eye = BpHoseHead.collarEye(frame,rack);
                double excess = eye.distanceTo(rack) - c.chainLength();
                if (excess <= .0002) break;
                Vec3 desired = local(c,face.add(rack.subtract(eye).normalize().scale(excess)));
                Vec3 corrected = BpHoseCollision.resolve(resolved,desired,la,out,c.hoseLength(),boxes);
                if (corrected.distanceToSqr(resolved)<1e-12 || pass==19) {
                    // Outside the combined reach, the unhooked chain hangs from the bracket.
                    if (excess > .012) resolved=free;
                    break;
                }
                resolved=corrected;
            }
            Vec3 face=world(c,resolved,1);
            var frame=BpHoseHead.oriented(face,face.subtract(a).normalize(),forwardOut);
            Vec3 eye=BpHoseHead.collarEye(frame,rack);
            double chainDistance=eye.distanceTo(rack);
            if(chainDistance>=c.chainLength()-.002&&chainDistance<=c.chainLength()+.002) {
                chainTaut=true;
                chainDirection=eye.subtract(rack).normalize();
            }
        }
        next=world(c,resolved,1);
        var displacement=next.subtract(carried);s.tipLocal=resolved;
        if(holder==null) {
            if(chainTaut) {
                double outward=s.velocity.dot(chainDirection);
                if(outward>0)s.velocity=s.velocity.subtract(chainDirection.scale(outward));
                s.velocity=s.velocity.scale(.98);
            } else s.velocity=displacement.scale(.98);
        }
        if(level.getGameTime()%4==0&&(s.publishedLocal==null||s.publishedLocal.distanceToSqr(resolved)>.000025)) {
            s.publishedLocal=resolved;
            c.getLevel().sendBlockUpdated(c.getBlockPos(),c.getBlockState(),c.getBlockState(),2);
        }
    }
    private static Vec3 constrain(Vec3 p,Vec3 a,double length){var d=p.subtract(a);return d.lengthSqr()>length*length?a.add(d.normalize().scale(length)):p;}
    public static void writeRuntime(BpConnectorBlockEntity c,CompoundTag tag) {
        var s=c.hoseState();if(s.holder!=null)tag.putUUID("hose_holder",s.holder);
        var tip=!c.hoseJoined()&&s.tipLocal!=null?s.tipLocal:local(c,head(c,1));
        var point=tip.subtract(Vec3.atLowerCornerOf(c.getBlockPos()));
        tag.putDouble("hose_tip_x",point.x);tag.putDouble("hose_tip_y",point.y);tag.putDouble("hose_tip_z",point.z);
    }
    public static void readRuntime(BpConnectorBlockEntity c,CompoundTag tag) {
        if(c.getLevel()==null||!c.getLevel().isClientSide())return;
        var s=c.hoseState();s.holder=tag.hasUUID("hose_holder")?tag.getUUID("hose_holder"):null;
        if(!tag.contains("hose_tip_x"))return;
        var next=new Vec3(tag.getDouble("hose_tip_x"),tag.getDouble("hose_tip_y"),tag.getDouble("hose_tip_z"));
        if(!Double.isFinite(next.lengthSqr())||next.lengthSqr()>100)return;
        double t=Math.clamp((root(c).getGameTime()-s.received)/4.,0,1);
        s.fromLocal=s.toLocal==null?next:s.fromLocal.lerp(s.toLocal,t);s.toLocal=next;s.received=root(c).getGameTime();
    }
    public static BpConnectorBlockEntity held(Player player) {
        for(var c:PneumaticLinkManager.getBpConnectors(player.level()))if(root(c)==player.level()&&player.getUUID().equals(c.hoseState().holder))return c;
        return null;
    }
    public static void detach(BpConnectorBlockEntity c) {
        if(!c.hoseJoined())return;
        var s=c.hoseState();s.tipLocal=local(c,head(c,1));s.publishedLocal=s.tipLocal;s.lastAnchor=anchor(c,1);s.velocity=Vec3.ZERO;s.lastMovement=Vec3.ZERO;
    }
    public static void drop(Player player){var c=held(player);if(c!=null){c.hoseState().holder=null;c.sync();}}
    /** A hose item may be held while the player is joining two heads. */
    private static boolean hasHoseItem(Player player) {
        return ModItems.isHose(player.getMainHandItem()) || ModItems.isHose(player.getOffhandItem());
    }
    public static boolean takeOrJoin(Player player,BpConnectorBlockEntity target) {
        boolean handsEmpty=player.getMainHandItem().isEmpty()&&player.getOffhandItem().isEmpty();
        if((!handsEmpty&&!hasHoseItem(player))||!visible(target)||target.getLink(face(target))!=null)return false;
        var s=target.hoseState();if(s.holder!=null&&!s.holder.equals(player.getUUID()))return false;
        var held=held(player);
        if(held==target){drop(player);return true;}
        if(held==null){s.holder=player.getUUID();target.sync();return true;}
        if(!root(held).mayInteract(player,held.getBlockPos())||root(held)!=root(target)||anchor(held,1).distanceTo(anchor(target,1))>held.hoseLength()+target.hoseLength())return false;
        double distance=Math.max(.25,anchor(held,1).distanceTo(anchor(target,1)));
        held.hoseState().holder=null;held.setHoseJoined(true);target.setHoseJoined(true);
        var a=held.endpointReference();var b=target.endpointReference();
        held.setLink(face(held),new cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity.EndpointReference(b.pos(),b.subLevelId(),distance,false,false));
        target.setLink(face(target),new cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity.EndpointReference(a.pos(),a.subLevelId(),distance,false,false));
        return true;
    }
    public static AABB headBox(BpConnectorBlockEntity c,float partial){return BpHoseHead.bounds(c,partial);}
    public static AABB serverPickBox(BpConnectorBlockEntity c){var box=headBox(c,1);var old=c.hoseState().publishedLocal;return (old==null||c.hoseJoined()?box:box.minmax(box.move(world(c,old,1).subtract(head(c,1))))).inflate(.04);}
}
