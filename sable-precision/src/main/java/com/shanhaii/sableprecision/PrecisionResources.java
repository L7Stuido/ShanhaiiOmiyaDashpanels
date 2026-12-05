package com.shanhaii.sableprecision;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class PrecisionResources {
    private PrecisionResources() {}

    public static Path library(Path root, String name) throws IOException {
        try (var input = PrecisionResources.class.getResourceAsStream("/sable_precision/" + name)) {
            if (input == null) throw new FileNotFoundException(name);
            byte[] bytes = input.readAllBytes();
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] expected = digest.digest(bytes);
            Path directory = Files.createDirectories(root.resolve("precision").resolve(HexFormat.of().formatHex(expected)));
            Path target = directory.resolve(name);
            if (!Files.exists(target)) {
                Path temp = Files.createTempFile(directory, "extract-", ".tmp");
                try {
                    Files.write(temp, bytes);
                    try {
                        Files.move(temp, target);
                    } catch (FileAlreadyExistsException raced) {
                        // Another server finished extracting this content first.
                    }
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            if (!MessageDigest.isEqual(expected, digest.digest(Files.readAllBytes(target))))
                throw new IOException("Damaged Sable Precision library: " + target);
            return target;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
