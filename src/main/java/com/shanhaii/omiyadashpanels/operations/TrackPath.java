package com.shanhaii.omiyadashpanels.operations;

import com.simibubi.create.content.trains.graph.TrackEdge;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import java.util.*;

public final class TrackPath {
    public record Segment(TrackEdge edge,double startDistance) {
        public String id(){return RailIds.edge(edge);}
        public String from(){return RailIds.node(edge.node1);}
        public double distance(double fraction,String from){return startDistance+(from().equals(from)?fraction:1-fraction)*edge.getLength();}
    }
    public record Scan(List<Segment> segments,boolean ambiguous) {}
    public static Scan forward(RailPosition position,double maximum,DispatchSavedData signals) {
        List<Segment> result=new ArrayList<>();Set<String> visited=new HashSet<>();
        TrackEdge edge=position.edge();double start=-position.position();
        while(edge!=null&&start<=maximum&&result.size()<2048) {
            String id=RailIds.edge(edge);if(!visited.add(id+":"+RailIds.node(edge.node1)))break;
            result.add(new Segment(edge,start));start+=edge.getLength();if(start>maximum)break;
            var current=edge;var choices=position.graph().getConnectionsFrom(edge.node2).entrySet().stream()
                    .filter(e->e.getKey()!=current.node1&&current.canTravelTo(e.getValue())).toList();
            String selected=signals.getSwitchRoute(RailIds.node(edge.node2));
            if(selected!=null)choices=choices.stream().filter(e->RailIds.route(id,RailIds.edge(e.getValue())).equals(selected)).toList();
            if(choices.size()>1)return new Scan(List.copyOf(result),true);
            edge=choices.isEmpty()?null:choices.getFirst().getValue();
        }
        return new Scan(List.copyOf(result),false);
    }
    public static RailPosition reversed(RailPosition p) {
        var reverse=p.graph().getConnectionsFrom(p.edge().node2).get(p.edge().node1);
        return reverse==null?null:new RailPosition(p.vehicle(),p.graph(),reverse,p.edge().getLength()-p.position(),-p.speed());
    }
    public static Double distance(Scan scan,String edgeId,String from,double fraction,boolean requireDirection) {
        for(var segment:scan.segments)if(segment.id().equals(edgeId)&&(!requireDirection||segment.from().equals(from)))return segment.distance(fraction,from);
        return null;
    }
}
