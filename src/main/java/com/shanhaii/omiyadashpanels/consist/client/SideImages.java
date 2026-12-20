package com.shanhaii.omiyadashpanels.consist.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Connection-scoped thumbnail cache. Only the game tick dequeues work. */
final class SideImages {
    private static final int LIMIT = 128 * 1024;
    private static final int MAX_ENTRIES = 64;
    private static final long RETRY = TimeUnit.SECONDS.toNanos(5);
    private static final Pattern SHA = Pattern.compile("[a-fA-F0-9]{64}");

    record Key(String hash, boolean reverse) {}
    record Request(Key key, byte[] png) {
        byte[] json() {
            var body = new JsonObject();
            body.addProperty("id", key.hash);
            body.addProperty("reverse", key.reverse);
            if (png != null) body.addProperty("png", Base64.getEncoder().encodeToString(png));
            return body.toString().getBytes(StandardCharsets.UTF_8);
        }
    }

    private final LinkedHashMap<Key, byte[]> images = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<Key, Long> misses = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Request> queue = new LinkedHashMap<>();
    private Request active;

    private static boolean valid(byte[] image) {
        if (image == null || image.length < 33 || image.length > LIMIT) return false;
        var data = ByteBuffer.wrap(image);
        if (data.getLong() != 0x89504e470d0a1a0aL || data.getInt() != 13 || data.getInt() != 0x49484452) return false;
        int width = data.getInt();
        int height = data.getInt();
        return width > 0 && width <= 512 && height > 0 && height <= 128;
    }

    synchronized void put(String hash, boolean reverse, byte[] png) {
        if (hash == null || !SHA.matcher(hash).matches() || !valid(png)) return;
        Key key = new Key(hash.toLowerCase(Locale.ROOT), reverse);
        if (Arrays.equals(images.get(key), png) && !queue.containsKey(key) && (active == null || !key.equals(active.key))) return;
        if (active != null && key.equals(active.key) && Arrays.equals(active.png, png)) return;
        misses.remove(key);
        queue.put(key, new Request(key, png.clone()));
        if (queue.size() > MAX_ENTRIES * 2) queue.pollFirstEntry();
    }

    synchronized byte[] get(String hash, boolean reverse) {
        if (hash == null || !SHA.matcher(hash).matches()) return null;
        Key key = new Key(hash.toLowerCase(Locale.ROOT), reverse);
        byte[] found = images.get(key);
        if (found != null) return found.clone();
        if (queue.containsKey(key) || active != null && key.equals(active.key)) return null;
        Long last = misses.get(key);
        if (last != null && System.nanoTime() - last < RETRY) return null;
        if (queue.size() < MAX_ENTRIES) queue.put(key, new Request(key, null));
        return null;
    }

    synchronized boolean waiting() { return !queue.isEmpty(); }

    synchronized Request next() {
        if (active != null || queue.isEmpty()) return null;
        active = queue.pollFirstEntry().getValue();
        return active;
    }

    synchronized void finish(byte[] result) {
        if (active == null) return;
        Key key = active.key;
        byte[] image = active.png;
        active = null;
        try {
            if (result != null) {
                var body = JsonParser.parseString(new String(result, StandardCharsets.UTF_8)).getAsJsonObject();
                if ("ready".equals(body.get("state").getAsString()) && key.hash.equals(body.get("id").getAsString())
                        && key.reverse == body.get("reverse").getAsBoolean()) {
                    if (image == null && body.has("png")) {
                        String encoded = body.get("png").getAsString();
                        if (encoded.length() <= (LIMIT + 2) / 3 * 4) image = Base64.getDecoder().decode(encoded);
                    }
                    if (valid(image)) {
                        images.put(key, image);
                        if (images.size() > MAX_ENTRIES) images.pollFirstEntry();
                        misses.remove(key);
                        return;
                    }
                }
            }
        } catch (RuntimeException invalid) {
            // A malformed response is a cache miss, isolated from the active placement.
        }
        misses.put(key, System.nanoTime());
        if (misses.size() > MAX_ENTRIES * 2) misses.pollFirstEntry();
    }

    synchronized void clear() {
        images.clear();
        misses.clear();
        queue.clear();
        active = null;
    }
}
