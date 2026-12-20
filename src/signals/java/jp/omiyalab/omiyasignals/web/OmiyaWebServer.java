package jp.omiyalab.omiyasignals.web;

import com.shanhaii.omiyadashpanels.consist.ConsistService;

import jp.omiyalab.omiyasignals.network.WebUiPackets;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.OmiyaSignals;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import jp.omiyalab.omiyasignals.data.DispatchLog;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.data.WebAccessSavedData;
import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import jp.omiyalab.omiyasignals.model.RailLine;
import jp.omiyalab.omiyasignals.model.PassengerSigns;
import jp.omiyalab.omiyasignals.model.LineLayout;
import jp.omiyalab.omiyasignals.model.StationApproach;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.model.StationZone;
import jp.omiyalab.omiyasignals.model.ZonePoint;
import jp.omiyalab.omiyasignals.model.SignalSection;
import jp.omiyalab.omiyasignals.model.TimetableEntry;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import jp.omiyalab.omiyasignals.network.WebUiOpenPayload;

public class OmiyaWebServer {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MinecraftServer minecraftServer;
    private final OmiyaConfig config;
    private final DispatchSavedData data;
    private final WebAccessSavedData access;
    private final RailSnapshotService snapshots;
    private final StationRouteService stationRoutes;

    private HttpServer server;
    private ExecutorService executor;
    private final Map<String, UUID> sessions = new ConcurrentHashMap<>();

    private record Principal(UUID player, String name, WebAccessSavedData.Role role, boolean admin) {}

    public OmiyaWebServer(
        MinecraftServer minecraftServer,
        OmiyaConfig config,
        DispatchSavedData data,
        RailSnapshotService snapshots,
        StationRouteService stationRoutes
    ) {
        this.minecraftServer = minecraftServer;
        this.config = config;
        this.data = data;
        this.access = WebAccessSavedData.get(minecraftServer);
        this.snapshots = snapshots;
        this.stationRoutes = stationRoutes;
    }

