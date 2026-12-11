package jp.omiyalab.omiyasignals.api;

import java.nio.charset.StandardCharsets;
import java.util.*;
import com.google.gson.*;
import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService.TrackSegmentView;
import net.minecraft.server.MinecraftServer;

/** Fixed passenger signs. Call on the logical server thread. Returned JSON is detached. */
public final class StationSigns {
    private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private StationSigns() {}

    public static JsonObject snapshotV1(MinecraftServer server, UUID stationId) {
        if (!server.isSameThread()) throw new IllegalStateException("StationSigns requires the server thread");
        var service = OmiyaEvents.snapshotsFor(server);
        return snapshot(DispatchSavedData.get(server),stationId,service==null?Map.of():service.signRails());
    }

    public static JsonObject candidatesV1(MinecraftServer server,String dimension,double x,double y,double z,double radius) {
        if (!server.isSameThread()) throw new IllegalStateException("StationSigns requires the server thread");
        var service=OmiyaEvents.snapshotsFor(server);
        return candidates(DispatchSavedData.get(server),service==null?Map.of():service.signRails(),dimension,x,y,z,radius);
    }

    private record Candidate(UUID stationId, UUID faceId, UUID lineId, UUID trackId, Double distance,
                             List<String> missingFields) {}
    static JsonObject candidates(DispatchSavedData data,Map<String,List<TrackSegmentView>> rails,String dimension,
                                 double x,double y,double z,double radius){
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Double.isFinite(radius)||radius<0)
            throw new IllegalArgumentException("Coordinates and radius must be finite, radius >= 0");
        var matches=new ArrayList<Candidate>();
        for(var st:data.stations()){
            if(!st.dimension().equals(dimension))continue;
            boolean inside=st.coversSegment(x,z,x,z);
            Map<UUID,Double> distances=new HashMap<>();
            for(var track:st.tracks()){
                var geo=PlatformGeometry.of(dimension,track,rails);
                double distance=Double.POSITIVE_INFINITY;
                for(var range:geo.ranges())for(int i=1;i<range.points().size();i++){
                    var a=range.points().get(i-1);var b=range.points().get(i);
                    double dx=b.x()-a.x(),dy=b.y()-a.y(),dz=b.z()-a.z(),length=dx*dx+dy*dy+dz*dz;
                    double t=length==0?0:Math.clamp(((x-a.x())*dx+(y-a.y())*dy+(z-a.z())*dz)/length,0,1);
                    distance=Math.min(distance,Math.hypot(Math.hypot(x-a.x()-t*dx,z-a.z()-t*dz),y-a.y()-t*dy));
                }
                if(distance<=radius)distances.put(track.id(),distance);
                else if(!geo.complete()&&inside)distances.put(track.id(),null);
            }
            if(distances.isEmpty()&&!inside)continue;
            var snap=snapshot(data,st.id(),rails);
            if(inside&&snap.getAsJsonArray("platformFaces").isEmpty())
                matches.add(new Candidate(st.id(),null,null,null,null,List.of("trackId","platformFaces")));
            for(var item:snap.getAsJsonArray("platformFaces")){
                var face=item.getAsJsonObject();
                var track=uuid(face,"trackId");
                if(!distances.containsKey(track) && !(inside && (track==null || st.tracks().stream().noneMatch(t->t.id().equals(track)))))continue;
                var missing=face.getAsJsonArray("missingFields").asList().stream().map(JsonElement::getAsString).toList();
                matches.add(new Candidate(st.id(),uuid(face,"id"),uuid(face,"lineId"),track,distances.get(track),missing));
            }
        }
        matches.sort(Comparator.comparing(Candidate::distance,Comparator.nullsLast(Double::compare))
                .thenComparing(Candidate::stationId).thenComparing(Candidate::faceId,Comparator.nullsLast(UUID::compareTo)));
        var out=new JsonObject();out.addProperty("schemaVersion",1);out.add("candidates",JSON.toJsonTree(matches));return out;
    }
    private static UUID uuid(JsonObject object,String key){
        return object.get(key).isJsonNull()?null:UUID.fromString(object.get(key).getAsString());
    }

    private record Reference(UUID id, PassengerSigns.Names names, String number) {}
    private record End(String key, PlatformGeometry.Tip geometry, UUID neighborId, Reference neighbor) {}
    private record FaceView(UUID id, boolean configured, UUID trackId, String trackName, UUID lineId, String label,
                            String directionId, PassengerSigns.Direction direction, UUID terminusId, Reference terminus,
                            End endA, End endB, String towardEnd, PlatformGeometry geometry, List<String> missingFields) {}

    static JsonObject snapshot(DispatchSavedData data, UUID stationId, Map<String,List<TrackSegmentView>> rails) {
        var station=data.getStation(stationId);
        var out=new JsonObject();
        out.addProperty("schemaVersion",1);
        var lines=new JsonArray();var faces=new JsonArray();
        out.add("lines",lines);out.add("platformFaces",faces);
        if(station==null){
            out.add("station",JsonNull.INSTANCE);out.add("missingFields",JSON.toJsonTree(List.of("station")));
        }else{
            var config=station.passenger()==null?new PassengerSigns.Station(null,null,null):station.passenger();
            var info=new JsonObject();
            info.addProperty("id",station.id().toString());info.addProperty("dimension",station.dimension());
            info.addProperty("name",station.name());info.add("names",JSON.toJsonTree(names(station)));
            info.add("polygon",JSON.toJsonTree(station.polygon()));info.add("numbers",JSON.toJsonTree(config.numbers()));
            out.add("station",info);
            out.add("missingFields",JSON.toJsonTree(station.tracks().isEmpty()?List.of("tracks"):List.of()));
            var tracks=new LinkedHashMap<UUID,StationTrack>();
            var geometry=new HashMap<UUID,PlatformGeometry>();
            for(var t:station.tracks()){
                tracks.put(t.id(),t);geometry.put(t.id(),PlatformGeometry.of(station.dimension(),t,rails));
            }
            var lineIds=new TreeSet<>(config.numbers().keySet());
            var explicit=new HashSet<List<UUID>>();
            for(var f:config.faces()){
                if(f.lineId()!=null)lineIds.add(f.lineId());
                if(f.trackId()!=null && f.lineId()!=null)explicit.add(List.of(f.trackId(),f.lineId()));
                faces.add(JSON.toJsonTree(face(data,tracks.get(f.trackId()),geometry.get(f.trackId()),f,true)));
            }
            var byEdge=new HashMap<String,List<UUID>>();
            for(var line:data.lines())for(String edge:line.edgeIds())byEdge.computeIfAbsent(edge,k->new ArrayList<>()).add(line.id());
            for(var track:station.tracks()){
                var matches=new TreeSet<UUID>();
                for(var edge:track.edgeIds())matches.addAll(byEdge.getOrDefault(edge,List.of()));
                lineIds.addAll(matches);
                if(matches.isEmpty() && config.faces().stream().noneMatch(f->track.id().equals(f.trackId())))
                    faces.add(JSON.toJsonTree(inferred(data,station,track,null,geometry.get(track.id()))));
                for(UUID id:matches)if(!explicit.contains(List.of(track.id(),id)))
                    faces.add(JSON.toJsonTree(inferred(data,station,track,id,geometry.get(track.id()))));
            }
            for(UUID id:lineIds){
                var line=data.getLine(id);if(line==null)continue;
                var p=line.passenger();var view=new JsonObject();
                view.addProperty("id",id.toString());view.addProperty("name",line.name());view.addProperty("color",line.color());
                view.add("passenger",JSON.toJsonTree(new PassengerSigns.Line(or(p==null?null:p.zh(),line.name()),
                        or(p==null?null:p.ja(),null),or(p==null?null:p.en(),null),or(p==null?null:p.code(),null))));
                lines.add(view);
            }
        }
        out.addProperty("revision",com.google.common.hash.Hashing.sha256().hashString(JSON.toJson(out),StandardCharsets.UTF_8).toString());
        return out;
    }

    private static FaceView inferred(DispatchSavedData data,StationZone zone,StationTrack track,UUID lineId,PlatformGeometry geometry){
        UUID id=UUID.nameUUIDFromBytes(("station-sign-v1/"+zone.id()+"/"+track.id()+"/"+lineId).getBytes(StandardCharsets.UTF_8));
        return face(data,track,geometry,new PassengerSigns.Face(id,lineId,track.id(),null,null,null,null,null,null,null,null,null),false);
    }
    private static FaceView face(DispatchSavedData data,StationTrack track,PlatformGeometry geometry,PassengerSigns.Face f,boolean configured){
        var missing=new ArrayList<String>();
        if(track==null)missing.add("trackId");
        if(f.lineId()==null || data.getLine(f.lineId())==null)missing.add("lineId");
        if(geometry==null || !geometry.complete())missing.add("geometry.ranges");
        geometry=geometry==null?new PlatformGeometry(List.of(),List.of(),false,false):geometry;
        var a=tip(geometry,f.endA(),f.endB(),0);
        var b=tip(geometry,f.endB(),f.endA(),1);
        if(a==null || a.outward()==null)missing.add("endA.geometry");
        if(b==null || b.outward()==null)missing.add("endB.geometry");
        Reference neighborA=ref(data,f.neighborA(),f.lineId()), neighborB=ref(data,f.neighborB(),f.lineId()), terminus=ref(data,f.terminusId(),f.lineId());
        if(neighborA==null)missing.add("endA.neighbor");
        if(neighborB==null)missing.add("endB.neighbor");
        if(terminus==null)missing.add("terminus");
        if(or(f.directionId(),null)==null)missing.add("directionId");
        if(f.towardEnd()==null)missing.add("towardEnd");
        if(f.direction()==null || or(f.direction().local(),null)==null)missing.add("direction.local");
        return new FaceView(f.id(),configured,f.trackId(),track==null?null:track.name(),f.lineId(),
                or(f.label(),track==null?null:track.name()),or(f.directionId(),null),f.direction(),f.terminusId(),terminus,
                new End(a==null?f.endA():a.key(),a,f.neighborA(),neighborA),
                new End(b==null?f.endB():b.key(),b,f.neighborB(),neighborB),f.towardEnd(),geometry,missing);
    }
    private static PlatformGeometry.Tip tip(PlatformGeometry g,String key,String other,int index){
        var tips=g.endCandidates();
        if(key!=null && !key.isBlank())return tips.stream().filter(t->t.key().equals(key)).findFirst().orElse(null);
        if(!g.simple())return null;
        if(other==null || other.isBlank())return tips.get(index);
        for(int i=0;i<2;i++)if(tips.get(i).key().equals(other))return tips.get(1-i);
        return null;
    }
    private static Reference ref(DispatchSavedData data,UUID id,UUID line){
        var st=id==null?null:data.getStation(id);
        return st==null?null:new Reference(id,names(st),st.passenger()==null || line==null?null:st.passenger().numbers().get(line));
    }
    private static PassengerSigns.Names names(StationZone st){
        var n=st.passenger()==null?null:st.passenger().names();
        return new PassengerSigns.Names(or(n==null?null:n.local(),st.name()),or(n==null?null:n.zh(),null),
                or(n==null?null:n.kana(),null),or(n==null?null:n.latin(),null));
    }
    private static String or(String s,String fallback){return s==null||s.isBlank()?fallback:s.strip();}
}
