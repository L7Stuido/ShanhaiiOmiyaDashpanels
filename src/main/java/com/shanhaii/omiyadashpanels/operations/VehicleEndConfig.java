package com.shanhaii.omiyadashpanels.operations;

import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** All equipment offsets are block offsets from the socket panel, not visual offsets. */
public final class VehicleEndConfig {
    public final BooleanValue enabled;
    public final Vec3Value coupler,bp,air,supplies;
    public final StringValue brake;
    public VehicleEndConfig(String prefix){
        enabled=new BooleanValue(prefix+"_automatic",false);
        coupler=new Vec3Value(prefix+"_coupler",Vec3.ZERO);bp=new Vec3Value(prefix+"_bp",Vec3.ZERO);
        air=new Vec3Value(prefix+"_air",Vec3.ZERO);supplies=new Vec3Value(prefix+"_supplies",Vec3.ZERO);
        brake=new StringValue(prefix+"_brake","");
    }
    public void add(ModuleConfig.Builder b){b.add(enabled);b.add(coupler);b.add(bp);b.add(air);b.add(supplies);b.add(brake);}
    public static BlockPos offset(Vec3 value){
        if(!Double.isFinite(value.x)||!Double.isFinite(value.y)||!Double.isFinite(value.z)||Math.abs(value.x)>128||Math.abs(value.y)>128||Math.abs(value.z)>128
            ||value.x!=Math.rint(value.x)||value.y!=Math.rint(value.y)||value.z!=Math.rint(value.z))throw new IllegalArgumentException("车辆端部设备偏移须为 ±128 格内的整数");
        return BlockPos.containing(value);
    }
}
