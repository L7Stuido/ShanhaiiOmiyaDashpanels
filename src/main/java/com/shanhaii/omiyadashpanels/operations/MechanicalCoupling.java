package com.shanhaii.omiyadashpanels.operations;

/** Optional mechanical contract. No loaded body or a missing adapter means a suspended operation. */
public interface MechanicalCoupling {
    boolean bothElectric(VehicleEnds.End a,VehicleEnds.End b);
    boolean conducting(VehicleEnds.End a,VehicleEnds.End b);
    boolean secured(VehicleEnds.End a,VehicleEnds.End b);
    boolean paired(VehicleEnds.End a,VehicleEnds.End b);
    boolean occupied(VehicleEnds.End a,VehicleEnds.End b);
    void prepare(VehicleEnds.End a,VehicleEnds.End b);
    void detach(VehicleEnds.End a,VehicleEnds.End b);
    net.minecraft.world.phys.Vec3 approachDirection(VehicleEnds.End a,VehicleEnds.End b);
    double distance(VehicleEnds.End a,VehicleEnds.End b);
    static MechanicalCoupling get(){return Holder.INSTANCE;}
    final class Holder {
        static final MechanicalCoupling INSTANCE=load();
        private static MechanicalCoupling load(){if(!net.neoforged.fml.ModList.get().isLoaded("simurail"))return null;try{return (MechanicalCoupling)Class.forName("com.shanhaii.omiyadashpanels.operations.SimurailMechanicalCoupling").getConstructor().newInstance();}
            catch(ReflectiveOperationException|LinkageError absent){return null;}}
    }
}
