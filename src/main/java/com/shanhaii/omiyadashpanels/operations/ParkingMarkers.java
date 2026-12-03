package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.Gson;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Infrastructure belongs to the world, never to a vehicle blueprint. Edge identities survive graph merges. */
public final class ParkingMarkers extends SavedData {
    public record Marker(UUID id,String name,String dimension,String edgeId,String fromNodeId,double position,Vec3 world,String purpose,UUID stationId,UUID trackId) {
        public Marker(UUID id,String name,String dimension,String edgeId,String fromNodeId,double position,Vec3 world){this(id,name,dimension,edgeId,fromNodeId,position,world,"停车",null,null);}
        public Marker {purpose=purpose==null||purpose.isBlank()?"停车":purpose.strip();if(purpose.length()>64)throw new IllegalArgumentException("用途过长");}
    }
    private static final Gson GSON=new Gson();
    private final Map<UUID,Marker> markers=new LinkedHashMap<>();
    public static ParkingMarkers get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(ParkingMarkers::new,ParkingMarkers::load),"reverser_addon_parking_markers");}
    public Collection<Marker> all(){return List.copyOf(markers.values());}
    public Marker get(UUID id){return markers.get(id);}
    public void put(Marker marker){if(markers.size()>=4096&&!markers.containsKey(marker.id))throw new IllegalArgumentException("停车标数量已达上限");markers.put(marker.id,marker);setDirty();}
    public void remove(UUID id){if(markers.remove(id)!=null)setDirty();}
    public com.google.gson.JsonArray snapshot(){return GSON.toJsonTree(all()).getAsJsonArray();}
    public void edit(UUID id,String name,boolean reverse,double fraction){
        var old=markers.get(id);if(old==null)throw new IllegalArgumentException("停车标不存在");
        edit(id,name,reverse,fraction,old.purpose,old.stationId,old.trackId,null);
    }
    public void edit(UUID id,String name,boolean reverse,double fraction,String purpose,UUID stationId,UUID trackId,jp.omiyalab.omiyasignals.data.DispatchSavedData data){
        var old=markers.get(id);if(old==null)throw new IllegalArgumentException("停车标不存在");
        if(name==null||name.isBlank()||name.length()>64||!Double.isFinite(fraction)||fraction<0||fraction>1)throw new IllegalArgumentException("停车标名称或轨道内位置无效");
        if(trackId!=null&&stationId==null)throw new IllegalArgumentException("股道必须属于所选站点");
        if(data!=null&&stationId!=null){var station=data.getStation(stationId);if(station==null||!station.dimension().equals(old.dimension)||trackId!=null&&station.tracks().stream().noneMatch(t->t.id().equals(trackId)&&t.edgeIds().contains(old.edgeId)))throw new IllegalArgumentException("站点/股道不存在或不包含该停车标轨道");}
        for(var graph:com.simibubi.create.Create.RAILWAYS.trackNetworks.values())for(var location:graph.getNodes()){
            var node=graph.locateNode(location);if(node==null)continue;
            for(var edge:graph.getConnectionsFrom(node).values())if(jp.omiyalab.omiyasignals.rail.RailIds.edge(edge).equals(old.edgeId)&&jp.omiyalab.omiyasignals.rail.RailIds.node(edge.node1).equals(old.fromNodeId)){
                String from=reverse?jp.omiyalab.omiyasignals.rail.RailIds.node(edge.node2):old.fromNodeId;
                put(new Marker(id,name.strip(),old.dimension,old.edgeId,from,reverse?1-fraction:fraction,edge.getPosition(graph,fraction),purpose,stationId,trackId));return;
            }
        }
        throw new IllegalArgumentException("停车标所在轨道已改变，请重新放置");
    }
    public void rename(UUID id,String name){var old=markers.get(id);if(old==null)throw new IllegalArgumentException("停车标不存在");if(name==null||name.isBlank()||name.length()>64)throw new IllegalArgumentException("停车标名称无效");put(new Marker(id,name.trim(),old.dimension,old.edgeId,old.fromNodeId,old.position,old.world,old.purpose,old.stationId,old.trackId));}
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){var list=new ListTag();markers.values().forEach(m->list.add(StringTag.valueOf(GSON.toJson(m))));tag.put("markers",list);return tag;}
    public static ParkingMarkers load(CompoundTag tag,HolderLookup.Provider provider){var result=new ParkingMarkers();for(Tag value:tag.getList("markers",Tag.TAG_STRING)){var m=GSON.fromJson(value.getAsString(),Marker.class);result.markers.put(m.id,m);}return result;}
}
