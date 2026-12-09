package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PublishedTimetableTest {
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
