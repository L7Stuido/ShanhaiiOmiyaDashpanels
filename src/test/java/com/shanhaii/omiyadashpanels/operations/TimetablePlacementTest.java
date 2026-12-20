package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TimetablePlacementTest {
    private final RailwayOperations ops = new RailwayOperations();
    private final JsonArray catalog = JsonParser.parseString("""
        [{"id":"pqr-v1","kind":"consist","carCount":3},{"id":"single","kind":"blueprint","carCount":1}]
        """).getAsJsonArray();
    private final UUID body=UUID.randomUUID(), desk=UUID.randomUUID(), instance=UUID.randomUUID();
    private static JsonObject json(String data) {return JsonParser.parseString(data).getAsJsonObject();}
    private final List<UUID> train=List.of(UUID.randomUUID(),UUID.randomUUID(),body);
    private JsonObject ready(List<UUID> order) {
        var reply=json("{'state':'ready'}");
        reply.addProperty("controller",desk.toString());
        reply.addProperty("vehicle",body.toString());
        reply.addProperty("instance",instance.toString());
        reply.add("bodies",new Gson().toJsonTree(order));
        return reply;
    }
    @Test void departureAirPersistsUntilPowerWithTheActualCarsInPlacementOrder(){
        var service=ops.putService(request("A",25200),catalog);
        ops.departNow(service.id());
        ops.advancePlacements(r->ready(train));
        var saved=only(reload());
        assertTrue(saved.departureAirPending);
        assertEquals(train,saved.placementBodies);
        assertTrue(DepartureAir.released(450,30));
        assertFalse(DepartureAir.released(449.999,0));
        assertFalse(DepartureAir.released(500,30.01));
        assertFalse(DepartureAir.released(500,Double.NaN));
        assertFalse(DepartureAir.released(Double.POSITIVE_INFINITY,0));
        assertFalse(DepartureAir.released(39.4,400));
        assertThrows(IllegalArgumentException.class,()->DepartureAir.bodies(ready(train),0,body));
        assertThrows(IllegalArgumentException.class,()->DepartureAir.bodies(ready(List.of(body,body)),0,body));
        var shortTrain=ready(train);
        shortTrain.add("spec",json("{'cars':[{}, {}, {}, {}]}"));
        assertThrows(IllegalArgumentException.class,()->DepartureAir.bodies(shortTrain,2,body));
    }
    @Test void manualPlacementDoesNotOwnTheThrottle(){
        var req=request("A",25200);
        req.getAsJsonObject("placement").addProperty("mode","manual");
        req.getAsJsonObject("placement").addProperty("unattended",false);
        ops.departNow(ops.putService(req,catalog).id());
        ops.advancePlacements(r->ready(train));
        var saved=only(reload());
        assertFalse(saved.departureAirPending);
        assertEquals(train,saved.placementBodies);
    }
    private JsonObject request(String train, int departure){
        var draft=ops.putRoute(json("""
            {"name":"三段","steps":[{"station":"甲","action":"ORIGIN","offsetSeconds":0},
              {"station":"乙","action":"REVERSE","doorSide":"LEFT","offsetSeconds":60},
              {"station":"换向","action":"REVERSE","offsetSeconds":80},
              {"station":"丙","action":"TERMINATE","offsetSeconds":120}]}
            """));
        var req=json("""
            {"placement":{"source":"consist","catalogId":"pqr-v1","x":-2.3,"y":35,"z":4,"dx":3,"dz":4,
            "mode":"auto","unattended":true,"lead":2,"advanceSeconds":300,"retryTicks":100,
            "displayCode":"07H","destination":"全班","loopDirection":"外环","segments":{"1":{"destination":"乙","latin":"B"}}}}
            """);
        req.addProperty("route",ops.publish(draft.id(),draft.revision()).id().toString());
        req.addProperty("trainNumber",train);
        req.addProperty("departureSecond",departure);
        return req;
    }
    private RailwayOperations.Run only(RailwayOperations data) {
        assertEquals(1,data.runs().size());
        return data.runs().iterator().next();
    }
    private RailwayOperations reload(){
        return RailwayOperations.load(ops.save(new CompoundTag(),null),null);
    }
    @Test void earlyRunSurvivesReloadAndRollbackWithOneJobAndNoForeignClaim(){
        var service=ops.putService(request("101A",25200),catalog);
        assertNull(ops.prepareNext("101A",body));
        ops.tickWorld(916);
        assertTrue(ops.runs().isEmpty());
        ops.tickWorld(917);
        var early=only(ops);
        assertTrue(early.pendingPlacement);
        assertEquals(25200,early.departure);
        assertNull(ops.currentRun("101A"));
        assertTrue(ops.candidates("101A",body).isEmpty());
        assertFalse(ops.completeAction(early.id,0));
        ops.advancePlacements(r->json("{'state':'placing'}"));
        var restored=reload();
        restored.tickWorld(0);
        restored.advancePlacements(r->{
            assertEquals("timetable:"+service.id()+":0:0",r.placementJob);
            assertEquals(early.placementJob,r.placementJob);
            var command=TimetablePlacement.request(r);
            assertEquals(.6,command.get("dx").getAsDouble(),1e-9);
            assertEquals("101A",command.getAsJsonObject("cab").get("trainNumber").getAsString());
            assertEquals(2,command.getAsJsonObject("cab").get("lead").getAsInt());
            return ready(train);
        });
        restored.tickWorld(1000);
        var r=only(restored);
        assertEquals(early.id,r.id);
        assertEquals(desk,r.controller);
        assertEquals(body,r.requiredVehicle);
        assertEquals(instance,TimetablePlacement.instanceId(r));
        assertEquals("07H",TimetablePlacement.displayCode(r));
        assertEquals("乙",TimetablePlacement.destinationOverride(r,1));
        assertEquals("B",TimetablePlacement.latinOverride(r,1));
        assertEquals("全班",TimetablePlacement.destinationOverride(r,3));
        assertEquals("外环",TimetablePlacement.loopDirection(r));
        restored.advancePlacements(x->fail("重复放车"));
        restored.controlRun(r.id,"cancel");
        restored.tickWorld(1001);
        assertNull(restored.currentRun("101A"));
        assertThrows(IllegalArgumentException.class,()->restored.departNow(service.id()));
    }
    @Test void midnightAndWeeklyMaskApplyToDepartureDay(){
        var req=request("0001",60);
        req.addProperty("daily",true);
        req.addProperty("operatingDays",2);
        ops.putService(req,catalog);
        ops.tickWorld(17933);
        assertTrue(ops.runs().isEmpty());
        ops.tickWorld(17934);
        var run=only(ops);
        assertEquals(86460,run.departure);
        ops.controlRun(run.id,"cancel");
        ops.tickWorld(18018);
        ops.tickWorld(42018);
        assertSame(run,only(ops));
        ops.tickWorld(17934+7*24000);
        assertEquals(2,ops.runs().size());
    }
    @Test void manualRequestPauseTimeoutAndRetryUseSameJob(){
        var req=request("001",25200);
        var p=req.getAsJsonObject("placement");
        p.addProperty("source","blueprint");
        p.addProperty("catalogId","single");
        p.addProperty("lead",0);
        p.addProperty("retryTicks",2);
        var service=ops.putService(req,catalog);
        var run=ops.departNow(service.id());
        assertSame(run,ops.departNow(service.id()));
        String job=run.placementJob;
        ops.advancePlacements(r->json("{'state':'waiting','message':'1道占用'}"));
        ops.controlRun(run.id,"pause");
        ops.advancePlacements(r->fail());
        assertEquals(1,run.preparationTicks);
        ops.controlRun(run.id,"resume");
        ops.advancePlacements(r->fail());
        ops.advancePlacements(r->fail());
        assertTrue(run.placementFailed);
        ops.controlRun(run.id,"resume");
        ops.advancePlacements(r->{assertEquals(job,r.placementJob);return ready(List.of(body));});
        assertEquals(body,run.vehicle);
        assertTrue(run.pathOnly);
    }
    @Test void expirationDoesNotMassDispatchAndIncompleteIdentityNeverBinds(){
        var skip=request("A",21600);
        skip.getAsJsonObject("placement").addProperty("expired","skip");
        ops.putService(skip,catalog);
        ops.putService(request("B",21601),catalog);
        ops.tickWorld(1500);
        var runs=new ArrayList<>(ops.runs());
        assertEquals("CANCELLED",runs.getFirst().state);
        assertTrue(runs.getLast().placementFailed);
        ops.advancePlacements(r->fail());
        var last=runs.getLast();
        ops.controlRun(last.id,"resume");
        ops.advancePlacements(r->json("{'state':'ready','vehicle':'bad'}"));
        assertNull(last.vehicle);
        assertTrue(last.placementFailed);
        assertNull(ops.currentRun("B"));
    }
    @Test void continuationConsumesExactlyOneCompletedTrainAcrossReload(){
        var a=ops.putService(request("A",21600),catalog);
        var next=request("B",21780);
        next.add("placement",json("{'source':'continue','previousService':'"+a.id()+"'}"));
        ops.putService(next,catalog);
        ops.tickWorld(0);
        ops.advancePlacements(r->ready(train));
        var first=only(ops);
        ops.tickWorld(60);
        ops.advancePlacements(r->fail("接续不应放车"));
        assertNull(ops.currentRun("B"));
        for (int step=0;step<4;step++)assertTrue(ops.completeAction(first.id,step));
        var restored=reload();
        restored.advancePlacements(r->fail());
        var run=restored.currentRun("B");
        assertNotNull(run);
        assertEquals(instance,run.instance);
        assertEquals(first.id,run.previousRun);
        assertEquals(train,run.placementBodies);
        assertEquals(body,run.vehicle);
        assertEquals(desk,run.controller);
        assertEquals(run.id,restored.runs().iterator().next().successor);
    }
    @Test void existingVehicleIsNeverPlacedAndOldNumbersRemainIntact(){
        var req=request("0031",21600);
        req.remove("placement");
        req.addProperty("requiredVehicle",body.toString());
        ops.putService(req);
        ops.tickWorld(0);
        var current=only(ops);
        assertEquals("0031",TimetablePlacement.displayCode(current));
        assertEquals(body,current.requiredVehicle);
        assertFalse(current.pendingPlacement);
        ops.advancePlacements(r->fail());
    }
    @Test void invalidCatalogDirectionAndTechnicalReversalAreRejected(){
        var req=request("X",21600);
        assertThrows(IllegalArgumentException.class,()->ops.putService(req,new JsonArray()));
        var plan=req.getAsJsonObject("placement");
        plan.addProperty("lead",3);
        assertThrows(IllegalArgumentException.class,()->ops.putService(req,catalog));
        plan.addProperty("lead",1);
        plan.addProperty("dx",0);
        plan.addProperty("dz",0);
        assertThrows(IllegalArgumentException.class,()->ops.putService(req,catalog));
        plan.addProperty("dx",1);
        plan.add("segments",json("{'2':{'destination':'禁止'}}"));
        assertThrows(IllegalArgumentException.class,()->ops.putService(req,catalog));
    }
}
