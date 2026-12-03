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
    public boolean secured(VehicleEnds.End a,VehicleEnds.End b){return paired(a,b)&&(coupler(a).hasCouplerJoint()||coupler(b).hasCouplerJoint());}
    public boolean paired(VehicleEnds.End a,VehicleEnds.End b){var x=coupler(a);var y=coupler(b);return y.getBlockPos().equals(x.getPartner())&&x.getBlockPos().equals(y.getPartner());}
    public boolean occupied(VehicleEnds.End a,VehicleEnds.End b){var x=coupler(a);var y=coupler(b);return x.getPartner()!=null&&!x.getPartner().equals(y.getBlockPos())||y.getPartner()!=null&&!y.getPartner().equals(x.getBlockPos());}
    public void prepare(VehicleEnds.End a,VehicleEnds.End b){prepare(coupler(a));prepare(coupler(b));}
    private void prepare(AutomaticCouplerBlockEntity end){
        ((CouplerInhibit)end).sorr$inhibit(false);
        if(end.getPartner()==null && !end.isPowered() && end.getCouplerType()==SimurailCouplers.KNUCKLE)
            ElectricCouplerCompat.openTongue(end);
    }
    public void detach(VehicleEnds.End a,VehicleEnds.End b){var x=coupler(a);var y=coupler(b);if(occupied(a,b))throw new IllegalStateException("机械车钩已与其他车辆相连");
        ((CouplerInhibit)x).sorr$inhibit(true);((CouplerInhibit)y).sorr$inhibit(true);x.removeGangwayPartner();if(x.getPartner()!=null)x.removeCouplerPartner();if(y.getPartner()!=null)y.removeCouplerPartner();x.removeCouplerJoint();y.removeCouplerJoint();}
    public Vec3 approachDirection(VehicleEnds.End a,VehicleEnds.End b){return world(b).subtract(world(a)).normalize();}
    public double distance(VehicleEnds.End a,VehicleEnds.End b){return world(a).distanceTo(world(b));}
    private Vec3 world(VehicleEnds.End e){var c=coupler(e);var v=c.getCouplerEndPos(new Vector3d());return Sable.HELPER.projectOutOfSubLevel(e.level(),new Vec3(v.x,v.y,v.z));}
}
