package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.*;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.Create;
import jp.omiyalab.omiyasignals.rail.RailIds;
import java.util.*;

/** Estimate running time in physical seconds, then convert to operating-clock seconds. */
public final class TimetableTiming {
    private TimetableTiming() {}
    private record Point(TrackEdge edge,double position,boolean stop,boolean reverse,double limit,long dwell) {}
    public static JsonObject estimate(JsonObject request,double rate) {
        var raw=request.getAsJsonArray("steps");
        if(raw==null || raw.isEmpty()) throw new IllegalArgumentException("路径须包含至少 1 个点");
        double accel=positive(request,"acceleration"), brake=positive(request,"deceleration");
        double maxSpeed=positive(request,"maxKmh")/3.6;
        Map<String,TrackEdge> edges=new HashMap<>();
        for(var graph:Create.RAILWAYS.trackNetworks.values()) for(var location:graph.getNodes()){
            var node=graph.locateNode(location);
            if(node!=null) for(var edge:graph.getConnectionsFrom(node).values())
                edges.put(RailIds.edge(edge)+"|"+RailIds.node(node),edge);
        }
        List<Point> points=new ArrayList<>();
        for(var item:raw){
            var s=item.getAsJsonObject();
            var edge=edges.get(s.get("edgeId").getAsString()+"|"+s.get("fromNodeId").getAsString());
            double position=s.get("position").getAsDouble();
            long dwell=s.get("minimumDwell").getAsLong();
            if(edge==null || !Double.isFinite(position)||position<0||position>1 || dwell<0||dwell>86400)
                throw new IllegalArgumentException("轨道位置或停站时间无效");
            String action=s.get("action").getAsString();
            points.add(new Point(edge,position,!"PASS".equals(action),"REVERSE".equals(action),
                    Math.min(maxSpeed,positive(s,"speedLimit")/3.6),dwell));
        }
        int n=points.size();
        double[] distance=new double[n], limit=new double[n], velocity=new double[n];
        for(int i=1;i<n;i++){
            var a=points.get(i-1);var b=points.get(i);
            var start=a.reverse?a.edge.node2:a.edge.node1;
            double pos=a.reverse?1-a.position:a.position;
            if(RailIds.edge(a.edge).equals(RailIds.edge(b.edge)) && start==b.edge.node1)
                distance[i]=(b.position-pos)*a.edge.getLength();
            else {
                if ((a.reverse?a.edge.node1:a.edge.node2)!=b.edge.node1)
                    throw new IllegalArgumentException("路径不连续，请补齐中间轨道点");
                distance[i]=(1-pos)*a.edge.getLength()+b.position*b.edge.getLength();
            }
            if(distance[i]<-.001)throw new IllegalArgumentException("路径方向与作业点顺序不一致");
            distance[i]=Math.max(0,distance[i]);limit[i]=Math.min(a.limit,b.limit);
            velocity[i]=b.stop?0:Math.min(limit[i],Math.sqrt(velocity[i-1]*velocity[i-1]+2*accel*distance[i]));
        }
        for(int i=n-2;i>=0;i--) velocity[i]=Math.min(velocity[i],Math.min(limit[i+1],
                Math.sqrt(velocity[i+1]*velocity[i+1]+2*brake*distance[i+1])));
        var times=new JsonArray();long time=0;
        for(int i=0;i<n;i++){
            if(i>0){
                double u=velocity[i-1], v=velocity[i], d=distance[i];
                double peak=Math.min(limit[i],Math.sqrt((2*d+u*u/accel+v*v/brake)/(1/accel+1/brake)));
                double cruise=Math.max(0,d-(peak*peak-u*u)/(2*accel)-(peak*peak-v*v)/(2*brake));
                double seconds=(peak-u)/accel+(peak-v)/brake+(peak>0?cruise/peak:0);
                time+=(long)Math.ceil(seconds*rate);
            }
            var t=new JsonObject();t.addProperty("arrival",time);time+=points.get(i).dwell;t.addProperty("departure",time);
            if(time>604800) throw new IllegalArgumentException("建议运行时长超过七个运营日");
            times.add(t);
        }
        var result=new JsonObject();result.add("times",times);return result;
    }
    private static double positive(JsonObject obj,String key) {
        double n=obj.get(key).getAsDouble();
        if(!Double.isFinite(n)||n<=0)throw new IllegalArgumentException("车辆性能与限速须为正数");
        return n;
    }
}
