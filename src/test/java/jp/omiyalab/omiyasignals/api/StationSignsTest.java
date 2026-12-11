package jp.omiyalab.omiyasignals.api;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import com.google.gson.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class StationSignsTest {
    final UUID station=id(1), east=id(2), west=id(3), main=id(4), airport=id(5), track=id(6), island=id(7);
    final DispatchSavedData data=new DispatchSavedData();
    static final String DIM="minecraft:overworld";
    static UUID id(long n){return new UUID(0,n);}
    static TrackSegmentView seg(String edge,String a,String b,double lo,double hi,double x1,double z1,double x2,double z2){
        return new TrackSegmentView(edge,edge,"g",DIM,null,"",List.of(new PointView(x1,z1,64),new PointView(x2,z2,64)),a,b,lo,hi,32);
    }
    final Map<String,List<TrackSegmentView>> rails=Map.of(
        "a~b",List.of(seg("a~b","b","a",0,.5,32,2,16,2),seg("a~b","b","a",.5,1,16,2,0,2)),
        "c~d",List.of(seg("c~d","c","d",0,1,0,6,32,6)));
    final StationTrack near=new StationTrack(track,"一番線",List.of("a~b"),"",List.of(),null,List.of(new StationTrack.Span("a~b",.25,.75)));
    final StationTrack far=new StationTrack(island,"二番線",List.of("c~d"),"");
    StationZone zone(UUID id,String name,List<StationTrack> tracks,PassengerSigns.Station signs){
        return new StationZone(id,name,"#998899","",DIM,List.of(),0,0,32,8,List.of(),tracks,signs);
    }
    PassengerSigns.Face face(long n,UUID line,UUID rail,UUID a,UUID b){
        return new PassengerSigns.Face(id(n),line,rail,"2A","east",new PassengerSigns.Direction("東行","东行","東行","Eastbound"),
            b,a,b,null,null,"B");
    }
    void lines(){
        data.putLine(new RailLine(main,"環状線","#225588",List.of("a~b","c~d"),List.of()));
        data.putLine(new RailLine(airport,"空港線","#889922",List.of("a~b"),List.of()));
    }
    JsonObject snapshot(){return StationSigns.snapshot(data,station,rails);}
    static JsonObject first(JsonObject snap){return snap.getAsJsonArray("platformFaces").get(0).getAsJsonObject();}
    @Test void blankLegacyAndUnknownStation(){
        lines();data.putStation(zone(station,"中央",List.of(near),null));
        var restored=DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(),null),null);
        var snap=StationSigns.snapshot(restored,station,rails);
        assertEquals("中央",snap.getAsJsonObject("station").getAsJsonObject("names").get("local").getAsString());
        assertEquals(2,snap.getAsJsonArray("platformFaces").size());
        var f=first(snap);assertFalse(f.get("configured").getAsBoolean());
        assertEquals("一番線",f.get("label").getAsString());assertTrue(f.getAsJsonArray("missingFields").contains(new JsonPrimitive("directionId")));
        assertTrue(StationSigns.snapshot(restored,id(999),rails).get("station").isJsonNull());
        assertEquals(snap,snapshot());
    }
    @Test void islandOverlapPartialReversedEdgeAndDimension(){
        lines();data.putStation(zone(station,"中央",List.of(near,far),null));
        var snap=snapshot();var f=first(snap);
        assertEquals(8,f.getAsJsonObject("endA").getAsJsonObject("geometry").getAsJsonObject("position").get("x").getAsDouble());
        assertEquals(24,f.getAsJsonObject("endB").getAsJsonObject("geometry").getAsJsonObject("position").get("x").getAsDouble());
        assertEquals(-1,f.getAsJsonObject("endA").getAsJsonObject("geometry").getAsJsonObject("outward").get("x").getAsDouble());
        assertEquals(1,f.getAsJsonObject("endB").getAsJsonObject("geometry").getAsJsonObject("outward").get("x").getAsDouble());
        assertEquals(3,StationSigns.candidates(data,rails,DIM,16,64,4,2).getAsJsonArray("candidates").size());
        assertEquals(0,StationSigns.candidates(data,rails,DIM,1,64,2,1).getAsJsonArray("candidates").size());
        assertEquals(0,StationSigns.candidates(data,rails,"minecraft:the_nether",16,64,4,20).getAsJsonArray("candidates").size());
        assertEquals(0,StationSigns.candidates(data,rails,DIM,16,84,4,2).getAsJsonArray("candidates").size());
        var unknown=StationSigns.candidates(data,Map.of(),DIM,16,64,4,2).getAsJsonArray("candidates");
        assertEquals(3,unknown.size());assertTrue(unknown.get(0).getAsJsonObject().get("distance").isJsonNull());
    }
    @Test void ringBranchDuplicateNamesOneWayAndReload(){
        lines();
        data.putStation(zone(east,"同名",List.of(),null));data.putStation(zone(west,"同名",List.of(),null));
        var signs=new PassengerSigns.Station(new PassengerSigns.Names("中央","中央","ちゅうおう","Chuo"),Map.of(main,"R01",airport,"A09"),
            List.of(face(20,main,track,west,east),face(21,airport,track,east,null),face(22,main,island,east,west)));
        data.putStation(zone(station,"中央",List.of(near,far),signs));
        var before=snapshot();var f=first(before);
        assertEquals(west.toString(),f.getAsJsonObject("endA").getAsJsonObject("neighbor").get("id").getAsString());
        assertEquals(east.toString(),f.getAsJsonObject("endB").getAsJsonObject("neighbor").get("id").getAsString());
        assertTrue(before.getAsJsonArray("platformFaces").get(1).getAsJsonObject().getAsJsonObject("endB").get("neighbor").isJsonNull());
        assertEquals(before,StationSigns.snapshot(DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(),null),null),station,rails));
        data.putStation(zone(east,"改名",List.of(),null));assertNotEquals(before.get("revision"),snapshot().get("revision"));
        data.putLine(new RailLine(main,"改色","#ffffff",List.of("a~b","c~d"),List.of()));
        assertTrue(snapshot().getAsJsonArray("lines").toString().contains("#ffffff"));
        data.putStation(zone(station,"中央",List.of(near,far),null));
        var cleared=StationSigns.snapshot(DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(),null),null),station,rails);
        assertFalse(first(cleared).get("configured").getAsBoolean());
        assertTrue(cleared.getAsJsonObject("station").getAsJsonObject("numbers").isEmpty());
    }
    @Test void branchedTrackNeedsExplicitEnds(){
        var branched=new StationTrack(track,"岔线",List.of("a","b","c"),"");
        var segments=Map.of("a",List.of(seg("a","0","1",0,1,0,0,10,0)),
                "b",List.of(seg("b","1","2",0,1,10,0,20,0)),"c",List.of(seg("c","1","3",0,1,10,0,10,10)));
        data.putStation(zone(station,"岔线",List.of(branched),null));
        var f=first(StationSigns.snapshot(data,station,segments));
        assertTrue(f.getAsJsonObject("endA").get("geometry").isJsonNull());
        assertEquals(3,f.getAsJsonObject("geometry").getAsJsonArray("endCandidates").size());
        var chosen=new PassengerSigns.Face(id(8),main,track,null,null,null,null,null,null,"0","3","B");
        data.putStation(zone(station,"岔线",List.of(branched),new PassengerSigns.Station(null,null,List.of(chosen))));
        f=first(StationSigns.snapshot(data,station,segments));
        assertEquals(1,f.getAsJsonObject("endB").getAsJsonObject("geometry").getAsJsonObject("outward").get("z").getAsDouble());
    }
    @Test void expressShortTurnAndRingWrapHaveIndependentDestinations(){
        var ops=new com.shanhaii.omiyadashpanels.operations.RailwayOperations();
        lines();
        var first=face(31,main,track,west,east);
        data.putStation(zone(station,"环线首站",List.of(near),new PassengerSigns.Station(null,null,List.of(first))));
        data.putStation(zone(east,"下一站",List.of(),null));
        data.putStation(zone(west,"环线末站",List.of(),new PassengerSigns.Station(null,null,
                List.of(face(32,main,null,east,station)))));
        var start=snapshot();
        assertEquals(station.toString(),first(StationSigns.snapshot(data,west,rails)).getAsJsonObject("endB").get("neighborId").getAsString());
        var express=ops.importRecording(id(40),"快速",List.of(step("ORIGIN",station),step("PASS",east),step("TERMINATE",west)));
        var shortRun=ops.importRecording(id(41),"短交路",List.of(step("ORIGIN",station),step("TERMINATE",east)));
        assertNotEquals(express.steps().getLast().stationId(),shortRun.steps().getLast().stationId());
        assertEquals("PASS",express.steps().get(1).action().name());
        assertEquals(east.toString(),first(start).getAsJsonObject("endB").get("neighborId").getAsString());
        assertEquals(start,snapshot());
    }
    private com.shanhaii.omiyadashpanels.operations.RailwayOperations.Step step(String action,UUID target){
        return new com.shanhaii.omiyadashpanels.operations.RailwayOperations.Step(
                com.shanhaii.omiyadashpanels.operations.RailwayOperations.Action.valueOf(action),
                data.getStation(target).name(),60,-1,"a~b","a",target,track,null,.5,60,0,80,null,null);
    }
}
