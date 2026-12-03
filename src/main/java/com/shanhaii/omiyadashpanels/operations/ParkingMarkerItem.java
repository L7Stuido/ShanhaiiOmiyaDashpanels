package com.shanhaii.omiyadashpanels.operations;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.ITrackBlock;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import java.util.*;

public final class ParkingMarkerItem extends Item {
    public ParkingMarkerItem(Properties properties){super(properties.stacksTo(1));}
    @Override public InteractionResult useOn(UseOnContext context) {
        var player=context.getPlayer();if(player==null||!player.mayBuild())return InteractionResult.FAIL;
        if(!(context.getLevel().getBlockState(context.getClickedPos()).getBlock() instanceof ITrackBlock))return InteractionResult.PASS;
        if(!(context.getLevel() instanceof ServerLevel level))return InteractionResult.SUCCESS;
        Vec3 target=context.getClickLocation();var data=ParkingMarkers.get(level.getServer());
        if(player.isShiftKeyDown()) {
            var nearest=data.all().stream().filter(m->m.dimension().equals(level.dimension().location().toString())&&m.world().distanceToSqr(target)<4)
                    .min(Comparator.comparingDouble(m->m.world().distanceToSqr(target))).orElse(null);
            if(nearest!=null){data.remove(nearest.id());MarkerPackets.broadcast(level.getServer());player.displayClientMessage(Component.literal("已移除停车标 "+nearest.name()),true);}
            return InteractionResult.SUCCESS;
        }
        TrackEdge best=null;TrackGraph bestGraph=null;double fraction=0,distance=4;Set<String> visited=new HashSet<>();
        for(var graph:Create.RAILWAYS.trackNetworks.values())for(var location:graph.getNodes()) {
            if(!level.dimension().equals(location.getDimension()))continue;
            var node=graph.locateNode(location);if(node==null)continue;
            for(var edge:graph.getConnectionsFrom(node).values()) {
                if(!visited.add(RailIds.edge(edge))||edge.isInterDimensional())continue;
                int count=Math.clamp((int)Math.ceil(edge.getLength()*4),8,2048);
                for(int i=0;i<=count;i++){double f=(double)i/count;double d=edge.getPosition(graph,f).distanceToSqr(target);if(d<distance){distance=d;best=edge;bestGraph=graph;fraction=f;}}
            }
        }
        if(best==null){player.displayClientMessage(Component.literal("该轨道尚未加入有效轨道图"),true);return InteractionResult.FAIL;}
        var tangent=best.getPosition(bestGraph,Math.min(1,fraction+.01)).subtract(best.getPosition(bestGraph,Math.max(0,fraction-.01)));
        String from=RailIds.node(best.node1);double position=fraction;
        if(tangent.dot(player.getLookAngle())<0){from=RailIds.node(best.node2);position=1-fraction;}
        Vec3 point=best.getPosition(bestGraph,fraction);
        String id=RailIds.edge(best);
        if(data.all().stream().anyMatch(m->m.edgeId().equals(id)&&m.world().distanceToSqr(point)<.25)) {
            player.displayClientMessage(Component.literal("此处已有停车标，Shift 右键可移除"),true);return InteractionResult.FAIL;
        }
        var marker=new ParkingMarkers.Marker(UUID.randomUUID(),"P"+(data.all().size()+1),level.dimension().location().toString(),id,from,position,point);
        data.put(marker);MarkerPackets.broadcast(level.getServer());player.displayClientMessage(Component.literal("已设置停车标 "+marker.name()+"（沿视线方向行驶时有效）"),true);
        return InteractionResult.SUCCESS;
    }
}
