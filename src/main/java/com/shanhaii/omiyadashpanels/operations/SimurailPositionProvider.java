package com.shanhaii.omiyadashpanels.operations;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Uses the actual axle attachment. Nearby parallel lines can never be selected by proximity. */
public final class SimurailPositionProvider implements RailPosition.Provider {
    @Override public RailPosition sample(ServerLevel level,BlockPos panel,Direction facing,double frontOffset) {
        var body=Sable.HELPER.getContaining(level,panel);if(body==null||body.isRemoved()||body.getPlot()==null)return null;
        PhysicsBogeyBlockEntity nearest=null;double distance=Double.POSITIVE_INFINITY;
        for(var actor:body.getPlot().getBlockEntityActors())if(actor instanceof PhysicsBogeyBlockEntity bogey&&!bogey.isRemoved()) {
            double d=bogey.getBlockPos().distSqr(panel);if(d<distance){nearest=bogey;distance=d;}
        }
        if(nearest==null)return null;
        var axle=nearest.getAxle(true);var point=axle.getTrackPoint();var graph=axle.getTrackGraph();
        if(point==null||point.edge==null||graph==null||point.node1==null||point.node2==null)return null;
        var edge=graph.getConnectionsFrom(point.node1).get(point.node2);if(edge==null)return null;
        Vec3 origin=Sable.HELPER.projectOutOfSubLevel(level,Vec3.atCenterOf(panel));
        Vec3 forward=Sable.HELPER.projectOutOfSubLevel(level,Vec3.atCenterOf(panel).add(Vec3.atLowerCornerOf(facing.getNormal()))).subtract(origin).normalize();
        Vec3 tangent=edge.getPosition(graph,Math.min(1,point.position/edge.getLength()+.01)).subtract(edge.getPosition(graph,Math.max(0,point.position/edge.getLength()-.01))).normalize();
        double position=point.position;
        if(tangent.dot(forward)<0){edge=graph.getConnectionsFrom(point.node2).get(point.node1);position=point.edge.getLength()-position;tangent=tangent.scale(-1);}
        if(edge==null)return null;
        double speed=Sable.HELPER.getVelocity(level,body,Vec3.atCenterOf(panel)).dot(tangent);
        var projected=new RailPosition(body.getUniqueId(),graph,edge,position+tangent.dot(origin.subtract(point.getPosition(graph)))+frontOffset,speed);
        if(projected.position()>=0 && projected.position()<=edge.getLength())return projected;
        // The panel can cross a graph node before or after the leading axle. Move its
        // projected coordinate onto the actual connected track, respecting turnout settings.
        boolean backwards=projected.position()<0;
        var facingOffset=backwards?TrackPath.reversed(projected):projected;
        if(facingOffset==null)return null;
        var scan=TrackPath.forward(facingOffset,0,jp.omiyalab.omiyasignals.data.DispatchSavedData.get(level.getServer()));
        for(var segment:scan.segments()){
            double along=-segment.startDistance();
            if(along<0 || along>segment.edge().getLength())continue;
            var result=new RailPosition(body.getUniqueId(),graph,segment.edge(),along,facingOffset.speed());
            return backwards?TrackPath.reversed(result):result;
        }
        return null;
    }
}
