package com.shanhaii.omiyadashpanels.consist.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Base64;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class SideImagesTest {
    private final SideImages cache = new SideImages();
    private final String id = "af".repeat(32);

    // The service owns full PNG validation. Here only header bounds and transport are under test.
    private static byte[] header(int width, int height, int length) {
        return ByteBuffer.allocate(length).putLong(0x89504e470d0a1a0aL).putInt(13).putInt(0x49484452)
                .putInt(width).putInt(height).array();
    }

    @Test void firstMissCoalescesAndNegativeResponseBacksOff() {
        for (int i = 0; i < 20; i++) assertNull(cache.get(id, false));
        var first = cache.next();
        assertFalse(first.key().reverse());
        assertFalse(JsonParser.parseString(new String(first.json(), UTF_8)).getAsJsonObject().has("png"));
        assertNull(cache.get(id, false));
        cache.finish(null);
        assertNull(cache.get(id, false));
        assertFalse(cache.waiting());
        assertNull(cache.get(id, true));
        assertTrue(cache.next().key().reverse());
    }

    @Test void checkedUploadRemainsPrivateUntilConfirmedAndClearsAtLogout() {
        var png = header(512, 128, 131072);
        byte[] original = png.clone();
        cache.put(id.toUpperCase(), true, png);
        png[1] = 0;
        var request = cache.next();
        assertNull(cache.get(id, true));
        var body = JsonParser.parseString(new String(request.json(), UTF_8)).getAsJsonObject();
        assertEquals(id, body.get("id").getAsString());
        assertArrayEquals(original, Base64.getDecoder().decode(body.remove("png").getAsString()));
        body.addProperty("state", "ready");
        cache.finish(body.toString().getBytes(UTF_8));
        var delivered = cache.get(id, true);
        assertArrayEquals(original, delivered);
        delivered[1] = 0;
        assertArrayEquals(original, cache.get(id, true));
        cache.clear();
        assertNull(cache.get(id, true));
        assertTrue(cache.waiting());
    }

    @Test void badSizeOrAnotherOrientationCannotPopulateCache() {
        cache.put(id, false, header(513, 128, 100));
        cache.put(id, false, header(512, 129, 100));
        cache.put(id, false, header(512, 128, 131073));
        cache.put("bad hash", false, header(512, 128, 100));
        assertFalse(cache.waiting());
        cache.get(id, false);
        var reply = JsonParser.parseString(new String(cache.next().json(), UTF_8)).getAsJsonObject();
        reply.addProperty("reverse", true);
        reply.addProperty("state", "ready");
        reply.addProperty("png", Base64.getEncoder().encodeToString(header(512, 128, 100)));
        cache.finish(reply.toString().getBytes(UTF_8));
        assertNull(cache.get(id, false));
        assertNull(cache.get(id, true));
    }
}
