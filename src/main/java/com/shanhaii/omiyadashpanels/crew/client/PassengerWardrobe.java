package com.shanhaii.omiyadashpanels.crew.client;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.regex.Pattern;

/** One bounded producer per client session. No Minecraft or graphics work runs on this thread. */
final class PassengerWardrobe implements AutoCloseable {
    private static final int LIMIT = 65536;
    private static final String DIRECTORY = "https://api.mineskin.org/v2/skins?size=64";
    private static final String IMAGES = "https://textures.minecraft.net/texture/";
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{60,64}");
    private static final Pattern PART = Pattern.compile("(?i)_(ARM|LEG|HEAD|BODY)_");
    private final ArrayBlockingQueue<int[]> ready = new ArrayBlockingQueue<>(16);
    private final Set<Integer> seen = new HashSet<>();
    private final Set<String> attempted = new HashSet<>();
    private final Path directory;
    private final Thread worker;
    private int remaining;

    PassengerWardrobe(Path directory, int capacity) {
        this.directory = directory;
        remaining = capacity;
        worker = Thread.ofPlatform().daemon().name("Omiya passenger skins").start(this::load);
    }

    int[] poll() { return ready.poll(); }

    @Override public void close() {
        worker.interrupt();
    }

    private void load() {
        Path cache = directory.resolve("skin-cache");
        try {
            local(directory.resolve("skins"),false);
            local(cache,true);
            if (remaining==0 || Files.exists(directory.resolve("offline"))) return;
            Files.createDirectories(cache);
            while (remaining>0 && !workerStopped()) {
                try {
                    download(cache);
                    if (remaining>0) Thread.sleep(60000);
                } catch (IOException | RuntimeException unavailable) {
                    LogUtils.getLogger().debug("Passenger skin source unavailable", unavailable);
                    Thread.sleep(300000);
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException unavailable) {
            LogUtils.getLogger().warn("Passenger cache unavailable: {}", unavailable.getMessage());
        }
    }

    private boolean workerStopped() {
        return Thread.currentThread().isInterrupted() || Files.exists(directory.resolve("offline"));
    }

    private void local(Path path, boolean online) throws IOException, InterruptedException {
        if (!Files.isDirectory(path)) return;
        try (var files = Files.list(path)) {
            var it = files.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                    .sorted().iterator();
            while (remaining>0 && it.hasNext() && !Thread.currentThread().isInterrupted()) {
                Path file = it.next();
                if (!Files.isRegularFile(file)) continue;
                try (var input = Files.newInputStream(file)) {
                    byte[] bytes = input.readNBytes(LIMIT+1);
                    int[] pixels = decode(bytes,online);
                    if (pixels==null) continue;
                    if (online) attempted.add(digest(bytes));
                    offer(pixels);
                } catch (IOException | RuntimeException ignored) {
                    // A corrupt file never excludes the rest of the directory.
                }
            }
        }
    }

    // Ignore unused texture space and hidden base pixels when deduplicating the face and clothing.
    static int appearance(int[] pixels) {
        int hash = 1;
        for (int y=8;y<32;y++) {
            if (y>=16 && y<20) continue;
            int x = y<16 ? 8 : 20;
            int overlay = y<16 ? 32 : 16*64;
            for (int at=y*64+x;at<y*64+x+8;at++) {
                int outer = pixels[at+overlay];
                hash = 31*hash + ((outer>>>24)>=128 ? outer : pixels[at]);
            }
        }
        return hash;
    }

    private boolean offer(int[] pixels) throws InterruptedException {
        if (!seen.add(appearance(pixels))) return false;
        ready.put(pixels);
        remaining--;
        return true;
    }

    static Set<String> candidates(String json) {
        var result = new LinkedHashSet<String>();
        var skins = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("skins");
        for (var entry : skins) {
            if (!entry.isJsonObject()) continue;
            var object = entry.getAsJsonObject();
            var hash = object.get("texture");
            if (hash==null || !hash.isJsonPrimitive() || !HASH.matcher(hash.getAsString()).matches()) continue;
            var name = object.get("name");
            if (name!=null && name.isJsonPrimitive() && PART.matcher(name.getAsString()).find()) continue;
            result.add(hash.getAsString());
            if (result.size()==64) break;
        }
        return result;
    }

    private void download(Path cache) throws IOException, InterruptedException {
        var hashes = candidates(new String(request(DIRECTORY),StandardCharsets.UTF_8));
        for (String hash : hashes) {
            if (remaining==0 || workerStopped()) return;
            if (attempted.size()>=16384) attempted.clear();
            if (!attempted.add(hash)) continue;
            Thread.sleep(1000);
            byte[] bytes = request(IMAGES+hash);
            if (!digest(bytes).endsWith(hash)) continue;
            int[] pixels = decode(bytes,true);
            if (pixels==null || !offer(pixels)) continue;
            Path file = Files.createTempFile(cache,"skin-", ".tmp");
            try {
                Files.write(file,bytes);
                Files.move(file,cache.resolve(hash+".png"),StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(file);
            }
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static byte[] request(String url) throws IOException {
        var http = (HttpURLConnection)URI.create(url).toURL().openConnection();
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(6000);
        http.setReadTimeout(8000);
        http.setRequestProperty("User-Agent","OmiyaDashPanels/1.1.169 (Minecraft passenger skins)");
        try {
            int status = http.getResponseCode();
            if (status==404) return new byte[0];
            if (status!=200 || http.getContentLengthLong()>LIMIT) throw new IOException("Skin source HTTP "+status);
            try (var stream = http.getInputStream()) {
                byte[] data = stream.readNBytes(LIMIT+1);
                if (data.length>LIMIT) throw new IOException("Oversized skin response");
                return data;
            }
        } finally {
            http.disconnect();
        }
    }

    static int[] decode(byte[] bytes, boolean online) throws IOException {
        if (bytes.length<33 || bytes.length>LIMIT) return null;
        var header = ByteBuffer.wrap(bytes);
        if (header.getLong()!=0x89504e470d0a1a0aL || header.getInt()!=13 || header.getInt()!=0x49484452
                || header.getInt()!=64 || header.getInt()!=64) return null;
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = ImageIO.getImageReadersByFormatName("png").next();
            try {
                reader.setInput(stream,true,true);
                var image = reader.read(0);
                int[] pixels = image.getRGB(0,0,64,64,null,0,64);
                // ImageIO returns ARGB. Minecraft's NativeImage and the palette use ABGR.
                for (int i=0;i<pixels.length;i++) {
                    int color = pixels[i];
                    pixels[i] = (color & 0xff00ff00) | (color & 255)<<16 | (color>>>16 & 255);
                }
                if (!PassengerPalette.accepts((x,y) -> pixels[y*64+x])) return null;
                if (online && !PassengerPalette.commuter((x,y) -> pixels[y*64+x])) return null;
                return pixels;
            } finally {
                reader.dispose();
            }
        }
    }
}
