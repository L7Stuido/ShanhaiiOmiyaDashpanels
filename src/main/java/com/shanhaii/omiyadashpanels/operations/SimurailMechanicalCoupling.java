package com.shanhaii.omiyadashpanels.operations;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import dev.ryanhcode.sable.Sable;
import com.shanhaii.dashpanels.reverser.compat.ElectricCouplerCompat;
import com.crystaelix.simurail.content.SimurailCouplers;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class SimurailMechanicalCoupling implements MechanicalCoupling {
    private AutomaticCouplerBlockEntity coupler(VehicleEnds.End end){if(end.equipment(end.config().coupler) instanceof AutomaticCouplerBlockEntity c)return c;throw new IllegalArgumentException("车辆端部的机械车钩未加载或不在同一物理体");}
    public boolean bothElectric(VehicleEnds.End a,VehicleEnds.End b){
        return ElectricCouplerCompat.equipped(coupler(a)) && ElectricCouplerCompat.equipped(coupler(b));
    }
    public boolean conducting(VehicleEnds.End a,VehicleEnds.End b){
        return ElectricCouplerCompat.connected(coupler(a),coupler(b));
    }
    public boolean secured(VehicleEnds.End a,VehicleEnds.End b){return physicallyConnected(coupler(a), coupler(b));}
    public static boolean pointsTo(AutomaticCouplerBlockEntity from, AutomaticCouplerBlockEntity to) {
        var body = Sable.HELPER.getContaining(to);
        return to.getBlockPos().equals(from.getCouplerPartner())
                && java.util.Objects.equals(body == null ? null : body.getUniqueId(), from.getCouplerPartnerSubLevelID());
    }
    public static boolean physicallyConnected(AutomaticCouplerBlockEntity a, AutomaticCouplerBlockEntity b) {
        return pointsTo(a, b) && pointsTo(b, a) && (a.hasCouplerJoint() || b.hasCouplerJoint());
    }
    public boolean paired(VehicleEnds.End a,VehicleEnds.End b) {
        var x = coupler(a);
        var y = coupler(b);
        return pointsTo(x, y) && pointsTo(y, x);
    }
    public boolean occupied(VehicleEnds.End a,VehicleEnds.End b) {
        var x = coupler(a);
        var y = coupler(b);
        return x.hasCouplerPartner() && !pointsTo(x, y) || y.hasCouplerPartner() && !pointsTo(y, x);
    }
    public void prepare(VehicleEnds.End a,VehicleEnds.End b){prepare(coupler(a));prepare(coupler(b));}
    private void prepare(AutomaticCouplerBlockEntity end){
        ((CouplerInhibit)end).sorr$inhibit(false);
        // OSP includes the latch state in canCouplerConnect(). Opening the
        // tongue is preparation; native partner search still owns acceptance
        // and clears the disconnect hold only after separation.
        if(!end.hasCouplerPartner() && !end.isPowered() && end.getCouplerType()==SimurailCouplers.KNUCKLE)
            ElectricCouplerCompat.openTongue(end);
    }
    public void detach(VehicleEnds.End a,VehicleEnds.End b){var x=coupler(a);var y=coupler(b);if(occupied(a,b))throw new IllegalStateException("机械车钩已与其他车辆相连");
        ((CouplerInhibit)x).sorr$inhibit(true);((CouplerInhibit)y).sorr$inhibit(true);x.removeGangwayPartner();if(x.getCouplerPartner()!=null)x.removeCouplerPartner();if(y.getCouplerPartner()!=null)y.removeCouplerPartner();x.removeCouplerJoint();y.removeCouplerJoint();}
    public Vec3 approachDirection(VehicleEnds.End a,VehicleEnds.End b){return world(b).subtract(world(a)).normalize();}
    public double distance(VehicleEnds.End a,VehicleEnds.End b){return world(a).distanceTo(world(b));}
    private Vec3 world(VehicleEnds.End e){var c=coupler(e);var v=c.getCouplerEndPos(new Vector3d());return Sable.HELPER.projectOutOfSubLevel(e.level(),new Vec3(v.x,v.y,v.z));}
}
