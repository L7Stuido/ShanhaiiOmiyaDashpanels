package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static com.shanhaii.omiyadashpanels.consist.ConsistTransfers.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ConsistTransfersTest {
    final Hub hub = new Hub();
    final Key key = new Key(UUID.randomUUID(), UUID.randomUUID());
    final byte[] json = "{\"车次\":\"02\",\"extra\":[1,null,true]}".getBytes(UTF_8);
    final Map<String, byte[]> library = new HashMap<>();
    final Map<String, byte[]> received = new HashMap<>();
    int calls;
    boolean allowed = true;
    int probes;
    long transferred;
    final Backend backend = new Backend() {
        public void authorize(String action) {
            if (!allowed && action.equals("place")) throw new IllegalStateException("权限不足");
        }
        public byte[] cached(String hash) { probes++; return library.get(hash); }
        public JsonObject handle(String action, JsonObject request, Map<String, byte[]> files) {
            calls++;
            received.putAll(files);
            files.values().forEach(data -> library.put(hash(data), data));
            return request; // Distinctive, nested service result, retained verbatim by the network.
        }
    };

    static Ref ref(String key, byte[] content) {
        return new Ref(key, hash(content), content.length);
    }

    static Manifest manifest(String action, byte[] request, Map<String, byte[]> files) {
        var refs = new ArrayList<Ref>();
        refs.add(ref("", request));
        files.forEach((key, value) -> refs.add(ref(key, value)));
        return new Manifest(action, refs);
    }

    static byte[] fixture(int size, int seed) {
        byte[] content = new byte[size];
        new Random(seed).nextBytes(content);
        content[0] = 0x1f;
        content[1] = (byte) 0x8b;
        content[2] = 8;
        return content;
    }

    byte[] bp(String suffix, int size) throws Exception {
        String folder = System.getProperty("consist.blueprints");
        return folder == null ? fixture(size, suffix.hashCode())
                : Files.readAllBytes(Path.of(folder, "BP101-" + suffix + ".nbt"));
    }

    Step send(Key owner, Manifest m, Map<String, byte[]> payloads, Need need, int bit) {
        int seq = need.first() + bit;
        byte[] file = payloads.get(m.refs().get(need.slot()).key());
        int off = seq * CHUNK;
        byte[] part = Arrays.copyOfRange(file, off, Math.min(file.length, off + CHUNK));
        transferred += part.length;
        return hub.part(owner, need.slot(), seq, part, backend, 20);
    }

    Step drain(Key owner, Manifest m, Map<String, byte[]> payloads, Step step) {
        while (step instanceof Need need) {
            step = null;
            for (int bit = WINDOW - 1; bit >= 0; bit--)
                if ((need.mask() & (1 << bit)) != 0) step = send(owner, m, payloads, need, bit);
            assertNotNull(step);
        }
        return step;
    }

    static JsonObject result(Step step) {
        return JsonParser.parseString(new String(assertInstanceOf(Done.class, step).json(), UTF_8)).getAsJsonObject();
    }

    static void fails(Step step) {
        JsonObject error = result(step);
        assertFalse(error.get("ok").getAsBoolean());
        assertFalse(error.get("message").getAsString().isBlank());
    }

    @Test void eightCarsResumeOutOfOrderThenPlaceFromCache() throws Exception {
        var p = bp("P", CHUNK * 10 + 19);
        var q = bp("Q", CHUNK * 3);
        var r = bp("R", CHUNK + 1);
        byte[][] order = {p,q,r,q,r,q,r,p};
        Map<String, byte[]> cars = new LinkedHashMap<>();
        for (int i = 0; i < order.length; i++) cars.put("车位" + i, order[i]);
        Manifest m = manifest("place", json, cars);
        Need start = assertInstanceOf(Need.class, hub.begin(key, m, json, false, backend, 1));
        assertNull(send(key, m, cars, start, 3));
        assertNull(send(key, m, cars, start, 3)); // exact duplicate
        Need resumed = assertInstanceOf(Need.class, hub.begin(key, m, new byte[0], true, backend, 21));
        assertEquals(start.mask() & ~(1 << 3), resumed.mask());
        Step done = drain(key, m, cars, resumed);
        assertEquals(JsonParser.parseString(new String(json, UTF_8)), result(done));
        assertEquals(1, calls);
        assertEquals((long)p.length + q.length + r.length + CHUNK, transferred);
        assertEquals(3, library.size());
        assertEquals(cars.keySet(), received.keySet());
        cars.forEach((k,v) -> assertArrayEquals(v,received.get(k)));
        assertEquals(result(done), result(hub.begin(key, m, new byte[0], true, backend, 22)));
        assertEquals(1, calls);
        var anotherPlayer = new Key(UUID.randomUUID(), UUID.randomUUID());
        received.clear();
        Step cached = hub.begin(anotherPlayer, m, json, false, backend, 30);
        assertEquals(result(done), result(cached));
        assertEquals(2, calls);
        cars.forEach((k,v) -> assertArrayEquals(v,received.get(k)));
        System.out.printf("8 cars / 3 BP: first %d unique bytes; 1 deliberate duplicate %d; resumed mask %02x; cached upload 0 bytes%n",
                p.length + q.length + r.length, CHUNK, resumed.mask());
    }

    @Test void onlyNeededBlueprintIsPulledAndFilesStayAtServer() {
        byte[] a = fixture(321, 1), b = fixture(543, 2);
        var cars = new LinkedHashMap<String, byte[]>();
        cars.put("cached", a);
        cars.put("local", b);
        var m = manifest("place", json, cars);
        library.put(hash(a), a);
        var step = assertInstanceOf(Need.class, hub.begin(key, m, json, false, backend, 0));
        assertEquals(2, step.slot());
        assertEquals(JsonParser.parseString(new String(json, UTF_8)), result(drain(key, m, cars, step)));
        assertEquals(b.length, transferred);
        assertArrayEquals(a, received.get("cached"));
        assertArrayEquals(b, received.get("local"));
    }

    @Test void largeRequestUsesWindowsAndPlainActionsPassThrough() {
        byte[] large = ("{\"text\":\"" + "数".repeat(90_000) + "\"}").getBytes(UTF_8);
        for (String action : List.of("list", "point", "undo", "place")) {
            var m = manifest(action, large, Map.of());
            var id = new Key(key.player(), UUID.randomUUID());
            var reply = drain(id, m, Map.of("", large), hub.begin(id, m, new byte[0], false, backend, 0));
            assertEquals(JsonParser.parseString(new String(large, UTF_8)), result(reply));
        }
        assertEquals(4, calls);
    }

    @Test void mismatchedHashOrRepeatedSequenceCannotRunTheJob() {
        byte[] a = fixture(CHUNK + 39, 3);
        var m = manifest("place", json, Map.of("A", a));
        for (boolean duplicate : List.of(false, true)) {
            var id = new Key(key.player(), UUID.randomUUID());
            hub.begin(id, m, json, false, backend, 0);
            byte[] part = Arrays.copyOf(a, CHUNK);
            if (duplicate) assertNull(hub.part(id, 1, 0, part.clone(), backend, 1));
            part[17] ^= 1;
            var step = hub.part(id, 1, 0, part, backend, 2);
            if (!duplicate) {
                assertNull(step);
                step = hub.part(id, 1, 1, Arrays.copyOfRange(a, CHUNK, a.length), backend, 3);
            }
            fails(step);
        }
        assertEquals(0, calls);
    }

    @Test void permissionCheckedBeforeCacheLookupAndDuringTransfer() {
        byte[] car = fixture(CHUNK + 1, 6);
        Manifest m = manifest("place", json, Map.of("A", car));
        allowed = false;
        fails(hub.begin(key, m, json, false, backend, 0));
        assertEquals(0, probes);
        allowed = true;
        var newKey = new Key(key.player(), UUID.randomUUID());
        assertInstanceOf(Need.class, hub.begin(newKey, m, json, false, backend, 1));
        assertEquals(1, probes);
        allowed = false;
        fails(hub.part(newKey, 1, 0, Arrays.copyOf(car, CHUNK), backend, 2));
        assertNull(hub.part(newKey, 1, 1, new byte[1], backend, 3));
        assertEquals(0, calls);
    }

    @Test void invalidWindowAndCorruptCacheRejectWithFeedback() {
        byte[] a = fixture(39, 3);
        var m = manifest("place", json, Map.of("A", a));
        for (int seq : new int[]{-1, 0, 1, Integer.MAX_VALUE}) {
            var id = new Key(key.player(), UUID.randomUUID());
            hub.begin(id, m, json, false, backend, 0);
            fails(hub.part(id, 1, seq, new byte[2], backend, 1));
        }
        library.put(hash(a), fixture(a.length, 7));
        fails(hub.begin(key, m, json, false, backend, 1));
        assertEquals(0, calls);
    }

    @Test void ownerIsolationExpirationAndRestartNeverCreateASecondJob() {
        byte[] a = fixture(39, 5);
        var m = manifest("place", json, Map.of("A", a));
        var other = new Key(UUID.randomUUID(), key.request());
        hub.begin(key, m, json, false, backend, 0);
        assertNull(hub.part(other, 1, 0, a, backend, 1));
        fails(hub.begin(other, m, new byte[0], true, backend, 2));
        hub.expire(TTL);
        fails(hub.begin(key, m, new byte[0], true, backend, TTL));
        fails(new Hub().begin(key, m, new byte[0], true, backend, TTL));
        assertEquals(0, calls);
    }

    @Test void boundsAndBadInputRejectBeforeHandle() {
        byte[] a = fixture(39, 5);
        assertThrows(IllegalArgumentException.class, () -> manifest("undo", json, Map.of("A", a)));
        Ref r = ref("A", a);
        assertThrows(IllegalArgumentException.class, () -> new Manifest("place", List.of(ref("", json), r, r)));
        assertThrows(IllegalArgumentException.class, () -> new Manifest("place",
                List.of(ref("", json), new Ref("A", r.hash(), MAX_FILE + 1))));
        for (String invalid : List.of("[]", "{", "[".repeat(80) + "]".repeat(80))) {
            byte[] bad = invalid.getBytes(UTF_8);
            fails(hub.begin(new Key(key.player(), UUID.randomUUID()), manifest("list", bad, Map.of()),
                    bad, false, backend, 0));
        }
        var m = manifest("place", json, Map.of("bad", new byte[30]));
        hub.begin(key, m, json, false, backend, 0);
        fails(hub.part(key, 1, 0, new byte[30], backend, 1));
        assertEquals(0, calls);
    }

    @Test void perPlayerLimitDoesNotBlockAnotherPlayer() {
        byte[] a = fixture(3, 1);
        var m = manifest("place", json, Map.of("A", a));
        for (int i = 0; i < 8; i++)
            assertInstanceOf(Need.class, hub.begin(new Key(key.player(), UUID.randomUUID()), m, json, false, backend, 0));
        fails(hub.begin(key, m, json, false, backend, 1));
        assertInstanceOf(Need.class, hub.begin(new Key(UUID.randomUUID(), key.request()), m, json, false, backend, 1));
    }
}
