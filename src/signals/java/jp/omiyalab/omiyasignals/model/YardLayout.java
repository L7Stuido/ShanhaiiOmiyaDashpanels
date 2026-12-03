package jp.omiyalab.omiyasignals.model;

import java.util.*;
import com.google.gson.JsonObject;

/** Logical grid coordinates survive window resizing and other dispatchers' sessions. */
public record YardLayout(int revision, Map<String,Integer> lanes, Map<String,Integer> nodes, Map<String,List<String>> straight) {
    public static final YardLayout EMPTY=new YardLayout(0,Map.of(),Map.of(),Map.of());
    public static YardLayout parse(JsonObject obj,int revision){
        Map<String,Integer> lanes=offsets(obj,"lanes"),nodes=offsets(obj,"nodes");
        Map<String,List<String>> straight=new HashMap<>();
        var pairs=obj.getAsJsonObject("straight");
        for(var entry:pairs.entrySet()){
            var pair=entry.getValue().getAsJsonArray();
            if(pair.size()!=2)throw new IllegalArgumentException("直股须选两条岔肢");
            String node=entry.getKey(),a=pair.get(0).getAsString(),b=pair.get(1).getAsString();
            if(a.equals(b)||a.length()>512||b.length()>512||!incident(a,node)||!incident(b,node))throw new IllegalArgumentException("直股与道岔不匹配");
            straight.put(node,List.of(a,b));
        }
        return new YardLayout(revision,lanes,nodes,Map.copyOf(straight));
    }
    private static boolean incident(String edge,String node){return edge.startsWith(node+"~")||edge.endsWith("~"+node);}
    private static Map<String,Integer> offsets(JsonObject obj,String name){
        Map<String,Integer> result=new HashMap<>();
        for(var entry:obj.getAsJsonObject(name).entrySet()){
            int v=entry.getValue().getAsBigDecimal().intValueExact();
            if(entry.getKey().length()>512||Math.abs((long)v)>4096)throw new IllegalArgumentException("站场图坐标超出范围");
            result.put(entry.getKey(),v);
        }
        return Map.copyOf(result);
    }
}
