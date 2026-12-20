package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class ConsistLibraryTest {
    @Test void sideIsBoundToPublishedHashAndDirection(@TempDir Path dir) throws IOException {
        ConsistLibrary library = new ConsistLibrary(dir);
        byte[] bytes = {1, 2, 3};
        String id = ConsistLibrary.digest(bytes);
        JsonObject query = new JsonObject();
        query.addProperty("id", id);
        query.addProperty("reverse", true);
        assertThrows(IllegalArgumentException.class, () -> library.side(query, false));
        var entry = new JsonObject();
        entry.addProperty("kind", "blueprint");
        entry.addProperty("name", "BP101-P");
        library.commit("tester", Map.of(id, bytes), Map.of(id, entry));
        JsonObject upload = query.deepCopy();
        upload.addProperty("png", png(512));
        assertThrows(IllegalArgumentException.class, () -> library.side(upload, false));
        library.side(upload, true);
        upload.addProperty("png", png(513));
        assertThrows(IOException.class, () -> library.side(upload, true));
        upload.addProperty("png", "AAAA");
        assertThrows(IOException.class, () -> library.side(upload, true));
        var reopened = new ConsistLibrary(dir);
        assertEquals(png(512), reopened.side(query, false).get("png").getAsString());
        query.addProperty("reverse", false);
        assertFalse(reopened.side(query, false).has("png"));
        assertEquals(1, reopened.list("entries").size());
    }

    private static String png(int width) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 128, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static JsonObject links(String input) {
        JsonObject result = new JsonObject();
        ConsistLibrary.copyLinks(JsonParser.parseString(input).getAsJsonObject(), result, 3);
        return result;
    }

    @Test void mixedConsistPreservesOrderAndVersion() {
        var train = links("""
                {"links":[{"bp":"required","mu":"required"},{"mu":"off","bp":"auto"}]}
                """);
        var same = links("""
                {"links":[{"mu":"required","bp":"required"},{"bp":"auto","mu":"off"}]}
                """);
        assertEquals(train.toString(), same.toString());
        assertEquals(train, links(train.toString()));
        assertEquals("off", train.getAsJsonArray("links").get(1).getAsJsonObject().get("mu").getAsString());
        assertNotEquals(links("""
                {"links":[{"mu":"off","bp":"auto"},{"bp":"required","mu":"required"}]}
                """), train);
    }

    @Test void inheritedPairsKeepLegacyManifest() {
        assertEquals(links("{}").toString(), links("""
                {"links":[{},{}]}
                """).toString());
    }

    @Test void rejectsStalePositionsAndUnsupportedModes() {
        assertThrows(IllegalArgumentException.class, () -> links("""
                {"links":[{"mu":"off"}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> links("""
                {"links":[{},{"bp":"always"}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> links("""
                {"links":[{},{"bpp":"required"}]}
                """));
    }
}
