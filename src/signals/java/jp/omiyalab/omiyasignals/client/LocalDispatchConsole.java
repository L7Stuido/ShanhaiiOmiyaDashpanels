package jp.omiyalab.omiyasignals.client;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jp.omiyalab.omiyasignals.network.WebUiPackets;
import jp.omiyalab.omiyasignals.network.WebUiPackets.Request;
import jp.omiyalab.omiyasignals.network.WebUiPackets.Reply;
import jp.omiyalab.omiyasignals.web.ApiException;
import jp.omiyalab.omiyasignals.web.OmiyaWebServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Same-origin browser endpoint for one active connection. Only dispatch API requests leave loopback. */
public final class LocalDispatchConsole implements AutoCloseable {
    private final Consumer<Request> send;
    private final URI backup;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final HttpServer listener;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore slots = new Semaphore(8);
    private final Map<UUID, CompletableFuture<Reply>> waiting = new ConcurrentHashMap<>();
    private final String token, origin, host;
    private volatile boolean closed;
    private volatile long lastFailure;
    private static final long RETRY_DELAY = TimeUnit.SECONDS.toNanos(5);

    public LocalDispatchConsole(Consumer<Request> send, URI backup) throws IOException {
        this.send = send;
        this.backup = backup;
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        listener = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        host = "127.0.0.1:" + listener.getAddress().getPort();
        origin = "http://" + host;
        listener.setExecutor(workers);
        listener.createContext("/", this::handle);
        listener.start();
    }

    public URI browserUri() { return URI.create(origin + "/?game=1#token=" + token); }

    public void reply(Reply packet) {
        var future = waiting.get(packet.id());
        if (future != null) future.complete(packet);
    }

