package com.shanhaii.couplingsmoke;

import com.sun.net.httpserver.HttpServer;
import jp.omiyalab.omiyasignals.client.LocalDispatchConsole;
import jp.omiyalab.omiyasignals.network.WebUiPackets.Reply;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@GameTestHolder("drive_validation_smoke")
@PrefixGameTestTemplate(false)
public class GameWebTransportSmoke {
    @GameTest(template = "empty")
    public static void lost_write_receipt(GameTestHelper helper) throws Exception {
        var backup = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        var primaryWrites = new AtomicInteger();
        var backupWrites = new AtomicInteger();
        byte[] json = {'{','}'};
        backup.createContext("/api/v1/", exchange -> {
            try (exchange) {
                if (!"Bearer player-session".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                if (exchange.getRequestMethod().equals("POST")) backupWrites.incrementAndGet();
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        backup.start();
        var ref = new AtomicReference<LocalDispatchConsole>();
        URI backupPage = URI.create("http://127.0.0.1:" + backup.getAddress().getPort() + "/#token=player-session");
        try (var console = new LocalDispatchConsole(request -> {
            if (request.method().equals("POST")) {
                primaryWrites.incrementAndGet();
                throw new IllegalStateException("Lost acknowledgement after applying command");
            }
            ref.get().reply(new Reply(request.id(), 200, 0, json.length, json));
        }, backupPage); var browser = HttpClient.newHttpClient()) {
            ref.set(console);
            var login = console.browserUri();
            String token = login.getRawFragment().substring("token=".length());
            var get = HttpRequest.newBuilder(login.resolve("/api/v1/state")).header("Authorization", "Bearer "+token).build();
            var post = HttpRequest.newBuilder(login.resolve("/api/v1/switches/reset")).header("Authorization", "Bearer "+token)
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            var handler = HttpResponse.BodyHandlers.ofString();
            var primary = browser.send(get, handler);
            helper.assertTrue(primary.headers().firstValue("X-Omiya-Transport").orElse("").equals("game"), "game must be primary");
            helper.assertTrue(browser.send(post, handler).statusCode() == 503, "missing receipt must be reported");
            helper.assertTrue(primaryWrites.get() == 1 && backupWrites.get() == 0, "a possibly committed mutation must never be replayed");
            var standby = browser.send(get, handler);
            helper.assertTrue(standby.statusCode() == 200 && standby.headers().firstValue("X-Omiya-Transport").orElse("").equals("http-backup"),
                    "standby read must use the player's independent HTTP session");
            helper.assertTrue(browser.send(post, handler).statusCode() == 200 && backupWrites.get() == 1 && primaryWrites.get() == 1,
                    "new commands must work over the active backup");
            helper.succeed();
        } finally { backup.stop(0); }
    }
}

