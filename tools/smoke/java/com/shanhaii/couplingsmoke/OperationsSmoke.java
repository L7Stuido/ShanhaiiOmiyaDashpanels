package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class OperationsSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void operation_clock_and_runs(GameTestHelper helper) {
        var ops = new RailwayOperations();
        var request = JsonParser.parseString("""
            {"name":"Night service","steps":[{"action":"ORIGIN","station":"A","offsetSeconds":0},
            {"action":"STOP","station":"B","offsetSeconds":30},{"action":"TERMINATE","station":"C","offsetSeconds":60}]}
            """).getAsJsonObject();
        var route = ops.putRoute(request);route=ops.publish(route.id(),route.revision());
        JsonObject service = new JsonObject(); service.addProperty("route", route.id().toString()); service.addProperty("trainNumber", "G101");
        service.addProperty("departureSecond", 21600); service.addProperty("daily", true); ops.putService(service);
        ops.tickWorld(0);
        var run = ops.runs().iterator().next();
        check(run.state.equals("WAITING_ADAPTER"), "due service waits for actual vehicle action");
        check(!ops.completeAction(run.id, 1), "out of order completion rejected");
        check(ops.completeAction(run.id, 0) && !ops.completeAction(run.id, 0), "completion is idempotent per step");
        request.addProperty("expectedRevision", route.revision()); request.addProperty("id", route.id().toString()); request.addProperty("name", "Edited route"); ops.putRoute(request);
        check(run.route.revision() == 2 && run.route.name().equals("Night service"), "running service keeps route revision snapshot");
        var revised=ops.route(route.id());ops.publish(revised.id(),revised.revision());
        ops.tickWorld(100); check(ops.completeAction(run.id, 1), "stop action waits for confirmation"); ops.tickWorld(200); check(ops.completeAction(run.id, 2), "terminate confirmation completes run");
        UUID first = run.id;
        ops = RailwayOperations.load(ops.save(new CompoundTag(), helper.getLevel().registryAccess()), helper.getLevel().registryAccess());
        ops.tickWorld(24000);
        check(ops.runs().size() == 2 && ops.runs().stream().anyMatch(r -> !r.id.equals(first)), "restart and midnight produce one new RunId, no duplicate prior departure");
        double before=ops.seconds();ops.tickWorld(24000);check(ops.seconds()==before,"frozen daylight freezes the clock");
        ops.tickWorld(24010);check(ops.seconds()==before+36,"daylight tick maps to the game clock");
        helper.succeed();
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void signals_legacy_regression(GameTestHelper helper) throws Exception {
        SignalLogicAssertions.main(new String[0]);
        for (String id : List.of("omiyasignal", "ats_safety_controller", "ats_s_responder", "emergency_stop"))
            check(net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(net.minecraft.resources.ResourceLocation.parse("omiyasignals:" + id)), "legacy Signals registry preserved: " + id);
        helper.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void persistent_uuid_web_roles(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var id=UUID.randomUUID();
        var player=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,new com.mojang.authlib.GameProfile(id,"Visitor"),net.minecraft.server.level.ClientInformation.createDefault());
        var roles=new jp.omiyalab.omiyasignals.data.WebAccessSavedData();roles.bind(player);
        check(roles.role(player)==jp.omiyalab.omiyasignals.data.WebAccessSavedData.Role.VISITOR,"first login has persistent visitor role");
        roles.put(id,"Visitor",jp.omiyalab.omiyasignals.data.WebAccessSavedData.Role.DISPATCHER);
        var method=jp.omiyalab.omiyasignals.data.WebAccessSavedData.class.getDeclaredMethod("load",CompoundTag.class,net.minecraft.core.HolderLookup.Provider.class);method.setAccessible(true);
        var restored=(jp.omiyalab.omiyasignals.data.WebAccessSavedData)method.invoke(null,roles.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        var renamed=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,new com.mojang.authlib.GameProfile(id,"Renamed"),net.minecraft.server.level.ClientInformation.createDefault());restored.bind(renamed);
        check(restored.role(renamed)==jp.omiyalab.omiyasignals.data.WebAccessSavedData.Role.DISPATCHER,"UUID authorization survives restart and name changes");
        check(restored.entries(level.getServer()).getFirst().name().equals("Renamed"),"login refreshes display name only");helper.succeed();
    }
    @GameTest(template = "empty", timeoutTicks = 300)
    public static void authenticated_operations_web_api(GameTestHelper helper) {
        var config = OmiyaConfig.load();
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try (HttpClient client = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build()) {
                String base = "http://127.0.0.1:" + config.port;
                var unauthorized = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/operations")).GET().build(), HttpResponse.BodyHandlers.ofString());
                check(unauthorized.statusCode() == 401, "operations API keeps existing authentication");
                var state = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/operations")).header("Authorization", "Bearer " + config.accessToken).GET().build(), HttpResponse.BodyHandlers.ofString());
                check(state.statusCode() == 200 && JsonParser.parseString(state.body()).getAsJsonObject().has("services"), "authenticated operational snapshot served on server thread");
                var invalid = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/operations/clock")).header("Authorization", "Bearer " + config.accessToken)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"realSecondsPerDay\":0,\"paused\":false}")).build(), HttpResponse.BodyHandlers.ofString());
                check(invalid.statusCode() == 400, "invalid WebUI clock rejected");
                var page = client.send(HttpRequest.newBuilder(URI.create(base + "/operations")).GET().build(), HttpResponse.BodyHandlers.ofString());
                check(page.statusCode() == 200 && page.body().contains("data-mode=\"operations\""), "new timetable editor is packaged and served");
                var legacy = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/state")).header("Authorization", "Bearer " + config.accessToken).GET().build(), HttpResponse.BodyHandlers.ofString());
                check(legacy.statusCode() == 200, "legacy dispatch API still available");
            } catch (Exception error) { throw new CompletionException(error); }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(future.isDone(), "HTTP checks in progress");
            try { future.join(); } catch (CompletionException failed) { helper.fail("HTTP integration: " + failed.getCause()); }
        });
    }
}
