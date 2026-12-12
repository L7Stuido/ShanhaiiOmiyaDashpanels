package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PublishedTimetableTest {
    @Test void sameNumberRunsWaitForTurnAndReleaseCabAtCompletion() {
        var ops=new RailwayOperations();
        var draft=ops.putRoute(JsonParser.parseString("""
            {"name":"折返","steps":[{"station":"甲","action":"ORIGIN","offsetSeconds":0},
            {"station":"乙","action":"REVERSE","offsetSeconds":40,"doorSide":"LEFT","minimumDwell":20,"departureOffsetSeconds":60},
            {"station":"甲","action":"TERMINATE","offsetSeconds":120}]}
            """).getAsJsonObject());
        var route=ops.publish(draft.id(),draft.revision());
        var body=java.util.UUID.randomUUID();
        var req=new JsonObject();
        req.addProperty("route",route.id().toString());
        req.addProperty("trainNumber","S10");
        req.addProperty("departureSecond",21660);
        var second=ops.putService(req);
        assertThrows(IllegalArgumentException.class,()->ops.putService(req));
        req.addProperty("departureSecond",21600);
        var first=ops.putService(req);
        req.addProperty("departureSecond",22500);
        var third=ops.putService(req);
        ops.tickWorld(20);
        var active=ops.currentRun("s10");
        assertEquals(first.id(),active.service);
        active.vehicle=body;
        active.controller=java.util.UUID.randomUUID();
        assertSame(active,ops.currentRun("S10"));
        assertEquals(RailwayOperations.DoorSide.LEFT,active.route.steps().get(1).doorSide());
        for(int i=0;i<3;i++)assertTrue(ops.completeAction(active.id,i));
        assertNull(active.controller);
        assertEquals(3,active.actual.size());
        var next=ops.currentRun("S10");
        assertEquals(second.id(),next.service);
        next.vehicle=body;
        next.controller=java.util.UUID.randomUUID();
        for(int i=0;i<3;i++)assertTrue(ops.completeAction(next.id,i));
        var restored=RailwayOperations.load(ops.save(new CompoundTag(),null),null);
        assertNull(restored.currentRun("S10"));
        assertNull(restored.prepareNext("S10",body));
        restored.tickWorld(250);
        assertEquals(third.id(),restored.currentRun("S10").service);
        assertTrue(restored.currentRun("S10").route.steps().get(1).passengerReversal());
    }

    @Test void draftSurvivesReloadWithoutChangingTheDispatchedTimetable() {
        var operations = new RailwayOperations();
        var draft = JsonParser.parseString("""
            {"name":"测试路径","steps":[{"station":"甲","action":"ORIGIN","offsetSeconds":0},
                {"station":"乙","action":"TERMINATE","offsetSeconds":300}]}
            """).getAsJsonObject();
        var initial = operations.putRoute(draft);
        var published = operations.publish(initial.id(), initial.revision());
        var request = new JsonObject();
        request.addProperty("route", initial.id().toString());
        request.addProperty("departureSecond", 60000);
        request.addProperty("trainNumber", "0101");
        var service = operations.putService(request);
        draft.addProperty("id", initial.id().toString());
        draft.addProperty("expectedRevision", published.revision());
        draft.getAsJsonArray("steps").get(1).getAsJsonObject().addProperty("offsetSeconds", 420);
        var edited = operations.putRoute(draft);

        var restored = RailwayOperations.load(operations.save(new CompoundTag(), null), null);
        assertEquals(420, restored.route(initial.id()).steps().getLast().offsetSeconds());
        var started = restored.departNow(service.id());
        assertEquals(300, started.route.steps().getLast().offsetSeconds());
        request.addProperty("trainNumber","0102");
        var nextService = restored.putService(request);
        var waiting = restored.prepareNext("0102", java.util.UUID.randomUUID());
        assertNotNull(waiting);
        assertEquals(nextService.id(), waiting.service);
        restored.publish(initial.id(), edited.revision());
        assertEquals(420, waiting.route.steps().getLast().offsetSeconds());
        assertEquals(published.revision(), started.route.revision());
        assertEquals(420, restored.route(initial.id()).steps().getLast().offsetSeconds());
        assertTrue(restored.snapshot().getAsJsonArray("previousPublications").isEmpty());
    }
}
