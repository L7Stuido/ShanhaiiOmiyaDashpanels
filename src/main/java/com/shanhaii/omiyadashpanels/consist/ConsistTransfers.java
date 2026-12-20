package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;

import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** A server owns one hub. Its game thread is the sole owner of sessions and replay receipts. */
public final class ConsistTransfers {
    private ConsistTransfers() {}

    public static final int CHUNK = 24 * 1024;
    public static final int WINDOW = 8;
    public static final int INLINE = 4096;
    public static final int MAX_REQUEST = 512 * 1024;
    public static final int MAX_REPLY = 768 * 1024;
    public static final int MAX_FILE = VehiclePack.MAX_BLUEPRINT;
    public static final int MAX_TOTAL = VehiclePack.MAX_TOTAL + MAX_REQUEST;
    public static final int MAX_FILES = 64;
    public static final long TTL = TimeUnit.MINUTES.toNanos(5);

    public record Ref(String key, String hash, int size) {}
    // Slot zero always describes the request JSON. Other slots retain the GUI's local keys.
    public record Manifest(String action, List<Ref> refs) {
        public Manifest {
            refs = List.copyOf(refs);
            if (action == null || action.isBlank() || action.length() > 64)
                throw new IllegalArgumentException("无效操作名");
            if (refs.isEmpty() || refs.size() > MAX_FILES + 1)
                throw new IllegalArgumentException("文件数量超过限制");
            if (refs.size() > 1 && !action.equals("place") && !action.equals("upload"))
                throw new IllegalArgumentException("仅放车和入库操作可附带蓝图");
            Set<String> keys = new HashSet<>();
            Map<String, Integer> sizes = new HashMap<>();
            for (int i = 0; i < refs.size(); i++) {
                Ref ref = refs.get(i);
                if (ref.key() == null || (i == 0 ? !ref.key().isEmpty() : ref.key().isBlank())
                        || ref.key().getBytes(StandardCharsets.UTF_8).length > 128 || !keys.add(ref.key()))
                    throw new IllegalArgumentException("蓝图临时键无效或重复");
                if (ref.hash() == null || !ref.hash().matches("[0-9a-f]{64}"))
                    throw new IllegalArgumentException("文件摘要无效");
                if (ref.size() < 1 || ref.size() > (i == 0 ? MAX_REQUEST : MAX_FILE))
                    throw new IllegalArgumentException("请求或蓝图大小超过限制");
                Integer old = sizes.put(ref.hash(), ref.size());
                if (old != null && old != ref.size()) throw new IllegalArgumentException("同一摘要的长度不一致");
            }
            long total = sizes.values().stream().mapToLong(Integer::longValue).sum();
            if (total - refs.getFirst().size() > VehiclePack.MAX_TOTAL)
                throw new IllegalArgumentException("单次请求的蓝图合计超过 128 MiB");
        }

        public long bytes() {
            return refs.stream().map(ref -> Map.entry(ref.hash(), ref.size()))
                    .distinct().mapToLong(Map.Entry::getValue).sum();
        }
    }

