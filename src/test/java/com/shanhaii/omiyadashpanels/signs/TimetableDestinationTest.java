package com.shanhaii.omiyadashpanels.signs;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.*;
import jp.omiyalab.omiyasignals.model.PassengerSigns;
import jp.omiyalab.omiyasignals.model.StationZone;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TimetableDestinationTest {
    private StationZone station(UUID id,String local,String latin) {
        return new StationZone(id,"东海道线-"+local,"#228855","","minecraft:overworld",List.of(),0,0,10,10,List.of(),List.of(),
                new PassengerSigns.Station(new PassengerSigns.Names(local,null,null,latin),Map.of(),List.of()));
    }

    @Test void autoTextAndIndependentOverridesFollowStationIdentities() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var stations=new HashMap<>(Map.of(a,station(a,"横滨","Yokohama"),b,station(b,"热海","Atami")));
        var route=new Route(UUID.randomUUID(),"东-热海-横滨",1,List.of(
                new Step(Action.ORIGIN,"热海",0,0),
                new Step(Action.REVERSE,"旧名",60,0,"","",a,null,null,.5,60,0,60,null,null,DoorSide.LEFT),
                new Step(Action.TERMINATE,"热海",120,0,"","",b,null,null,.5,120,0,60,null,null)),true);
        var run=new Run(UUID.randomUUID(),UUID.randomUUID(),"K01",route,0);
        var strip=SignStrip.build(run,stations::get);
        assertEquals(new SignStrip.Face("横滨","Yokohama",0),strip.stops().getFirst().face());
        assertEquals(new SignStrip.Face("热海","Atami",0),strip.stops().getLast().face());
        var input=JsonParser.parseString("{segments:{1:{destination:'横浜'},2:{latin:'ATAMI'}}}").getAsJsonObject();
        run.placement=TimetablePlacement.parse(input,route,new JsonArray());
        strip=SignStrip.build(run,stations::get);
        assertEquals(new SignStrip.Face("横浜","Yokohama",0),strip.stops().getFirst().face());
        assertEquals(new SignStrip.Face("热海","ATAMI",0),strip.stops().getLast().face());
        stations.put(a,station(a,"横滨新站",null));
        run.placement=null;
        assertEquals(new SignStrip.Face("横滨新站","",0),SignStrip.build(run,stations::get).stops().getFirst().face());
    }
}