    /** Issue a short-lived-per-server browser session to the logging-in player. */
    public void openFor(ServerPlayer player) {
        if (!player.connection.hasChannel(WebUiOpenPayload.TYPE)) return;
        if (server == null && !(player.connection.hasChannel(WebUiPackets.Request.TYPE) && player.connection.hasChannel(WebUiPackets.Reply.TYPE))) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "调度网页未启动，请服主检查 config/omiyasignals.json 的监听地址、端口和服务端日志。"));
            return;
        }
        access.bind(player);
        sessions.entrySet().removeIf(entry -> entry.getValue().equals(player.getUUID()));
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, player.getUUID());
        String origin = config.publicAddress;
        if (origin == null || origin.isBlank()) origin = "http://__SERVER_HOST__:" + config.port;
        if (!origin.contains("://")) origin = "http://" + origin;
        String url = server == null ? "" : origin + "/#token=" + token;
        PacketDistributor.sendToPlayer(player, new WebUiOpenPayload(url, roleName(principalFor(player)), player.getGameProfile().getName()));
    }

    public void closeFor(ServerPlayer player) {
        sessions.entrySet().removeIf(entry -> entry.getValue().equals(player.getUUID()));
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(config.bindAddress, config.port), 64);
            executor = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(executor);
            server.createContext("/", this::handle);
            server.start();
            OmiyaSignals.LOGGER.info("Omiya Signals WebUI is ready (token: config/omiyasignals.json)");
            for (String address : accessibleAddresses()) {
                OmiyaSignals.LOGGER.info("Omiya Signals WebUI: http://{}:{}", address, config.port);
            }
        } catch (IOException error) {
            server = null;
            OmiyaSignals.LOGGER.error("Unable to start Omiya Signals WebUI on {}:{}", config.bindAddress, config.port, error);
        }
    }

    private List<String> accessibleAddresses() {
        if (!"0.0.0.0".equals(config.bindAddress) && !"::".equals(config.bindAddress)) {
            return List.of(config.bindAddress);
        }

        List<String> addresses = new ArrayList<>();
        addresses.add("127.0.0.1");
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback() || network.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> networkAddresses = network.getInetAddresses();
                while (networkAddresses.hasMoreElements()) {
                    InetAddress address = networkAddresses.nextElement();
                    String host = address.getHostAddress();
                    if (!address.isLoopbackAddress() && host.indexOf(':') < 0) {
                        addresses.add(host);
                    }
                }
            }
        } catch (SocketException error) {
            OmiyaSignals.LOGGER.debug("Unable to list WebUI network addresses", error);
        }
        return addresses.stream().distinct().toList();
    }

    public void stop() {
        if (server != null) {
            server.stop(1);
            server = null;
        }
        if (executor != null) {
            executor.shutdown();
            executor = null;
        }
        sessions.clear();
    }

    private void handle(HttpExchange exchange) {
        try {
            addCommonHeaders(exchange);
            if ("OPTIONS".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/api/")) {
                Principal principal = authenticate(exchange);
                if (principal == null) {
                    json(exchange, 401, error("unauthorized", "Access token is missing or invalid"));
                    return;
                }
                String method = exchange.getRequestMethod();
                authorize(principal, path, method);
                byte[] body = "POST".equals(method) ? readBody(exchange, path) : new byte[0];
                URI uri = exchange.getRequestURI();
                var result = minecraftServer.submit(() -> dispatch(uri, method, body, authenticate(exchange)));
                ApiReply reply;
                try {
                    reply = result.get(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    result.cancel(false);
                    throw new ApiException(503, "Server operation interrupted");
                } catch (TimeoutException timeout) {
                    result.cancel(false);
                    throw new ApiException(503, "Minecraft server is not responding");
                }
                rawJson(exchange, reply.status(), reply.json());
                return;
            }
            handleStatic(exchange, path);
        } catch (ApiException error) {
            safeJson(exchange, error.status(), error("request_error", error.getMessage()));
        } catch (Exception error) {
            OmiyaSignals.LOGGER.error("Web request failed: {} {}", exchange.getRequestMethod(), exchange.getRequestURI().getPath(), error);
            safeJson(exchange, 500, error("internal_error", "Internal server error"));
        } finally {
            exchange.close();
        }
    }

    record ApiReply(int status, String json) {}

    /** Game packets derive their identity from the authenticated connection. */
    ApiReply gameRequest(ServerPlayer player, URI uri, String method, byte[] body) {
        Principal principal = minecraftServer.getPlayerList().getPlayer(player.getUUID()) == player ? principalFor(player) : null;
        return dispatch(uri, method, body, principal);
    }

    void checkGameAccess(ServerPlayer player, URI uri, String method) {
        if (minecraftServer.getPlayerList().getPlayer(player.getUUID()) != player) throw new ApiException(401, "登录已失效");
        authorize(principalFor(player), uri.getPath(), method);
    }

    private void authorize(Principal principal, String path, String method) {
        if (principal == null) throw new ApiException(401, "登录已失效");
        if (!method.equals("GET") && !principal.admin() && principal.role() != WebAccessSavedData.Role.DISPATCHER)
            throw new ApiException(403, "游客模式为只读权限");
        if (path.equals("/api/v1/access")) requireAdmin(principal);
    }

    private ApiReply dispatch(URI uri, String method, byte[] body, Principal principal) {
        try {
            authorize(principal, uri.getPath(), method);
            return new ApiReply(200, handleApi(uri, method, body, principal));
        } catch (ApiException error) {
            return new ApiReply(error.status(), GSON.toJson(error("request_error", error.getMessage())));
        } catch (Exception error) {
            OmiyaSignals.LOGGER.error("Dispatch request failed: {} {}", method, uri.getPath(), error);
            return new ApiReply(500, GSON.toJson(error("internal_error", "Internal server error")));
        }
    }

    private String handleApi(URI uri, String method, byte[] body, Principal principal) throws IOException {
        String path = uri.getPath();
        if (path.equals("/api/v1/session") && method.equals("GET")) {
            return GSON.toJson(sessionSnapshot(principal));
        }
        if (path.equals("/api/v1/access") && method.equals("GET")) {
            return GSON.toJson(accessSnapshot());
        }
        if (path.equals("/api/v1/access") && method.equals("POST")) {
            JsonObject request = readObject(body);
            return GSON.toJson(updateAccess(request));
        }
        if (path.equals("/api/v1/operations") && method.equals("GET")) {
            return GSON.toJson(operationsSnapshot());
        }
        if(path.equals("/api/v1/operations/placement") && method.equals("GET")){
            String preview = query(uri).get("preview");
            if (preview != null) {
                try {
                    return GSON.toJson(ConsistService.preview(minecraftServer, preview));
                } catch (IOException | IllegalArgumentException e) {
                    throw new ApiException(400, e.getMessage());
                }
            }
            var result=new JsonObject();
            result.add("catalog",ConsistService.catalog(minecraftServer));
            result.add("points",ConsistService.points(minecraftServer));
            return GSON.toJson(result);
        }
        if(path.startsWith("/api/v1/operations/recordings/")&&method.equals("GET")){
            UUID id=uuid(path.substring("/api/v1/operations/recordings/".length()),"recording id");
            int page;try{page=Integer.parseInt(query(uri).getOrDefault("page","0"));}catch(NumberFormatException invalid){throw new ApiException(400,"录制页码无效");}
            try{return GSON.toJson(com.shanhaii.omiyadashpanels.operations.TimetableRecorder.get(minecraftServer).detail(id,page));}catch(IllegalArgumentException invalid){throw new ApiException(404,invalid.getMessage());}
        }
        if (path.startsWith("/api/v1/operations/") && method.equals("POST")) {
            JsonObject request = readObject(body);
            return GSON.toJson(operation(path, request));
        }
        if ("GET".equals(method) && "/api/v1/health".equals(path)) {
            JsonObject result = new JsonObject();
            result.addProperty("status", "ok");
            result.addProperty("minecraft", "1.21.1");
            result.addProperty("apiVersion", "v1");
            return GSON.toJson(result);
        }
        if ("GET".equals(method) && "/api/v1/topology".equals(path)) {
            return snapshots.topologyJson();
        }
        if ("GET".equals(method) && "/api/v1/state".equals(path)) {
            return snapshots.stateJson();
        }
        if ("GET".equals(method) && path.startsWith("/api/v1/station-signs/")) {
            var id=uuid(path.substring("/api/v1/station-signs/".length()),"stationId");
            return jp.omiyalab.omiyasignals.api.StationSigns.snapshotV1(minecraftServer,id).toString();
        }
        if ("GET".equals(method) && "/api/v1/openapi.json".equals(path)) {
            try (InputStream input = OmiyaWebServer.class.getResourceAsStream("/web/openapi.json")) {
                return new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        if ("POST".equals(method) && "/api/v1/sections".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(updateSection(request));
        }
        if ("POST".equals(method) && "/api/v1/stations/track-preview".equals(path)) {
            var request = readObject(body);
            var zone = data.getStation(uuid(requiredString(request,"stationId"),"stationId"));
            if (zone == null) throw new ApiException(404,"车站已删除");
            try { return GSON.toJson(snapshots.signalSections().berthSpans(zone,signalEndpoints(request),null)); }
            catch (IllegalArgumentException e) { throw new ApiException(400,e.getMessage()); }
        }
        if ("POST".equals(method) && "/api/v1/signal-intervals/preview".equals(path)) {
            JsonObject request = readObject(body);
            try {
                var preview = snapshots.signalSections().preview(signalEndpoints(request),
                        request.has("direction") ? requiredString(request, "direction") : "up");
                JsonObject reply = GSON.toJsonTree(preview).getAsJsonObject();
                reply.addProperty("topologyRevision", snapshots.topologyRevision());
                return GSON.toJson(reply);
            } catch (IllegalArgumentException invalid) {
                throw new ApiException(400, invalid.getMessage());
            }
        }
        if ("POST".equals(method) && "/api/v1/signal-intervals".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(putSignalSection(request));
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/signal-intervals/")) {
            UUID id = uuid(path.substring("/api/v1/signal-intervals/".length()), "section id");
            if (!data.removeSignalSection(id)) throw new ApiException(404, "Signal section does not exist");
            DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "signal.delete", id.toString(), "删除有方向信号区间");
            snapshots.rebuildState(minecraftServer, data);
            return GSON.toJson(ok());
        }
        if ("POST".equals(method) && "/api/v1/switches".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(updateSwitch(request));
        }
        if ("POST".equals(method) && "/api/v1/switches/reset".equals(path)) {
            return GSON.toJson(resetSwitches());
        }
        if ("POST".equals(method) && "/api/v1/line-layout".equals(path)) {
            var request = readObject(body);
            var line = data.getLine(uuid(requiredString(request, "lineId"), "lineId"));
            if (line == null) throw new ApiException(404, "线路已删除");
            LineLayout submitted;
            try {
                if (!request.has("revision")) throw new IllegalArgumentException();
                submitted = GSON.fromJson(request, LineLayout.class);
            } catch (RuntimeException invalid) {
                throw new ApiException(400, "线路布局格式或坐标无效");
            }
            if (submitted.revision() != line.layout().revision())
                throw new ApiException(409, "其他调度员已修改布局，请取消编辑后重新打开");
            var layout = new LineLayout(submitted.revision() + 1, submitted.stations(), submitted.sections());
            data.putLine(new RailLine(line.id(), line.name(), line.color(), line.edgeIds(), line.endpointIds(), layout, line.passenger()));
            snapshots.rebuildState(minecraftServer, data);
            return GSON.toJson(layout);
        }
        if ("POST".equals(method) && "/api/v1/station-layout".equals(path)) {
            var request=readObject(body);var id=uuid(requiredString(request,"stationId"),"stationId");
            if(data.getStation(id)==null)throw new ApiException(404,"车站不存在");
            var old=data.layouts().getOrDefault(id,jp.omiyalab.omiyasignals.model.YardLayout.EMPTY);
            if(request.get("revision").getAsInt()!=old.revision())throw new ApiException(409,"其他调度员已修改站场图，请重新载入");
            try{data.putLayout(id,jp.omiyalab.omiyasignals.model.YardLayout.parse(request,old.revision()+1));}
            catch(RuntimeException invalid){throw new ApiException(400,"站场图格式或坐标无效");}
            snapshots.rebuildState(minecraftServer,data);return GSON.toJson(ok());
        }
        if ("POST".equals(method) && "/api/v1/stations".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(putStation(request));
        }
        if ("POST".equals(method) && "/api/v1/train-groups".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(updateTrainGroup(request));
        }
        if ("POST".equals(method) && ("/api/v1/station-routes/open".equals(path) || "/api/v1/station-routes/preview".equals(path))) {
            JsonObject request = readObject(body);
            return GSON.toJson(openStationRoute(request,path.endsWith("/open")));
        }
        if ("POST".equals(method) && "/api/v1/station-routes/release".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(releaseStationRoute(request));
        }
        if ("POST".equals(method) && "/api/v1/timetable".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(putTimetable(request));
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/timetable/")) {
            UUID id = uuid(path.substring("/api/v1/timetable/".length()), "timetable id");
            return GSON.toJson(deleteTimetable(id));
        }
        if ("GET".equals(method) && "/api/v1/logs".equals(path)) {
            return GSON.toJson(objectWith("logs", GSON.toJsonTree(data.logs())));
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/stations/")) {
            UUID id = uuid(path.substring("/api/v1/stations/".length()), "station id");
            return GSON.toJson(deleteStation(id));
        }
        if ("POST".equals(method) && "/api/v1/lines".equals(path)) {
            JsonObject request = readObject(body);
            return GSON.toJson(putLine(request));
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/lines/")) {
            UUID id = uuid(path.substring("/api/v1/lines/".length()), "line id");
            return GSON.toJson(deleteLine(id));
        }
        throw new ApiException(404, "API endpoint not found");
    }

    private JsonObject operationsSnapshot(){
        var result=com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(minecraftServer).snapshot();
        result.add("pendingMatches",com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.pendingMatches(minecraftServer));
        result.add("recordings",com.shanhaii.omiyadashpanels.operations.TimetableRecorder.get(minecraftServer).summaries());
        result.add("vehicleEnds",com.shanhaii.omiyadashpanels.operations.VehicleEnds.snapshot(minecraftServer));
        result.add("parkingMarkers",com.shanhaii.omiyadashpanels.operations.ParkingMarkers.get(minecraftServer).snapshot());return result;
    }

    private JsonObject updateSection(JsonObject request) {
        UUID id = uuid(requiredString(request, "sectionId"), "sectionId");
        if (!com.simibubi.create.Create.RAILWAYS.signalEdgeGroups.containsKey(id)) {
            throw new ApiException(404, "Signal section does not exist");
        }
        boolean closed = requiredBoolean(request, "closed");
        data.setSectionClosed(id, closed);
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, closed ? "section.close" : "section.open", id.toString(), closed ? "封锁原生信号区间" : "开放原生信号区间");
        snapshots.rebuildState(minecraftServer, data);
        JsonObject result = ok();
        result.addProperty("sectionId", id.toString());
        result.addProperty("closed", closed);
        return result;
    }

    private JsonObject operation(String path, JsonObject request) {
        var operations = com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(minecraftServer);
        try {
            switch (path) {
                case "/api/v1/operations/clock" -> operations.configureClock(minecraftServer.overworld(),
                        optionalClockInteger(request, "realSecondsPerDay"), optionalClockInteger(request, "alignSecond"));
                case "/api/v1/operations/finish-recording" -> com.shanhaii.omiyadashpanels.operations.TimetableRecorder.get(minecraftServer).finishFromWeb(minecraftServer,UUID.fromString(request.get("id").getAsString()));
                case "/api/v1/operations/remove-recording" -> com.shanhaii.omiyadashpanels.operations.TimetableRecorder.get(minecraftServer).remove(UUID.fromString(request.get("id").getAsString()));
                case "/api/v1/operations/marker" -> {
                    var markers=com.shanhaii.omiyadashpanels.operations.ParkingMarkers.get(minecraftServer);
                    var id=UUID.fromString(request.get("id").getAsString());
                    if(request.has("remove")&&request.get("remove").getAsBoolean())markers.remove(id);
                    else {var old=markers.get(id);if(old==null)throw new IllegalArgumentException("停车标不存在");
                        markers.edit(id,request.get("name").getAsString(),request.get("reverse").getAsBoolean(),request.get("position").getAsDouble(),
                            request.has("purpose")?request.get("purpose").getAsString():old.purpose(),
                            request.has("stationId")?(request.get("stationId").isJsonNull()?null:UUID.fromString(request.get("stationId").getAsString())):old.stationId(),
                            request.has("trackId")?(request.get("trackId").isJsonNull()?null:UUID.fromString(request.get("trackId").getAsString())):old.trackId(),data);
                    }
                    com.shanhaii.omiyadashpanels.operations.MarkerPackets.broadcast(minecraftServer);
                }
                case "/api/v1/operations/routes" -> operations.putRoute(request);
                case "/api/v1/operations/estimate" -> {
                    return com.shanhaii.omiyadashpanels.operations.TimetableTiming.estimate(request,operations.clockRate());
                }
                case "/api/v1/operations/pathfind" -> {
                    if(request.has("via"))return GSON.toJsonTree(com.shanhaii.omiyadashpanels.operations.OperationalPathfinder.through(request)).getAsJsonObject();
                    return GSON.toJsonTree(com.shanhaii.omiyadashpanels.operations.OperationalPathfinder.find(request)).getAsJsonObject();
                }
                case "/api/v1/operations/validate", "/api/v1/operations/publish" -> {
                    var id = UUID.fromString(request.get("id").getAsString());
                    var validation = com.shanhaii.omiyadashpanels.operations.OperationalRouteValidator.validate(operations.route(id),data,operations.clockRate(),minecraftServer);
                    if(path.endsWith("/validate")) return GSON.toJsonTree(validation).getAsJsonObject();
                    if(!validation.valid())throw new IllegalArgumentException(String.join("；",validation.errors()));
                    operations.publish(id,request.get("expectedRevision").getAsInt());
                }
                case "/api/v1/operations/depart-now" -> operations.departNow(UUID.fromString(request.get("id").getAsString()));
                case "/api/v1/operations/run" -> operations.controlRun(UUID.fromString(request.get("id").getAsString()),request.get("action").getAsString());
                case "/api/v1/operations/prune" -> operations.pruneCompleted(request.get("keep").getAsInt());
                case "/api/v1/operations/services" -> {
                    var plan=request.getAsJsonObject("placement");
                    boolean library=plan!=null && plan.has("source") && java.util.Set.of("blueprint","consist").contains(plan.get("source").getAsString());
                    operations.putService(request,library ? ConsistService.catalog(minecraftServer) : new com.google.gson.JsonArray());
                }
                case "/api/v1/operations/remove-service" -> operations.removeService(UUID.fromString(request.get("id").getAsString()));
                default -> throw new ApiException(404, "Operation endpoint not found");
            }
        } catch (com.shanhaii.omiyadashpanels.operations.RailwayOperations.RevisionConflict conflict) {
            throw new ApiException(409, conflict.getMessage());
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException invalid) {
            throw new ApiException(400, invalid.getMessage() == null ? "运行配置字段缺失或格式无效" : invalid.getMessage());
        }
        return operationsSnapshot();
    }

    private Integer optionalClockInteger(JsonObject request, String key) {
        if (!request.has(key)) return null;
        var value = request.get(key);
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try { return value.getAsBigDecimal().intValueExact(); }
            catch (NumberFormatException | ArithmeticException ignored) {}
        }
        throw new IllegalArgumentException(key + " 必须为整数");
    }

    private void checkSignalTopology(JsonObject request) {
        if (request.has("topologyRevision") && request.get("topologyRevision").getAsLong() != snapshots.topologyRevision())
            throw new ApiException(409, "轨道已变化，请刷新地图后重新确认区间");
    }

    private List<String> signalEndpoints(JsonObject request) {
        if (!request.has("endpointIds") || !request.get("endpointIds").isJsonArray()) throw new ApiException(400, "endpointIds must be an array");
        List<String> endpoints = new ArrayList<>();
        for (JsonElement element : request.getAsJsonArray("endpointIds")) {
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
                throw new ApiException(400, "endpointIds must contain strings");
            endpoints.add(bounded(element.getAsString(), "endpointId", 1200));
        }
        if (endpoints.size() < 2) throw new ApiException(400, "请选择至少两个不同的端点");
        return endpoints;
    }

    private JsonObject putSignalSection(JsonObject request) {
        UUID id = optionalUuid(request, "id");
        SignalSection existing = id == null ? null : data.getSignalSection(id);
        if (id != null && existing == null) throw new ApiException(404, "Signal interval does not exist");
        String label = name(request, "name");
        String group = request.has("group") || existing == null ? optionalGroup(request) : existing.group();
        String color = request.has("color") ? color(request, "color") : existing == null ? SignalSection.DEFAULT_COLOR : existing.color();
        if (existing != null && request.keySet().stream().allMatch(Set.of("id", "name", "group", "color")::contains)) {
            return signalSectionSaved(data.putSignalSection(existing.withLabel(label, group, color)), false);
        }
        List<String> edgeIds = new ArrayList<>();
        if (request.has("edgeIds")) {
            if (!request.get("edgeIds").isJsonArray()) throw new ApiException(400, "edgeIds must be an array");
            JsonArray array = request.getAsJsonArray("edgeIds");
            if (array.size() > 256) throw new ApiException(400, "A signal interval can contain at most 256 tracks");
            for (JsonElement edge : array) {
                if (!edge.isJsonPrimitive() || !edge.getAsJsonPrimitive().isString()) throw new ApiException(400, "edgeIds must contain strings");
                edgeIds.add(bounded(edge.getAsString(), "edgeId", 1200));
            }
        }
        boolean closed = request.has("closed") ? requiredBoolean(request, "closed") : existing != null && existing.closed();
        try {
            snapshots.rebuildTopology();
            String previewKey = request.has("previewKey") ? requiredString(request, "previewKey") : null;
            if (previewKey == null) checkSignalTopology(request); // Older clients only supply the map revision.
            UUID sectionId = id == null ? UUID.randomUUID() : id;
            String direction = requiredString(request, "direction");
            SignalSection definition;
            if (request.has("endpointIds")) {
                List<String> endpoints = signalEndpoints(request);
                definition = new SignalSection(sectionId, label, direction, endpoints.getFirst(), endpoints.getLast(), edgeIds, closed, endpoints, group, color);
            } else {
                definition = new SignalSection(sectionId, label, direction,
                    bounded(requiredString(request, "startNodeId"), "startNodeId", 512),
                    bounded(requiredString(request, "endNodeId"), "endNodeId", 512), edgeIds, closed, List.of(), group, color);
            }
            return signalSectionSaved(snapshots.signalSections().configure(definition, data, previewKey), existing == null);
        } catch (jp.omiyalab.omiyasignals.rail.SignalSectionService.PreviewChanged changed) {
            throw new ApiException(409, changed.getMessage());
        } catch (IllegalArgumentException error) {
            throw new ApiException(400, error.getMessage());
        }
    }

    private JsonObject signalSectionSaved(SignalSection saved, boolean created) {
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, created ? "signal.create" : "signal.update",
                saved.id().toString(), saved.name() + " / " + ("down".equals(saved.direction()) ? "下行" : "上行")
                + (saved.closed() ? " / 封锁" : ""));
        snapshots.rebuildState(minecraftServer, data);
        return objectWith("signalSection", GSON.toJsonTree(saved));
    }

    private JsonObject updateSwitch(JsonObject request) {
        String nodeId = bounded(requiredString(request, "nodeId"), "nodeId", 512);
        JsonElement routeElement = request.get("routeId");
        String routeId = routeElement == null || routeElement.isJsonNull() ? null : bounded(routeElement.getAsString(), "routeId", 1200);
        if (!snapshots.isValidRoute(nodeId, routeId)) {
            throw new ApiException(400, "Unknown route for this junction");
        }
        if (data.activeStationRoutes().values().stream().anyMatch(r->r.switches().containsKey(nodeId)
                && !java.util.Objects.equals(routeId,r.switches().get(nodeId))))
            throw new ApiException(409,"道岔被已开通进路锁闭 "+nodeId);
        if (!java.util.Objects.equals(routeId,data.getSwitchRoute(nodeId)) && snapshots.placementLocksTurnout(data,nodeId))
            throw new ApiException(409,"道岔所在轨段正在整列放车，请等待作业释放 "+nodeId);
        data.setSwitchRoute(nodeId, routeId);
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, routeId == null ? "switch.auto" : "switch.set", nodeId, routeId == null ? "恢复自动" : routeId);
        DispatchManager.rerouteCreateTrains();
        snapshots.rebuildState(minecraftServer, data);
        JsonObject result = ok();
        result.addProperty("nodeId", nodeId);
        if (routeId == null) {
            result.add("routeId", null);
        } else {
            result.addProperty("routeId", routeId);
        }
        return result;
    }

    private JsonObject resetSwitches() {
        int resetCount = data.resetUnlockedSwitchRoutes(node -> snapshots.placementLocksTurnout(data,node));
        int lockedCount = data.switchRoutes().size();
        if (resetCount > 0) {
            DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "switch.reset", "all",
                "全图恢复自动 " + resetCount + " 个，进路锁闭 " + lockedCount + " 个");
            DispatchManager.rerouteCreateTrains();
        }
        snapshots.rebuildState(minecraftServer, data);
        JsonObject result = ok();
        result.addProperty("resetCount", resetCount);
        result.addProperty("lockedCount", lockedCount);
        return result;
    }

    private <T> T passenger(JsonObject request, T previous, Class<T> type) {
        if (!request.has("passenger")) return previous;
        try {
            if (request.has("previousPassenger") && !java.util.Objects.equals(previous, PassengerSigns.parse(request.get("previousPassenger"), type)))
                throw new ApiException(409, "旅客属性已被修改，请重新打开编辑器");
            return PassengerSigns.parse(request.get("passenger"), type);
        } catch (ApiException conflict) { throw conflict; }
        catch (RuntimeException invalid) { throw new ApiException(400, "旅客属性格式或端点无效"); }
    }

    private JsonObject putStation(JsonObject request) {
        UUID id = optionalUuid(request, "id");
        StationZone existing = id == null ? null : data.getStation(id);
        List<ZonePoint> polygon = request.has("polygon")
            ? parsePolygon(request.getAsJsonArray("polygon"))
            : existing == null ? List.of() : existing.polygon();
        double minX = polygon.stream().mapToDouble(ZonePoint::x).min().orElseGet(() -> finite(request, "minX"));
        double minZ = polygon.stream().mapToDouble(ZonePoint::z).min().orElseGet(() -> finite(request, "minZ"));
        double maxX = polygon.stream().mapToDouble(ZonePoint::x).max().orElseGet(() -> finite(request, "maxX"));
        double maxZ = polygon.stream().mapToDouble(ZonePoint::z).max().orElseGet(() -> finite(request, "maxZ"));
        List<StationApproach> approaches = request.has("approaches")
            ? parseApproaches(request.getAsJsonArray("approaches"))
            : existing == null ? List.of() : existing.approaches();
        List<StationTrack> tracks = request.has("tracks")
            ? parseTracks(request.getAsJsonArray("tracks"))
            : existing == null ? List.of() : existing.tracks();
        StationZone station = new StationZone(
            id == null ? UUID.randomUUID() : id,
            name(request, "name"), color(request, "color"), optionalGroup(request),
            existing == null ? Level.OVERWORLD.location().toString() : existing.dimension(), polygon,
            minX, minZ, maxX, maxZ, approaches, tracks, passenger(request, existing == null ? null : existing.passenger(), PassengerSigns.Station.class)
        );
        var zone = station.normalized();
        List<StationTrack> resolved = new ArrayList<>();
        for (var track : tracks) {
            if (track.endpointIds().isEmpty() && track.sectionId() == null) { resolved.add(track); continue; }
            try { resolved.add(track.withSpans(snapshots.signalSections().berthSpans(zone,track.endpointIds(),track.sectionId()))); }
            catch (IllegalArgumentException e) {
                var old = existing == null ? null : existing.tracks().stream().filter(t -> t.id().equals(track.id())).findFirst().orElse(null);
                if (old == null || !java.util.Objects.equals(old.sectionId(),track.sectionId()) || track.sectionId()==null || !old.edgeIds().isEmpty())
                    throw new ApiException(400,track.name()+" · "+e.getMessage());
                resolved.add(track.withSpans(List.of()));
            }
        }
        StationZone saved = data.putStation(zone.withTracks(resolved));
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, existing == null ? "station.create" : "station.update", saved.id().toString(), saved.name());
        snapshots.rebuildState(minecraftServer, data);
        return objectWith("station", GSON.toJsonTree(saved));
    }

    private jp.omiyalab.omiyasignals.model.SignalPoint routeHead(JsonObject request,String key,UUID stationId){
        if(!request.has(key)||request.get(key).isJsonNull())return null;
        var station=data.getStation(stationId);
        if(station==null)throw new IllegalArgumentException("车站不存在");
        var pos=net.minecraft.core.BlockPos.of(Long.parseLong(requiredString(request,key)));
        var level=minecraftServer.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.parse(station.dimension())));
        if(level==null || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity be)
                || be.effectiveSource().startsWith("m;"))throw new IllegalArgumentException("所选终端或始端信号机不可用");
        var point=snapshots.signalSections().locate(be);
        if(point==null || !(station.contains(pos.getX()+.5,pos.getZ()+.5) || station.approaches().stream().anyMatch(a->a.edgeId().equals(point.edge())) ||
                station.tracks().stream().anyMatch(t->t.edgeIds().contains(point.edge()))))throw new IllegalArgumentException("信号机没有绑定到本站轨道");
        return point;
    }

    private JsonObject openStationRoute(JsonObject request,boolean commit) {
        UUID stationId = uuid(requiredString(request, "stationId"), "stationId");
        try {
            var origin=routeHead(request,"originHead",stationId);var terminal=routeHead(request,"terminalHead",stationId);
            boolean departure=request.has("departure") && requiredBoolean(request,"departure");
            var entryPoint=departure?terminal:origin;var trackPoint=departure?origin:terminal;
            UUID approachId=request.has("approachId")&&!request.get("approachId").isJsonNull()?uuid(requiredString(request,"approachId"),"approachId")
                    : entryPoint==null?null:UUID.nameUUIDFromBytes(("mast:"+entryPoint.block()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UUID trackId=request.has("trackId")&&!request.get("trackId").isJsonNull()?uuid(requiredString(request,"trackId"),"trackId")
                    : trackPoint==null?null:UUID.nameUUIDFromBytes(("mast:"+trackPoint.block()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(approachId==null||trackId==null)throw new IllegalArgumentException("请选择始端及终端");
            if(origin!=null){
                var world=minecraftServer.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        net.minecraft.resources.ResourceLocation.parse(data.getStation(stationId).dimension())));
                var head=(jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity)world.getBlockEntity(net.minecraft.core.BlockPos.of(Long.parseLong(origin.block())));
                String[] fields=head.diagramSource().split(";",-1);
                if(fields.length==4 && (fields[0].equals("r") || fields[0].equals("d"))){
                    UUID entry=departure?trackId:approachId, goal=departure?approachId:trackId;
                    if(!fields[0].equals(departure?"d":"r") || !fields[1].equals(stationId.toString()) || !fields[2].equals(entry.toString())
                            || !fields[3].equals("*") && !java.util.Arrays.asList(fields[3].split(",")).contains(goal.toString()))
                        throw new IllegalArgumentException("始端信号机未绑定这条进路");
                }
            }
            List<String> expected=request.has("path")?request.getAsJsonArray("path").asList().stream().map(JsonElement::getAsString).toList():null;
            var route = stationRoutes.prepareRoute(data, stationId, approachId, trackId, request.has("departure") && requiredBoolean(request,"departure") ? "departure" : request.has("coupling") && requiredBoolean(request,"coupling") ? "coupling" : "manual", minecraftServer.getTickCount(),expected,commit,origin,terminal);
            if(!commit)return GSON.toJsonTree(route).getAsJsonObject();
            StationZone station = data.getStation(stationId);
            DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "route.open", route.id().toString(),
                routeDetail(station, approachId, trackId, departure?"departure":"manual"));
            snapshots.rebuildState(minecraftServer, data);
            return objectWith("route", GSON.toJsonTree(route));
        } catch (StationRouteService.RouteBlocked error) {
            if (commit) throw new ApiException(409,error.getMessage());
            var response=new JsonObject();
            response.addProperty("message",error.getMessage());
            response.add("conflict",GSON.toJsonTree(error.issue));
            return response;
        } catch (IllegalArgumentException error) {
            throw new ApiException(400, error.getMessage());
        }
    }

    private JsonObject releaseStationRoute(JsonObject request) {
        boolean force = request.has("force") && request.get("force").getAsBoolean();
        if (request.has("routeId") && !request.get("routeId").isJsonNull()) {
            UUID routeId = uuid(requiredString(request, "routeId"), "routeId");
            ActiveStationRoute current = data.getActiveRoute(routeId);
            if (!stationRoutes.requestRelease(data, routeId, minecraftServer.getTickCount(), force)) {
                throw new ApiException(404, "Station route does not exist");
            }
            ActiveStationRoute after = data.getActiveRoute(routeId);
            String action = force ? "route.force-release"
                : after != null && ActiveStationRoute.PHASE_DELAY.equals(after.phase()) ? "route.delay"
                : "route.release";
            DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, action, routeId.toString(),
                routeDetail(data.getStation(current == null ? null : current.stationId()),
                    current == null ? null : current.approachId(),
                    current == null ? null : current.trackId(),
                    current == null ? "" : current.phase()));
            snapshots.rebuildState(minecraftServer, data);
            JsonObject result = ok();
            result.addProperty("delayed", "route.delay".equals(action));
            result.addProperty("action", action);
            return result;
        } else {
            UUID stationId = uuid(requiredString(request, "stationId"), "stationId");
            if (!stationRoutes.requestReleaseStation(data, stationId, minecraftServer.getTickCount(), force)) {
                throw new ApiException(404, "Station has no locked routes");
            }
            StationZone station = data.getStation(stationId);
            DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, force ? "route.force-release" : "route.release",
                stationId.toString(), (station == null ? "车站" : station.name()) + " 全部进路");
            snapshots.rebuildState(minecraftServer, data);
            return ok();
        }
    }

    private JsonObject putTimetable(JsonObject request) {
        UUID id = optionalUuid(request, "id");
        UUID stationId = uuid(requiredString(request, "stationId"), "stationId");
        if (data.getStation(stationId) == null) {
            throw new ApiException(404, "Station does not exist");
        }
        TimetableEntry saved = data.putTimetableEntry(new TimetableEntry(
            id == null ? UUID.randomUUID() : id,
            bounded(requiredString(request, "trainNumber").trim(), "trainNumber", 16),
            stationId,
            uuid(requiredString(request, "approachId"), "approachId"),
            uuid(requiredString(request, "trackId"), "trackId"),
            !request.has("enabled") || requiredBoolean(request, "enabled")
        ));
        StationZone station = data.getStation(stationId);
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "timetable.put", saved.id().toString(),
            saved.trainNumber() + " @ " + (station == null ? stationId : station.name()));
        snapshots.rebuildState(minecraftServer, data);
        return objectWith("entry", GSON.toJsonTree(saved));
    }

    private JsonObject deleteTimetable(UUID id) {
        if (!data.removeTimetableEntry(id)) {
            throw new ApiException(404, "Timetable entry does not exist");
        }
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "timetable.delete", id.toString(), "删除运行图项");
        snapshots.rebuildState(minecraftServer, data);
        return ok();
    }

    private JsonObject updateTrainGroup(JsonObject request) {
        String trainId = bounded(requiredString(request, "trainId").trim(), "trainId", 512);
        if (!snapshots.hasTrain(trainId)) {
            throw new ApiException(404, "Train does not exist");
        }
        String group = optionalGroup(request);
        data.setTrainGroup(trainId, group);
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "train.group", trainId, group.isEmpty() ? "取消分组" : "分组 " + group);
        snapshots.rebuildState(minecraftServer, data);
        JsonObject result = ok();
        result.addProperty("trainId", trainId);
        result.addProperty("group", group);
        return result;
    }

    private JsonObject deleteStation(UUID id) {
        if (!data.removeStation(id)) {
            throw new ApiException(404, "Station does not exist");
        }
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "station.delete", id.toString(), "删除车站");
        snapshots.rebuildState(minecraftServer, data);
        return ok();
    }

    private JsonObject putLine(JsonObject request) {
        UUID id = optionalUuid(request, "id");
        JsonArray edgeArray = request.has("edgeIds") && request.get("edgeIds").isJsonArray()
            ? request.getAsJsonArray("edgeIds") : null;
        if (edgeArray == null || edgeArray.isEmpty()) {
            throw new ApiException(400, "edgeIds must contain at least one edge");
        }
        List<String> edgeIds = edgeArray.asList().stream()
            .map(JsonElement::getAsString)
            .map(edge -> bounded(edge, "edgeId", 1200))
            .distinct()
            .toList();
        List<String> endpoints = List.of();
        if (request.has("endpointIds")) {
            if (!request.get("endpointIds").isJsonArray())
                throw new ApiException(400, "Invalid line endpoints");
            endpoints = request.getAsJsonArray("endpointIds").asList().stream()
                .map(JsonElement::getAsString).map(node -> bounded(node, "endpointId", 1200)).distinct().toList();
            if (endpoints.size() == 1) throw new ApiException(400, "Select at least two distinct endpoints");
        }
        if (request.has("topologyRevision") && request.get("topologyRevision").getAsLong() != snapshots.topologyRevision())
            throw new ApiException(409, "轨道已变化，请刷新地图后重新确认线路");
        var previous = data.getLine(id);
        RailLine saved = data.putLine(new RailLine(
            id == null ? UUID.randomUUID() : id,
            name(request, "name"), color(request, "color"), edgeIds, endpoints,
            previous == null ? LineLayout.EMPTY : previous.layout(), passenger(request, previous == null ? null : previous.passenger(), PassengerSigns.Line.class)
        ));
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI,
            id == null ? "line.create" : "line.update", saved.id().toString(),
            saved.name() + " / " + saved.edgeIds().size() + " 边");
        snapshots.rebuildState(minecraftServer, data);
        return objectWith("line", GSON.toJsonTree(saved));
    }

    private JsonObject deleteLine(UUID id) {
        if (!data.removeLine(id)) {
            throw new ApiException(404, "Line does not exist");
        }
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "line.delete", id.toString(), "删除线路");
        snapshots.rebuildState(minecraftServer, data);
        return ok();
    }

    public static int bodyLimit(String path) {
        if (path.equals("/api/v1/lines")) return Integer.MAX_VALUE;
        return path.equals("/api/v1/operations/routes") ? 256 * 1024 : MAX_BODY_BYTES;
    }

    private static byte[] readBody(HttpExchange exchange, String path) throws IOException {
        int limit = bodyLimit(path);
        if (limit == Integer.MAX_VALUE) return exchange.getRequestBody().readAllBytes();
        byte[] body = exchange.getRequestBody().readNBytes(limit + 1);
        if (body.length > limit) throw new ApiException(413, "Request body is too large");
        return body;
    }

    private JsonObject readObject(byte[] body) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                throw new ApiException(400, "JSON object expected");
            }
            return parsed.getAsJsonObject();
        } catch (RuntimeException error) {
            if (error instanceof ApiException apiError) {
                throw apiError;
            }
            throw new ApiException(400, "Invalid JSON request");
        }
    }

    public static void handleStatic(HttpExchange exchange, String path) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            throw new ApiException(405, "Method not allowed");
        }
        switch (path) {
            case "/", "/index.html" -> resource(exchange, "/web/index.html", "text/html; charset=utf-8");
            case "/operations" -> resource(exchange, "/web/index.html", "text/html; charset=utf-8");
            case "/railway-timetable.js" -> resource(exchange, "/web/railway-timetable.js", "text/javascript; charset=utf-8");
            case "/stop-preview.js" -> resource(exchange, "/web/stop-preview.js", "text/javascript; charset=utf-8");
            case "/operations.js" -> resource(exchange, "/web/operations.js", "text/javascript; charset=utf-8");
            case "/operations.css" -> resource(exchange, "/web/operations.css", "text/css; charset=utf-8");
            case "/app.css" -> resource(exchange, "/web/app.css", "text/css; charset=utf-8");
            case "/app.js" -> resource(exchange, "/web/app.js", "text/javascript; charset=utf-8");
            case "/station-signs.js" -> resource(exchange, "/web/station-signs.js", "text/javascript; charset=utf-8");
            case "/line-overview.js" -> resource(exchange, "/web/line-overview.js", "text/javascript; charset=utf-8");
            case "/line-routing.js" -> resource(exchange, "/web/line-routing.js", "text/javascript; charset=utf-8");
            case "/line-coverage.js" -> resource(exchange, "/web/line-coverage.js", "text/javascript; charset=utf-8");
            default -> throw new ApiException(404, "Resource not found");
        }
    }

    private static void resource(HttpExchange exchange, String name, String contentType) throws IOException {
        try (InputStream input = OmiyaWebServer.class.getResourceAsStream(name)) {
            if (input == null) {
                throw new ApiException(404, "Resource not found");
            }
            byte[] bytes = input.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private Principal authenticate(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        String supplied = authorization != null && authorization.startsWith("Bearer ")
            ? authorization.substring(7).trim()
            : query(exchange.getRequestURI()).get("token");
        if (supplied == null || supplied.isBlank()) return null;
        if (MessageDigest.isEqual(config.accessToken.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8))) {
            return new Principal(null, "server-admin", WebAccessSavedData.Role.DISPATCHER, true);
        }
        UUID player = sessions.get(supplied);
        if (player == null) return null;
        if (minecraftServer.isSameThread()) return playerPrincipal(player);
        try { return minecraftServer.submit(() -> playerPrincipal(player)).get(10, TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new ApiException(503, "认证服务被中断"); }
        catch (ExecutionException | TimeoutException unavailable) { throw new ApiException(503, "服务器暂时无法验证权限"); }
    }
    private Principal playerPrincipal(UUID player) {
        ServerPlayer online = minecraftServer.getPlayerList().getPlayer(player);
        return online == null ? null : principalFor(online);
    }

    private Principal principalFor(ServerPlayer player) {
        return new Principal(player.getUUID(), player.getGameProfile().getName(), access.role(player), isLocalOwner(player.getUUID()));
    }

    /** The integrated-server owner is admin even in old worlds with a saved visitor role. */
    private boolean isLocalOwner(UUID player) {
        var owner = minecraftServer.getSingleplayerProfile();
        return !minecraftServer.isDedicatedServer() && owner != null && player.equals(owner.getId());
    }

    private static String roleName(Principal principal) {
        return principal.admin() ? "admin" : principal.role().name().toLowerCase(Locale.ROOT);
    }

    private void requireAdmin(Principal principal) {
        if (!principal.admin()) throw new ApiException(403, "只有管理员可以管理 WebUI 权限");
    }

    private JsonObject sessionSnapshot(Principal principal) {
        JsonObject result = new JsonObject();
        result.addProperty("name", principal.name());
        result.addProperty("role", roleName(principal));
        result.addProperty("admin", principal.admin());
        result.addProperty("readOnly", !principal.admin() && principal.role() == WebAccessSavedData.Role.VISITOR);
        result.addProperty("serverSynchronized", true);
        return result;
    }

    private JsonObject accessSnapshot() {
        JsonObject result = new JsonObject();
        JsonArray players = new JsonArray();
        for (WebAccessSavedData.Entry entry : access.entries(minecraftServer)) {
            JsonObject player = new JsonObject();
            player.addProperty("id", entry.player().toString());
            player.addProperty("name", entry.name());
            boolean owner = isLocalOwner(entry.player());
            player.addProperty("role", owner ? "admin" : entry.role().name().toLowerCase(Locale.ROOT));
            player.addProperty("admin", owner);
            player.addProperty("online", minecraftServer.getPlayerList().getPlayer(entry.player()) != null);
            players.add(player);
        }
        result.add("players", players);
        result.addProperty("defaultRole", "visitor");
        return result;
    }

    private JsonObject updateAccess(JsonObject request) {
        String rawId = request.has("id") ? request.get("id").getAsString().trim() : "";
        String name = request.has("name") ? request.get("name").getAsString().trim() : "";
        UUID id;
        try { id = UUID.fromString(rawId); }
        catch (IllegalArgumentException error) { throw new ApiException(400, "玩家 UUID 无效"); }
        if (isLocalOwner(id)) throw new ApiException(400, "单人存档主人固定为管理员");
        WebAccessSavedData.Role role;
        try { role = WebAccessSavedData.Role.valueOf(request.get("role").getAsString().trim().toUpperCase(Locale.ROOT)); }
        catch (RuntimeException error) { throw new ApiException(400, "角色必须是 dispatcher 或 visitor"); }
        WebAccessSavedData.Entry saved = access.put(id, name, role);
        JsonObject result = accessSnapshot();
        result.add("updated", GSON.toJsonTree(saved));
        DispatchLog.record(data, minecraftServer, DispatchLog.ACTOR_WEBUI, "webui.role", id.toString(), role.name().toLowerCase(Locale.ROOT));
        return result;
    }

    private Map<String, String> query(URI uri) {
        Map<String, String> result = new HashMap<>();
        String raw = uri.getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (String part : raw.split("&")) {
            int equals = part.indexOf('=');
            String key = equals < 0 ? part : part.substring(0, equals);
            String value = equals < 0 ? "" : part.substring(equals + 1);
            result.put(
                URLDecoder.decode(key, StandardCharsets.UTF_8),
                URLDecoder.decode(value, StandardCharsets.UTF_8)
            );
        }
        return result;
    }

    private void addCommonHeaders(HttpExchange exchange) {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Access-Control-Allow-Origin", config.allowedOrigin);
        headers.set("Access-Control-Allow-Headers", "Authorization, Content-Type");
        headers.set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'");
    }

    private void json(HttpExchange exchange, int status, JsonElement body) throws IOException {
        rawJson(exchange, status, GSON.toJson(body));
    }

    private void safeJson(HttpExchange exchange, int status, JsonElement body) {
        try {
            json(exchange, status, body);
        } catch (IOException ignored) {
        }
    }

    private void rawJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private JsonObject error(String code, String message) {
        JsonObject result = new JsonObject();
        result.addProperty("error", code);
        result.addProperty("message", message);
        return result;
    }

    private JsonObject ok() {
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        return result;
    }

    private String routeDetail(StationZone station, UUID approachId, UUID trackId, String extra) {
        String stationName = station == null ? "未知车站" : station.name();
        String approachName = "入口";
        String trackName = "股道";
        if (station != null && approachId != null) {
            approachName = station.approaches().stream()
                .filter(item -> item.id().equals(approachId)).findFirst().map(item -> item.name()).orElse("入口");
        }
        if (station != null && trackId != null) {
            trackName = station.tracks().stream()
                .filter(item -> item.id().equals(trackId)).findFirst().map(item -> item.name()).orElse("股道");
        }
        String suffix = extra == null || extra.isBlank() ? "" : " / " + extra;
        return stationName+" "+("departure".equals(extra)?trackName+" → "+approachName:approachName+" → "+trackName)+suffix;
    }

    private JsonObject objectWith(String name, JsonElement value) {
        JsonObject result = ok();
        result.add(name, value);
        return result;
    }

    private String requiredString(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new ApiException(400, key + " is required");
        }
        return object.get(key).getAsString();
    }

    private boolean requiredBoolean(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isBoolean()) {
            throw new ApiException(400, key + " is required");
        }
        return object.get(key).getAsBoolean();
    }

    private String name(JsonObject object, String key) {
        String value = bounded(requiredString(object, key).trim(), key, 64);
        if (value.isEmpty()) {
            throw new ApiException(400, key + " cannot be empty");
        }
        return value;
    }

    private String color(JsonObject object, String key) {
        String value = requiredString(object, key);
        if (!COLOR.matcher(value).matches()) {
            throw new ApiException(400, key + " must be a #RRGGBB color");
        }
        return value.toUpperCase();
    }

    private String optionalGroup(JsonObject object) {
        if (!object.has("group") || object.get("group").isJsonNull()) {
            return "";
        }
        if (!object.get("group").isJsonPrimitive() || !object.getAsJsonPrimitive("group").isString())
            throw new ApiException(400, "group must be a string");
        return bounded(object.get("group").getAsString().trim(), "group", 64);
    }

    private List<ZonePoint> parsePolygon(JsonArray array) {
        if (array == null || array.size() < 3 || array.size() > 128) {
            throw new ApiException(400, "polygon must contain 3 to 128 points");
        }
        List<ZonePoint> polygon = new ArrayList<>();
        for (JsonElement raw : array) {
            if (!raw.isJsonObject()) {
                throw new ApiException(400, "polygon point must be an object");
            }
            JsonObject point = raw.getAsJsonObject();
            polygon.add(new ZonePoint(finite(point, "x"), finite(point, "z")));
        }
        return polygon;
    }

    private List<StationApproach> parseApproaches(JsonArray array) {
        if (array == null || array.size() > 64) {
            throw new ApiException(400, "too many station approaches");
        }
        List<StationApproach> approaches = new ArrayList<>();
        for (JsonElement raw : array) {
            JsonObject entry = raw.getAsJsonObject();
            UUID id = optionalUuid(entry, "id");
            String direction = requiredString(entry, "direction").toLowerCase(Locale.ROOT);
            if (!direction.equals("up") && !direction.equals("down")) {
                throw new ApiException(400, "direction must be up or down");
            }
            approaches.add(new StationApproach(
                id == null ? UUID.randomUUID() : id,
                name(entry, "name"), direction,
                bounded(requiredString(entry, "edgeId"), "edgeId", 1200)
            ));
        }
        return approaches;
    }

    private List<StationTrack> parseTracks(JsonArray array) {
        if (array == null || array.size() > 128) {
            throw new ApiException(400, "too many station tracks");
        }
        List<StationTrack> tracks = new ArrayList<>();
        for (JsonElement raw : array) {
            JsonObject entry = raw.getAsJsonObject();
            UUID id = optionalUuid(entry, "id");
            String matchPattern = entry.has("matchPattern")
                ? bounded(entry.get("matchPattern").getAsString().trim(), "matchPattern", 256)
                : "";
            List<String> edgeIds = new ArrayList<>();
            if (entry.has("edgeIds") && entry.get("edgeIds").isJsonArray()) {
                for (JsonElement edge : entry.getAsJsonArray("edgeIds")) {
                    edgeIds.add(bounded(edge.getAsString(), "edgeId", 1200));
                }
            } else if (entry.has("edgeId")) {
                edgeIds.add(bounded(entry.get("edgeId").getAsString(), "edgeId", 1200));
            }
            edgeIds = edgeIds.stream().filter(edge -> !edge.isBlank()).distinct().toList();
            var endpoints = entry.has("endpointIds") && !entry.getAsJsonArray("endpointIds").isEmpty() ? signalEndpoints(entry) : List.<String>of();
            var section = optionalUuid(entry,"sectionId");
            if (section != null && !endpoints.isEmpty()) throw new ApiException(400,"请选择一种股道范围模式");
            if (edgeIds.isEmpty() && endpoints.isEmpty() && section == null) {
                throw new ApiException(400, "station track must contain at least one edge");
            }
            tracks.add(new StationTrack(
                id == null ? UUID.randomUUID() : id,
                name(entry, "name"), edgeIds, matchPattern, endpoints, section, List.of()
            ));
        }
        return tracks;
    }

    private double finite(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new ApiException(400, key + " is required");
        }
        double value = object.get(key).getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value) > 30_000_000) {
            throw new ApiException(400, key + " is outside the world bounds");
        }
        return value;
    }

    private String bounded(String value, String name, int max) {
        if (value == null || value.length() > max) {
            throw new ApiException(400, name + " is too long");
        }
        return value;
    }

    private UUID optionalUuid(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? uuid(object.get(key).getAsString(), key) : null;
    }

    private UUID uuid(String value, String name) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw new ApiException(400, name + " is not a valid UUID");
        }
    }
}
