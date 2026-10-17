package com.shanhaii.dashpanels.reverser.content.electronic;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;

/** Downloads display images and builds reusable, stretched scrolling strip textures. */
public final class DisplayTextureManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_DOWNLOAD_SIZE = 8L * 1024L * 1024L;
    private static final long STRIP_RETRY_DELAY_MS = 500L;
    /** Small outward offset to keep the display face in front of the panel surface. */
    private static final float DISPLAY_SURFACE_OFFSET = 0.01f;
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> STRIP_TEXTURES = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> LOADING = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> STRIP_LOADING = new ConcurrentHashMap<>();
    private static final Map<String, Long> STRIP_RETRY = new ConcurrentHashMap<>();
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "shanhaii-display-download");
        thread.setDaemon(true);
        return thread;
    });
    private static final Path CACHE_DIR = FMLPaths.GAMEDIR.get()
            .resolve("shanhaii_omiya_dashpanels")
            .resolve("display-cache");

    private static final ResourceLocation MISSING_TEXTURE = ResourceLocation.withDefaultNamespace(
            "textures/misc/unknown_server.png");

    private DisplayTextureManager() {
    }

    /** Renders one downloaded image. Kept for compatibility with existing callers. */
    public static void render(PoseStack stack, MultiBufferSource buffers, String url, float width, float height,
                              int packedLight, int packedOverlay) {
        render(stack, buffers, url, width, height, false, packedLight, packedOverlay);
    }

    /**
     * Returns the client texture for a URL, starting an asynchronous download
     * when it has not been cached yet. GUI callers can render a placeholder
     * until the next frame after the download completes.
     */
    public static ResourceLocation textureFor(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        ResourceLocation texture = TEXTURES.get(url);
        if (texture == null) {
            request(url);
        }
        return texture;
    }

    public static ResourceLocation missingTexture() {
        return MISSING_TEXTURE;
    }

    public static void render(PoseStack stack, MultiBufferSource buffers, String url, float width, float height,
                              boolean emissive, int packedLight, int packedOverlay) {
        renderRegion(stack, buffers, url, 0, width, 0, height, 0, 1, 0, 1,
                emissive, packedLight, packedOverlay);
    }

    public static void renderRegion(PoseStack stack, MultiBufferSource buffers, String url,
                                    float x0, float x1, float z0, float z1,
                                    float u0, float u1, float v0, float v1,
                                    int packedLight, int packedOverlay) {
        renderRegion(stack, buffers, url, x0, x1, z0, z1, u0, u1, v0, v1,
                false, packedLight, packedOverlay);
    }

    public static void renderRegion(PoseStack stack, MultiBufferSource buffers, String url,
                                    float x0, float x1, float z0, float z1,
                                    float u0, float u1, float v0, float v1,
                                    boolean emissive, int packedLight, int packedOverlay) {
        ResourceLocation texture = url == null ? null : TEXTURES.get(url);
        if (url != null && texture == null) {
            request(url);
        }
        if (texture == null) {
            return;
        }
        renderTexture(stack, buffers, texture, x0, x1, z0, z1, u0, u1, v0, v1,
                emissive, packedLight, packedOverlay);
    }

    /**
     * Renders a frame-sized window into a stretched horizontal/vertical strip. The position is a
     * fractional frame index, so a transition from 1 to 5 scrolls through all intermediate images.
     */
    public static void renderStrip(PoseStack stack, MultiBufferSource buffers, List<String> urls,
                                   int frameWidthPixels, int frameHeightPixels, float position,
                                   boolean vertical, float displayWidth, float displayHeight,
                                   boolean emissive, int packedLight, int packedOverlay) {
        if (urls == null || urls.isEmpty()) {
            return;
        }
        String key = stripKey(urls, frameWidthPixels, frameHeightPixels, vertical);
        ResourceLocation texture = STRIP_TEXTURES.get(key);
        if (texture == null) {
            requestStrip(urls, frameWidthPixels, frameHeightPixels, vertical, key);
            // Keep the display useful while the combined strip is downloading or rebuilding.
            // This also makes a single unavailable URL unable to blank every valid frame.
            int directFrame = Math.clamp(Math.round(position), 0, urls.size() - 1);
            ResourceLocation directTexture = TEXTURES.get(urls.get(directFrame));
            if (directTexture != null) {
                renderTexture(stack, buffers, directTexture, 0, displayWidth, 0, displayHeight,
                        0, 1, 0, 1, emissive, packedLight, packedOverlay);
            } else {
                // Keep a visible diagnostic surface while the first download is pending. This
                // proves that the module geometry is being rendered even before the image arrives.
                renderTexture(stack, buffers, MISSING_TEXTURE, 0, displayWidth, 0, displayHeight,
                        0, 1, 0, 1, emissive, packedLight, packedOverlay);
            }
            return;
        }
        float frameCount = urls.size();
        float frame = Math.clamp(position, 0.0F, frameCount - 1.0F);
        if (vertical) {
            float v0 = frame / frameCount;
            renderTexture(stack, buffers, texture, 0, displayWidth, 0, displayHeight,
                    0, 1, v0, v0 + 1.0F / frameCount, emissive, packedLight, packedOverlay);
        } else {
            float u0 = frame / frameCount;
            renderTexture(stack, buffers, texture, 0, displayWidth, 0, displayHeight,
                    u0, u0 + 1.0F / frameCount, 0, 1, emissive, packedLight, packedOverlay);
        }
    }

    private static void renderTexture(PoseStack stack, MultiBufferSource buffers, ResourceLocation texture,
                                      float x0, float x1, float z0, float z1,
                                      float u0, float u1, float v0, float v1,
                                      boolean emissive, int packedLight, int packedOverlay) {
        if (x1 <= x0 || z1 <= z0 || u1 <= u0 || v1 <= v0) {
            return;
        }

        // Cutout/no-cull is the most compatible base pass for image planes. Some shader packs
        // discard entity-translucent quads entirely, which previously made the whole display blank.
        int renderLight = emissive ? LightTexture.FULL_BRIGHT : packedLight;
        emitQuad(stack, buffers.getBuffer(RenderType.entityCutoutNoCull(texture)),
                x0, x1, z0, z1, u0, u1, v0, v1, renderLight, packedOverlay);
        if (emissive) {
            emitQuad(stack, buffers.getBuffer(RenderType.entityTranslucentEmissive(texture)),
                    x0, x1, z0, z1, u0, u1, v0, v1, LightTexture.FULL_BRIGHT, packedOverlay);
            emitQuad(stack, buffers.getBuffer(RenderType.eyes(texture)),
                    x0, x1, z0, z1, u0, u1, v0, v1, LightTexture.FULL_BRIGHT, packedOverlay);
        }
    }

    private static void emitQuad(PoseStack stack, VertexConsumer consumer,
                                 float x0, float x1, float z0, float z1,
                                 float u0, float u1, float v0, float v1,
                                 int packedLight, int packedOverlay) {
        var pose = stack.last().pose();
        consumer.addVertex(pose, x0, DISPLAY_SURFACE_OFFSET, z0).setColor(255, 255, 255, 255).setUv(u0, v0)
                .setOverlay(packedOverlay).setLight(packedLight).setNormal(0, 1, 0);
        consumer.addVertex(pose, x1, DISPLAY_SURFACE_OFFSET, z0).setColor(255, 255, 255, 255).setUv(u1, v0)
                .setOverlay(packedOverlay).setLight(packedLight).setNormal(0, 1, 0);
        consumer.addVertex(pose, x1, DISPLAY_SURFACE_OFFSET, z1).setColor(255, 255, 255, 255).setUv(u1, v1)
                .setOverlay(packedOverlay).setLight(packedLight).setNormal(0, 1, 0);
        consumer.addVertex(pose, x0, DISPLAY_SURFACE_OFFSET, z1).setColor(255, 255, 255, 255).setUv(u0, v1)
                .setOverlay(packedOverlay).setLight(packedLight).setNormal(0, 1, 0);
    }

    private static void requestStrip(List<String> urls, int frameWidthPixels, int frameHeightPixels,
                                     boolean vertical, String key) {
        long now = System.currentTimeMillis();
        Long retryAt = STRIP_RETRY.get(key);
        if (retryAt != null && retryAt > now) {
            return;
        }
        if (STRIP_LOADING.putIfAbsent(key, true) != null) {
            return;
        }
        for (String url : urls) {
            request(url);
        }
        EXECUTOR.execute(() -> {
            NativeImage strip = null;
            try {
                Path stripFile = CACHE_DIR.resolve(key + ".strip.png");
                if (Files.isRegularFile(stripFile)) {
                    try (InputStream stream = Files.newInputStream(stripFile)) {
                        strip = NativeImage.read(stream);
                    }
                    LOGGER.info("Loaded display strip cache {} ({}x{})", stripFile,
                            strip.getWidth(), strip.getHeight());
                } else {
                    int stripWidth = vertical ? frameWidthPixels : frameWidthPixels * urls.size();
                    int stripHeight = vertical ? frameHeightPixels * urls.size() : frameHeightPixels;
                    LOGGER.info("Building display strip {}: {} frames, {}x{} pixels, vertical={}",
                            key, urls.size(), stripWidth, stripHeight, vertical);
                    strip = new NativeImage(stripWidth, stripHeight, true);
                    for (int index = 0; index < urls.size(); index++) {
                        String url = urls.get(index);
                        Path sourceFile = CACHE_DIR.resolve(cacheKey(url) + ".img");
                        NativeImage frame = new NativeImage(frameWidthPixels, frameHeightPixels, true);
                        if (!Files.isRegularFile(sourceFile)) {
                            // A download that is still active must not become a permanent blank frame.
                            // Once it has finished unsuccessfully, keep the slot as a transparent frame
                            // so one bad URL cannot suppress all other images in the strip.
                            frame.close();
                            if (LOADING.containsKey(url)) {
                                LOGGER.debug("Display source is still downloading: {}", url);
                                throw new SourceNotReadyException();
                            }
                            LOGGER.warn("Display source cache is missing, using transparent frame: {}", sourceFile);
                            frame = new NativeImage(frameWidthPixels, frameHeightPixels, true);
                        } else {
                            try (InputStream stream = Files.newInputStream(sourceFile)) {
                                try (NativeImage source = NativeImage.read(stream)) {
                                    LOGGER.info("Decoded display source {} ({}x{})", sourceFile,
                                            source.getWidth(), source.getHeight());
                                    source.resizeSubRectTo(0, 0, source.getWidth(), source.getHeight(), frame);
                                } catch (Exception invalidSource) {
                                    // Keep a transparent placeholder for HTML/error responses from image hosts.
                                    LOGGER.warn("Could not decode display source {}, using transparent frame", sourceFile,
                                            invalidSource);
                                    frame.fillRect(0, 0, frameWidthPixels, frameHeightPixels, 0);
                                }
                            }
                        }
                        int x = vertical ? 0 : index * frameWidthPixels;
                        int y = vertical ? index * frameHeightPixels : 0;
                        // NativeImage.copyRect is called on the source image. The destination
                        // image and destination coordinates come next, followed by the copy
                        // width and height. Passing these in the opposite order creates a strip
                        // whose frames all have a zero-sized copy and therefore render blank.
                        frame.copyRect(strip, 0, 0, x, y, frameWidthPixels, frameHeightPixels,
                                false, false);
                        frame.close();
                    }
                    Files.createDirectories(CACHE_DIR);
                    Path temporary = Files.createTempFile(CACHE_DIR, "display-strip-", ".tmp");
                    try {
                        strip.writeToFile(temporary);
                        try {
                            Files.move(temporary, stripFile, StandardCopyOption.ATOMIC_MOVE,
                                    StandardCopyOption.REPLACE_EXISTING);
                        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                            Files.move(temporary, stripFile, StandardCopyOption.REPLACE_EXISTING);
                        }
                    } finally {
                        Files.deleteIfExists(temporary);
                    }
                    LOGGER.info("Wrote display strip cache {}", stripFile);
                }
                NativeImage loaded = strip;
                Minecraft.getInstance().execute(() -> {
                    try {
                        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                                "reverser_addon", "display/strip/" + key);
                        Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(loaded));
                        STRIP_TEXTURES.put(key, location);
                        LOGGER.info("Registered display strip texture {} for {}", location, key);
                    } catch (Exception registerFailure) {
                        LOGGER.error("Failed to register display strip texture {}", key, registerFailure);
                        loaded.close();
                    } finally {
                        STRIP_LOADING.remove(key);
                    }
                });
                strip = null;
            } catch (SourceNotReadyException notReady) {
                STRIP_RETRY.put(key, System.currentTimeMillis() + STRIP_RETRY_DELAY_MS);
                STRIP_LOADING.remove(key);
                closeQuietly(strip);
            } catch (Exception failure) {
                LOGGER.warn("Display strip build failed for {}", key, failure);
                STRIP_RETRY.put(key, System.currentTimeMillis() + STRIP_RETRY_DELAY_MS);
                STRIP_LOADING.remove(key);
                closeQuietly(strip);
            }
        });
    }

    private static void request(String url) {
        if (TEXTURES.containsKey(url) || LOADING.putIfAbsent(url, true) != null) {
            return;
        }
        EXECUTOR.execute(() -> {
            NativeImage image = null;
            Path cacheFile = null;
            Path temporary = null;
            HttpURLConnection connection = null;
            try {
                URI uri = URI.create(url);
                String scheme = uri.getScheme();
                if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                    return;
                }

                String cacheKey = cacheKey(url);
                cacheFile = CACHE_DIR.resolve(cacheKey + ".img");
                Files.createDirectories(CACHE_DIR);
                LOGGER.info("Preparing display image {} -> {}", url, cacheFile);
                if (!Files.isRegularFile(cacheFile)) {
                    connection = (HttpURLConnection) uri.toURL().openConnection();
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(10000);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("User-Agent", "ShanhaiiOmiyaDashpanels/1.1.3");
                    int responseCode = connection.getResponseCode();
                    LOGGER.info("Display image response {}: {} ({})", responseCode, url,
                            connection.getContentType());
                    if (responseCode < HttpURLConnection.HTTP_OK || responseCode >= HttpURLConnection.HTTP_MULT_CHOICE) {
                        throw new IllegalStateException("Image server returned HTTP " + responseCode);
                    }
                    if (connection.getContentLengthLong() > MAX_DOWNLOAD_SIZE) {
                        throw new IllegalStateException("Image download is too large");
                    }

                    temporary = Files.createTempFile(CACHE_DIR, "display-", ".tmp");
                    try (InputStream stream = connection.getInputStream();
                         OutputStream output = Files.newOutputStream(temporary)) {
                        byte[] buffer = new byte[8192];
                        long total = 0;
                        int read;
                        while ((read = stream.read(buffer)) != -1) {
                            total += read;
                            if (total > MAX_DOWNLOAD_SIZE) {
                                throw new IllegalStateException("Image download is too large");
                            }
                            output.write(buffer, 0, read);
                        }
                    }
                    try {
                        Files.move(temporary, cacheFile, StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                    } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                        Files.move(temporary, cacheFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                    temporary = null;
                }

                try (InputStream stream = Files.newInputStream(cacheFile)) {
                    image = NativeImage.read(stream);
                } catch (Exception invalidCache) {
                    LOGGER.warn("Could not decode cached display image {}, deleting cache", cacheFile,
                            invalidCache);
                    Files.deleteIfExists(cacheFile);
                    throw invalidCache;
                }
                LOGGER.info("Decoded display image {} ({}x{})", cacheFile, image.getWidth(), image.getHeight());

                NativeImage loaded = image;
                Minecraft.getInstance().execute(() -> {
                    try {
                        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                                "reverser_addon", "display/" + cacheKey);
                        Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(loaded));
                        TEXTURES.put(url, location);
                        LOGGER.info("Registered display image texture {} for {}", location, url);
                    } catch (Exception registerFailure) {
                        LOGGER.error("Failed to register display image texture for {}", url, registerFailure);
                        loaded.close();
                    } finally {
                        LOADING.remove(url);
                    }
                });
                image = null;
            } catch (Exception failure) {
                LOGGER.warn("Display image download/decode failed: {}", url, failure);
                closeQuietly(image);
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (Exception ignoredDelete) {
                    }
                }
                LOADING.remove(url);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    private static String stripKey(List<String> urls, int frameWidthPixels, int frameHeightPixels,
                                   boolean vertical) {
        // Bump the cache schema whenever strip assembly changes so old blank strips cannot survive an update.
        // Bump the schema so strips generated by the old, incorrectly ordered copyRect call
        // are rebuilt instead of being loaded as permanently transparent textures.
        StringBuilder input = new StringBuilder("strip-v4\n")
                .append(vertical ? "v\n" : "h\n")
                .append(frameWidthPixels).append('x').append(frameHeightPixels).append('\n');
        urls.forEach(url -> input.append(url).append('\n'));
        try {
            return hash(input.toString());
        } catch (Exception exception) {
            return Integer.toHexString(input.toString().hashCode());
        }
    }

    private static String cacheKey(String url) throws Exception {
        return hash(url);
    }

    private static String hash(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder hash = new StringBuilder();
        for (byte byteValue : bytes) {
            hash.append(String.format("%02x", byteValue));
        }
        return hash.toString();
    }

    private static void closeQuietly(NativeImage image) {
        if (image != null) {
            try {
                image.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static final class SourceNotReadyException extends Exception {
    }
}
