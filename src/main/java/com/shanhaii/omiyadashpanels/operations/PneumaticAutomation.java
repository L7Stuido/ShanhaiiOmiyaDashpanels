package com.shanhaii.omiyadashpanels.operations;

import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity.EndpointReference;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.Direction;

/** Typed RailBrakes endpoint API. Pressure calculation and hose persistence remain RailBrakes-owned. */
public final class PneumaticAutomation {
    private PneumaticAutomation() { }
    private static BpConnectorBlockEntity connector(VehicleEnds.End end) {
        var be=end.equipment(end.config().bp);
        if(!(be instanceof BpConnectorBlockEntity connector)||be.isRemoved())
            throw new IllegalArgumentException("BP 接口未加载或不在同一物理体");
        return connector;
    }
    private static Direction face(BpConnectorBlockEntity be){return PneumaticEndpointBlock.getFront(be.getBlockState());}
    private static EndpointReference link(BpConnectorBlockEntity be){return be.getLink(face(be));}
    private static boolean matches(EndpointReference ref,BpConnectorBlockEntity be){return ref!=null&&ref.matches(be);}
    // Preserve the public checked-exception contract for callers of the earlier reflective API.
    public static boolean paired(VehicleEnds.End a,VehicleEnds.End b)throws ReflectiveOperationException{
        var x=connector(a);var y=connector(b);return matches(link(x),y)&&matches(link(y),x);
    }
    public static boolean occupied(VehicleEnds.End a,VehicleEnds.End b)throws ReflectiveOperationException{
        var x=connector(a);var y=connector(b);return link(x)!=null&&!matches(link(x),y)||link(y)!=null&&!matches(link(y),x);
    }
    static boolean open(VehicleEnds.End end){return connector(end).isValveOpen();}
    public static boolean valve(VehicleEnds.End end,boolean open)throws ReflectiveOperationException{
        var be=connector(end);
        if(be.isValveOpen()!=open)be.getLevel().setBlock(be.getBlockPos(),be.getBlockState().setValue(BpConnectorBlock.OPEN,open),3);
        return be.isValveOpen()==open;
    }
    public static void connect(VehicleEnds.End a,VehicleEnds.End b)throws ReflectiveOperationException{
        if(paired(a,b))return;
        if(occupied(a,b))throw new IllegalStateException("风管接口已占用");
        var x=connector(a);var y=connector(b);
        if(x.isValveOpen()||y.isValveOpen())throw new IllegalStateException("连管前必须关闭两侧塞门");
        double length=Math.max(1,Sable.HELPER.projectOutOfSubLevel(a.level(),x.getBlockPos().getCenter())
                .distanceTo(Sable.HELPER.projectOutOfSubLevel(b.level(),y.getBlockPos().getCenter())));
        if(length>8)throw new IllegalStateException("风管接口距离超过 8 m");
        x.setLink(face(x),new EndpointReference(y.getBlockPos(),b.body(),length,false));
        y.setLink(face(y),new EndpointReference(x.getBlockPos(),a.body(),length,false));
    }
    public static void disconnect(VehicleEnds.End a,VehicleEnds.End b)throws ReflectiveOperationException{
        if(occupied(a,b))throw new IllegalStateException("风管接口属于其他连接");
        var x=connector(a);var y=connector(b);
        // Check both ends before changing either one.
        if(x.isValveOpen()||y.isValveOpen())throw new IllegalStateException("断管前必须关闭两侧塞门");
        PneumaticLinkManager.cutAt(x,face(x));PneumaticLinkManager.cutAt(y,face(y));
    }
}