    public static String hash(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static JsonObject error(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("state", "failed");
        result.addProperty("ok", false);
        result.addProperty("message", message);
        result.addProperty("error", message);
        return result;
    }

    public static String message(Exception e) {
        String text = e.getMessage();
        return text == null ? e.getClass().getSimpleName() : text.substring(0, Math.min(512, text.length()));
    }

    private static JsonObject request(byte[] bytes) throws CharacterCodingException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        // Bound nesting before Gson or a service traverses caller-supplied JSON recursively.
        boolean quoted = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted && ch == '\\') i++;
            else if (ch == '"') quoted = !quoted;
            else if (!quoted && (ch == '{' || ch == '[')) {
                if (++depth > 64) throw new IllegalArgumentException("请求 JSON 嵌套过深");
            } else if (!quoted && (ch == '}' || ch == ']')) depth--;
        }
        return JsonParser.parseString(text).getAsJsonObject();
    }

    static byte[] encode(JsonObject json) {
        if (json == null) json = error("服务未返回结果，请检查作业状态");
        byte[] encoded = json.toString().getBytes(StandardCharsets.UTF_8);
        return encoded.length <= MAX_REPLY ? encoded
                : error("服务回复超过 768 KiB，请缩小查询范围并核对作业状态").toString().getBytes(StandardCharsets.UTF_8);
    }

    interface Backend {
        void authorize(String action);
        byte[] cached(String hash) throws Exception;
        JsonObject handle(String action, JsonObject request, Map<String, byte[]> files) throws Exception;
    }

    record Key(UUID player, UUID request) {}
    sealed interface Step {}
    record Need(int slot, int first, int mask) implements Step {}
    record Done(byte[] json) implements Step {}
    private record Receipt(long at, Done result) {}

    private static final class Session {
        final Manifest manifest;
        final Map<String, byte[]> ready = new HashMap<>();
        final long budget;
        int slot;
        byte[] buffer;
        JsonObject request;
        int first;
        int missing;
        long touched;

        Session(Manifest manifest, long now) {
            this.manifest = manifest;
            budget = manifest.bytes();
            touched = now;
        }

        void openWindow() {
            int count = Math.min(WINDOW, Math.ceilDiv(buffer.length, CHUNK) - first);
            missing = (1 << count) - 1;
        }

        Need need() { return new Need(slot, first, missing); }

        void accept(int sequence, byte[] part) {
            if (sequence < 0 || sequence >= Math.ceilDiv(buffer.length, CHUNK) || sequence >= first + WINDOW)
                throw new IllegalArgumentException("分块序号越界");
            int offset = sequence * CHUNK;
            if (part.length != Math.min(CHUNK, buffer.length - offset))
                throw new IllegalArgumentException("分块长度不符");
            int bit = sequence < first ? 0 : 1 << (sequence - first);
            if ((missing & bit) == 0) {
                if (!Arrays.equals(buffer, offset, offset + part.length, part, 0, part.length))
                    throw new IllegalArgumentException("同序号分块内容不同");
                return;
            }
            System.arraycopy(part, 0, buffer, offset, part.length);
            missing &= ~bit;
        }
    }

    static final class Hub {
        private final Map<Key, Session> active = new HashMap<>();
        private final LinkedHashMap<Key, Receipt> receipts = new LinkedHashMap<>();
        private long receiptBytes;

        Step begin(Key key, Manifest manifest, byte[] inline, boolean resume, Backend backend, long now) {
            expire(now);
            Receipt receipt = receipts.get(key);
            if (receipt != null) return receipt.result;
            try {
                backend.authorize(manifest.action);
            } catch (IllegalStateException denied) {
                return finish(key, failure(message(denied)), now);
            }
            Session current = active.get(key);
            if (current != null) {
                if (!current.manifest.equals(manifest)) return failure("请求编号已绑定其他清单");
                return current.need();
            }
            if (resume) return failure("上传会话已过期或服务器已重启，请核对作业状态后重新提交");
            long userBytes = 0, total = 0;
            int count = 0;
            for (var entry : active.entrySet()) {
                long bytes = entry.getValue().budget;
                total += bytes;
                if (entry.getKey().player.equals(key.player)) {
                    userBytes += bytes;
                    count++;
                }
            }
            long budget = manifest.bytes();
            if (count >= 8 || active.size() >= 64 || userBytes + budget > MAX_TOTAL || total + budget > 3L * MAX_TOTAL)
                return failure("整列上传暂存已满，请稍后重试");
            Session session = new Session(manifest, now);
            active.put(key, session);
            try {
                if (inline.length > INLINE) throw new IllegalArgumentException("内联请求超限");
                if (inline.length > 0) verify(session, inline);
                return advance(key, session, backend, now);
            } catch (Exception e) {
                return finish(key, failure(message(e)), now);
            }
        }

        Step part(Key key, int slot, int sequence, byte[] bytes, Backend backend, long now) {
            Session session = active.get(key);
            if (session == null) return null; // Late packets cannot start an operation or replay its reply.
            try {
                if (now - session.touched >= TTL) throw new IllegalArgumentException("上传会话已过期");
                if (slot >= 0 && slot < session.slot) return null;
                if (slot != session.slot) throw new IllegalArgumentException("蓝图分块不属于当前文件");
                if (session.slot > 0) backend.authorize(session.manifest.action);
                session.accept(sequence, bytes);
                session.touched = now;
                if (session.missing != 0) return null;
                session.first += WINDOW;
                if (session.first < Math.ceilDiv(session.buffer.length, CHUNK)) {
                    session.openWindow();
                    return session.need();
                }
                verify(session, session.buffer);
                session.buffer = null;
                return advance(key, session, backend, now);
            } catch (Exception e) {
                return finish(key, failure(message(e)), now);
            }
        }

        private static void verify(Session session, byte[] data) {
            Ref ref = session.manifest.refs.get(session.slot);
            if (data.length != ref.size || !hash(data).equals(ref.hash))
                throw new IllegalArgumentException("内容长度或 SHA-256 校验失败：" + ref.key);
            session.ready.put(ref.hash, data);
        }

        private Step advance(Key key, Session session, Backend backend, long now) throws Exception {
            List<Ref> refs = session.manifest.refs;
            while (session.slot < refs.size()) {
                Ref ref = refs.get(session.slot);
                byte[] data = session.ready.get(ref.hash);
                if (data == null && session.slot > 0) {
                    data = backend.cached(ref.hash);
                    if (data == null) {
                        for (Session other : active.values()) {
                            data = other.ready.get(ref.hash);
                            if (data != null) break;
                        }
                    }
                    if (data != null) verify(session, data);
                }
                if (data == null) {
                    session.buffer = new byte[ref.size];
                    session.first = 0;
                    session.openWindow();
                    return session.need();
                }
                if (session.slot == 0) session.request = request(data);
                session.slot++;
            }
            Map<String, byte[]> files = new LinkedHashMap<>();
            for (int i = 1; i < refs.size(); i++) {
                Ref ref = refs.get(i);
                byte[] data = session.ready.get(ref.hash);
                if (data.length < 3 || data[0] != (byte) 0x1f || data[1] != (byte) 0x8b || data[2] != 8)
                    throw new IllegalArgumentException("蓝图不是 GZIP 压缩 NBT：" + ref.key);
                files.put(ref.key, data);
            }
            return finish(key, new Done(encode(backend.handle(session.manifest.action, session.request, files))), now);
        }

        private static Done failure(String message) { return new Done(encode(error(message))); }

        private Done finish(Key key, Done result, long now) {
            Session session = active.remove(key);
            // Browsing a large thumbnail collection must not evict placement receipts.
            if (session != null && session.manifest.action.equals("side")) return result;
            receipts.put(key, new Receipt(now, result));
            receiptBytes += result.json.length;
            while (receipts.size() > 512 || receiptBytes > 8 * 1024 * 1024)
                receiptBytes -= receipts.pollFirstEntry().getValue().result.json.length;
            return result;
        }

        void expire(long now) {
            active.values().removeIf(session -> now - session.touched >= TTL);
            var it = receipts.values().iterator();
            while (it.hasNext()) {
                Receipt receipt = it.next();
                if (now - receipt.at >= TTL) {
                    receiptBytes -= receipt.result.json.length;
                    it.remove();
                }
            }
        }
    }
}
