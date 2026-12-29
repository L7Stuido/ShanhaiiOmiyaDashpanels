package com.shanhaii.omiyadashpanels.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Owned by the world's single audio I/O worker. Only server-approved blueprints create bindings. */
final class AudioCatalog {
    private final Path root;
    private final Path objects;
    private final Map<String, Set<String>> bindings = new HashMap<>();
    private final Map<String, Set<String>> owners = new HashMap<>();
    private final Map<String, Integer> sizes = new HashMap<>();
    private final LinkedHashMap<String, byte[]> hot = new LinkedHashMap<>(16, .75f, true);
    private int cached;

    AudioCatalog(Path directory) {
        root = directory;
        objects = root.resolve("objects");
    }

    void load() throws IOException {
        Path refs = root.resolve("refs");
        if (!Files.isDirectory(refs)) return;
        try (var list = Files.newDirectoryStream(refs, "*.txt")) {
            for (var file : list) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - 4);
                if (!AudioFiles.valid(id) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        || Files.size(file) > AudioFiles.MAX_REFS * 65L) continue;
                var hashes = Set.copyOf(Files.readAllLines(file, StandardCharsets.US_ASCII));
                if (!hashes.isEmpty() && hashes.size() <= AudioFiles.MAX_REFS && hashes.stream().allMatch(AudioFiles::valid))
                    bind(id, hashes);
            }
        }
    }

    boolean known(String blueprint) { return bindings.containsKey(blueprint); }

    void register(String blueprint, Set<String> hashes) throws IOException {
        if (!AudioFiles.valid(blueprint) || hashes.isEmpty() || hashes.size() > AudioFiles.MAX_REFS
                || !hashes.stream().allMatch(AudioFiles::valid) || known(blueprint)) return;
        long bytes = 0;
        for (String hash : hashes) bytes += size(hash);
        if (bytes > AudioFiles.MAX_PROJECT) throw new IOException("走行音合计超过 32 MiB");
        AudioFiles.publish(root.resolve("refs").resolve(blueprint + ".txt"),
                String.join("\n", hashes).getBytes(StandardCharsets.US_ASCII));
        bind(blueprint, hashes);
    }

    private void bind(String blueprint, Set<String> hashes) {
        bindings.put(blueprint, Set.copyOf(hashes));
        for (String hash : hashes) owners.computeIfAbsent(hash, ignored -> new HashSet<>()).add(blueprint);
    }

    void remove(String blueprint) throws IOException {
        if (!AudioFiles.valid(blueprint)) return;
        var refs = bindings.remove(blueprint);
        if (refs == null) return;
        for (String hash : refs) {
            var ids = owners.get(hash);
            ids.remove(blueprint);
            if (ids.isEmpty()) {
                owners.remove(hash);
                sizes.remove(hash);
                var dropped = hot.remove(hash);
                if (dropped != null) cached -= dropped.length;
            }
        }
        Files.deleteIfExists(root.resolve("refs").resolve(blueprint + ".txt"));
    }

    boolean accepts(String blueprint, String hash) {
        return bindings.getOrDefault(blueprint, Set.of()).contains(hash);
    }

    boolean published(String hash) { return owners.containsKey(hash); }

    private int size(String hash) throws IOException {
        Integer size = sizes.get(hash);
        if (size != null) return size;
        Path path = AudioFiles.path(objects, hash);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return 0;
        int bytes = (int)Math.min(AudioFiles.MAX_FILE, Files.size(path));
        sizes.put(hash, bytes);
        return bytes;
    }

    boolean fits(String blueprint, String hash, int size) throws IOException {
        if (!accepts(blueprint, hash) || size <= 0 || size > AudioFiles.MAX_FILE) return false;
        long bytes = size;
        for (String ref : bindings.get(blueprint)) if (!ref.equals(hash)) bytes += size(ref);
        return bytes <= AudioFiles.MAX_PROJECT;
    }

    private void remember(String hash, byte[] data) {
        sizes.put(hash, data.length);
        var previous = hot.put(hash, data);
        if (previous != null) cached -= previous.length;
        cached += data.length;
        while (cached > 16 * 1024 * 1024) cached -= hot.pollFirstEntry().getValue().length;
    }

    byte[] find(String hash) {
        if (!published(hash)) return null;
        var bytes = hot.get(hash);
        if (bytes != null) return bytes;
        try {
            bytes = AudioFiles.read(objects, hash);
            remember(hash, bytes);
            return bytes;
        } catch (IOException missingOrInvalid) {
            return null;
        }
    }

    void save(String blueprint, String hash, byte[] data) throws IOException {
        if (!fits(blueprint, hash, data.length)) throw new IOException("未授权或走行音合计超过 32 MiB");
        AudioFiles.store(objects, hash, data);
        remember(hash, data);
    }
}
