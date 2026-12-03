package jp.omiyalab.omiyasignals.web;

import com.google.gson.JsonObject;
import jp.omiyalab.omiyasignals.OmiyaSignals;
import jp.omiyalab.omiyasignals.network.WebUiPackets;
import jp.omiyalab.omiyasignals.network.WebUiPackets.Request;
import jp.omiyalab.omiyasignals.network.WebUiPackets.Reply;
import net.minecraft.server.level.ServerPlayer;
import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Server-thread request assembly. Each subsequent chunk requires an acknowledgement from its recipient. */
public final class GameWebRequests {
    private final OmiyaWebServer api;
    private final Map<ServerPlayer, Map<UUID, Transfer>> sessions = new IdentityHashMap<>();
    private record Encoded(String json, byte[] bytes) {}
    private final Map<String, Encoded> snapshots = new HashMap<>();

    private static final class Transfer {
        final URI uri;
        final String method;
        SeekableByteChannel upload;
        byte[] response;
        int offset, status;
        long touched = System.nanoTime();

        Transfer(String target, String method) {
            if (!Set.of("GET", "POST", "DELETE").contains(method) || !target.startsWith("/api/v1/"))
                throw new ApiException(400, "无效的调度请求");
            try { uri = URI.create(target); }
            catch (IllegalArgumentException invalid) { throw new ApiException(400, "无效的调度地址"); }
            if (uri.getFragment() != null) throw new ApiException(400, "无效的调度地址");
            this.method = method;
        }

        void close() {
            if (upload != null) try { upload.close(); } catch (IOException ignored) {}
        }

        byte[] append(Request part) throws IOException {
            if (upload == null && part.last()) return part.bytes();
            if (upload == null) {
                var file = Files.createTempFile("omiya-web-", ".part");
                try {
                    upload = Files.newByteChannel(file, StandardOpenOption.DELETE_ON_CLOSE, StandardOpenOption.READ, StandardOpenOption.WRITE);
                } catch (IOException error) {
                    Files.deleteIfExists(file);
                    throw error;
                }
            }
            ByteBuffer chunk = ByteBuffer.wrap(part.bytes());
            while (chunk.hasRemaining()) upload.write(chunk);
            if (!part.last()) return null;
            upload.position(0);
            try { return Channels.newInputStream(upload).readAllBytes(); }
            finally { close(); upload = null; }
        }
    }

    public GameWebRequests(OmiyaWebServer api) { this.api = api; }

    public Reply receive(ServerPlayer player, Request part) {
        var pending = sessions.computeIfAbsent(player, ignored -> new HashMap<>());
        UUID id = part.id();
        try {
            var transfer = pending.get(id);
            if (transfer == null) {
                if (pending.size() >= 8) throw new ApiException(429, "等待中的调度请求过多");
                if (part.offset() != 0) throw new ApiException(409, "请求已过期");
                transfer = new Transfer(part.target(), part.method());
                pending.put(id, transfer);
            }
            transfer.touched = System.nanoTime();
            api.checkGameAccess(player, transfer.uri, transfer.method);
            if (part.offset() != transfer.offset) throw new ApiException(409, "分片位置不匹配");
            if (transfer.response == null) {
                if (!transfer.method.equals(part.method()) || !transfer.uri.toString().equals(part.target())
                        || (!part.last() && part.bytes().length != WebUiPackets.UPLOAD)
                        || (!part.method().equals("POST") && (!part.last() || part.bytes().length != 0)))
                    throw new ApiException(400, "无效的请求分片");
                if ((long)transfer.offset + part.bytes().length > OmiyaWebServer.bodyLimit(transfer.uri.getPath()))
                    throw new ApiException(413, "请求内容过大");
                byte[] body = transfer.append(part);
                transfer.offset += part.bytes().length;
                if (!part.last()) return new Reply(id, 100, transfer.offset, 0, new byte[0]);
                var result = api.gameRequest(player, transfer.uri, transfer.method, body);
                transfer.status = result.status();
                transfer.response = encode(transfer, result.json());
                transfer.offset = 0;
            } else if (!part.method().equals("NEXT") || !part.target().isEmpty() || part.bytes().length != 0 || !part.last()) {
                throw new ApiException(409, "无效的响应分片请求");
            }
            int start = transfer.offset, total = transfer.response.length;
            transfer.offset += Math.min(WebUiPackets.DOWNLOAD, total-start);
            byte[] slice = start == 0 && transfer.offset == total ? transfer.response
                    : Arrays.copyOfRange(transfer.response, start, transfer.offset);
            if (transfer.offset == total) pending.remove(id);
            return new Reply(id, transfer.status, start, total, slice);
        } catch (Exception failure) {
            Transfer stale = pending.remove(id);
            if (stale != null) stale.close();
            int status = failure instanceof ApiException e ? e.status() : 500;
            if (status == 500) OmiyaSignals.LOGGER.error("Unable to transfer dispatch request", failure);
            var error = new JsonObject();
            error.addProperty("message", status == 500 ? "调度数据传输失败" : failure.getMessage());
            byte[] text = error.toString().getBytes(StandardCharsets.UTF_8);
            return new Reply(id, status, 0, text.length, text);
        }
    }

    private byte[] encode(Transfer t, String json) {
        String path = t.uri.getPath();
        if (!t.method.equals("GET") || !(path.equals("/api/v1/topology") || path.equals("/api/v1/state")))
            return json.getBytes(StandardCharsets.UTF_8);
        var entry = snapshots.get(path);
        if (entry == null || entry.json != json) {
            entry = new Encoded(json, json.getBytes(StandardCharsets.UTF_8));
            snapshots.put(path, entry);
        }
        return entry.bytes;
    }

    public void expire() {
        long cutoff = System.nanoTime() - TimeUnit.SECONDS.toNanos(40);
        sessions.values().forEach(pending -> pending.values().removeIf(t -> {
            if (t.touched >= cutoff) return false;
            t.close(); return true;
        }));
        sessions.values().removeIf(Map::isEmpty);
    }

    public void logout(ServerPlayer player) {
        var pending = sessions.remove(player);
        if (pending != null) pending.values().forEach(Transfer::close);
    }

    public void close() {
        for (var pending : sessions.values()) pending.values().forEach(Transfer::close);
        sessions.clear();
        snapshots.clear();
    }
}