    private void handle(HttpExchange exchange) {
        try {
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            headers.set("Referrer-Policy", "no-referrer");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'");
            String from = exchange.getRequestHeaders().getFirst("Origin");
            if (!host.equals(exchange.getRequestHeaders().getFirst("Host")) || from != null && !origin.equals(from))
                throw new ApiException(403, "请从本机调度台访问");
            URI uri = exchange.getRequestURI();
            String path = uri.getPath(), method = exchange.getRequestMethod();
            if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getFragment() != null
                    || path.contains("..") || path.contains("\\") || uri.toASCIIString().length() > 768)
                throw new ApiException(400, "无效的调度地址");
            if (!path.startsWith("/api/v1/") && !path.equals("/bridge/session")) {
                OmiyaWebServer.handleStatic(exchange, path);
                return;
            }
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (auth == null || !MessageDigest.isEqual(("Bearer " + token).getBytes(StandardCharsets.UTF_8), auth.getBytes(StandardCharsets.UTF_8)))
                throw new ApiException(401, "本地调度会话已失效，请重新连接游戏");
            if (path.equals("/bridge/session") && method.equals("GET")) {
                var session = new JsonObject();
                if (backup != null) session.addProperty("backup", backup.toString());
                writeJson(exchange, 200, session);
                return;
            }
            if (!path.startsWith("/api/v1/") || !Set.of("GET", "POST", "DELETE").contains(method))
                throw new ApiException(405, "不支持的调度操作");
            if (!slots.tryAcquire()) throw new ApiException(429, "等待中的调度请求过多");
            try { dispatch(exchange); } finally { slots.release(); }
        } catch (ApiException error) {
            fail(exchange, error.status(), error.getMessage());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            fail(exchange, 503, "调度会话已结束");
        } catch (IOException | RuntimeException error) {
            fail(exchange, 503, exchange.getRequestMethod().equals("GET") ? "调度连接中断，请检查游戏连接或 HTTP 备用地址"
                    : "未收到调度响应，请先刷新状态，核对操作是否生效");
        } finally { exchange.close(); }
    }

    private void dispatch(HttpExchange exchange) throws IOException, InterruptedException {
        String method = exchange.getRequestMethod();
        URI target = exchange.getRequestURI();
        int limit = OmiyaWebServer.bodyLimit(target.getPath());
        byte[] body = !method.equals("POST") ? new byte[0] : limit == Integer.MAX_VALUE
                ? exchange.getRequestBody().readAllBytes() : exchange.getRequestBody().readNBytes(limit + 1);
        if (body.length > limit) throw new ApiException(413, "请求内容过大");
        long failure = lastFailure;
        if (backup != null && failure != 0 && (!method.equals("GET") || System.nanoTime()-failure < RETRY_DELAY)) {
            viaHttp(exchange, body);
            return;
        }
        try {
            viaGame(exchange, body);
            lastFailure = 0;
        } catch (LinkFailure broken) {
            lastFailure = System.nanoTime();
            if (exchange.getResponseCode() != -1) throw broken;
            if (method.equals("GET") && backup != null) viaHttp(exchange, body);
            else throw new ApiException(503, method.equals("GET") ? "游戏连接未响应" : "无法确认操作结果，请刷新调度状态后核对");
        }
    }

    private void viaHttp(HttpExchange exchange, byte[] body) throws IOException, InterruptedException {
        // The origin and session token are issued together on login. Never forward browser-supplied credentials.
        URI target = backup.resolve(exchange.getRequestURI());
        String fragment = backup.getRawFragment();
        String method = exchange.getRequestMethod();
        var req = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(12))
                .header("Authorization", "Bearer " + fragment.substring("token=".length()))
                .header("Content-Type", "application/json")
                .method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body)).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (var input = result.body()) {
            exchange.getResponseHeaders().set("X-Omiya-Transport", "http-backup");
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(result.statusCode(), result.headers().firstValueAsLong("content-length").orElse(0));
            input.transferTo(exchange.getResponseBody());
        }
    }

    private void viaGame(HttpExchange exchange, byte[] body) throws InterruptedException, IOException {
        UUID id = UUID.randomUUID();
        String method = exchange.getRequestMethod(), target = exchange.getRequestURI().toASCIIString();
        int offset = 0;
        Reply reply;
        while (true) {
            int end = offset + Math.min(WebUiPackets.UPLOAD, body.length-offset);
            boolean last = end == body.length;
            reply = roundTrip(new Request(id, method, target, offset, last,
                    offset == 0 && last ? body : Arrays.copyOfRange(body, offset, end)));
            if (reply.status() != 100) break;
            if (last || reply.offset() != end) throw new LinkFailure();
            offset = end;
        }
        int size = reply.total(), status = reply.status();
        if (status < 200 || status > 599 || size <= 0) throw new LinkFailure();
        offset = 0;
        while (true) {
            if (reply.status() != status || reply.total() != size || reply.offset() != offset
                    || reply.bytes().length == 0 || reply.bytes().length > size-offset) throw new LinkFailure();
            if (offset == 0) {
                exchange.getResponseHeaders().set("X-Omiya-Transport", "game");
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(status, size);
            }
            exchange.getResponseBody().write(reply.bytes());
            offset += reply.bytes().length;
            if (offset == size) return;
            reply = roundTrip(new Request(id, "NEXT", "", offset, true, new byte[0]));
        }
    }

    private static final class LinkFailure extends IOException {}
    private Reply roundTrip(Request request) throws InterruptedException, LinkFailure {
        var result = new CompletableFuture<Reply>();
        waiting.put(request.id(), result);
        try {
            if (closed) throw new LinkFailure();
            send.accept(request);
            return result.get(12, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException | RuntimeException error) {
            throw new LinkFailure();
        } finally { waiting.remove(request.id(), result); }
    }

    private static void writeJson(HttpExchange exchange, int status, JsonObject body) throws IOException {
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void fail(HttpExchange exchange, int status, String message) {
        if (exchange.getResponseCode() != -1) return;
        var error = new JsonObject();
        error.addProperty("message", message);
        try { writeJson(exchange, status, error); } catch (IOException ignored) {}
    }

    public void close() {
        closed = true;
        waiting.values().forEach(f -> f.completeExceptionally(new LinkFailure()));
        listener.stop(0);
        workers.shutdownNow();
        http.shutdownNow();
    }
}

