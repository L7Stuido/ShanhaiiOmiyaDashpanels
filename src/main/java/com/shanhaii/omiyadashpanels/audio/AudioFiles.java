package com.shanhaii.omiyadashpanels.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Both peers verify the bytes before publishing any content-addressed object. */
public final class AudioFiles {
    public static final int MAX_FILE = 4 * 1024 * 1024;
    public static final int MAX_PROJECT = 32 * 1024 * 1024;
    public static final int MAX_REFS = 256;
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final int[] CRC = crcTable();

    private AudioFiles() {}

    public static boolean valid(String hash) {
        return hash != null && HASH.matcher(hash).matches();
    }

    public static String sha(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Path path(Path dir, String hash) {
        if (!valid(hash)) throw new IllegalArgumentException("走行音摘要无效");
        return dir.resolve(hash + ".ogg");
    }

    public static byte[] read(Path dir, String hash) throws IOException {
        Path path = path(dir, hash);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_FILE)
            throw new IOException("走行音不存在或超过 4 MiB");
        byte[] data;
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            data = stream.readNBytes(MAX_FILE + 1);
        }
        verify(hash, data);
        return data;
    }

    public static void store(Path dir, String hash, byte[] data) throws IOException {
        verify(hash, data);
        publish(path(dir, hash), data);
    }

    static void publish(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "audio-", ".tmp");
        try {
            Files.write(temp, data);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static int[] crcTable() {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int value = i << 24;
            for (int bit = 0; bit < 8; bit++)
                value = (value << 1) ^ (value < 0 ? 0x04c11db7 : 0);
            table[i] = value;
        }
        return table;
    }

    /** Single logical Ogg/Vorbis stream, including laced headers, page CRC and final sample count. */
    public static void verify(String hash, byte[] data) throws IOException {
        if (!valid(hash) || data == null || data.length < 58 || data.length > MAX_FILE || !hash.equals(sha(data)))
            throw new IOException("走行音大小或 SHA-256 校验失败");
        var in = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int serial = in.getInt(14);
        int page = 0, packets = 0, rate = 0, length = 0;
        long samples = 0;
        byte[] prefix = new byte[30];
        boolean end = false;
        while (in.hasRemaining()) {
            int start = in.position();
            if (end || in.remaining() < 27 || in.getInt() != 0x5367674f || in.get() != 0) throw invalid();
            int flags = in.get() & 255;
            long granule = in.getLong();
            if ((flags & ~7) != 0 || ((flags & 1) != 0) != (length > 0) || ((flags & 2) != 0) != (page == 0)
                    || in.getInt() != serial || in.getInt() != page++) throw invalid();
            int expected = in.getInt();
            int segments = in.get() & 255;
            if (segments == 0 || in.remaining() < segments) throw invalid();
            in.position(in.position() + segments);
            for (int i = 0; i < segments; i++) {
                int n = data[start + 27 + i] & 255;
                if (in.remaining() < n) throw invalid();
                if (length < prefix.length)
                    System.arraycopy(data, in.position(), prefix, length, Math.min(n, prefix.length - length));
                in.position(in.position() + n);
                length += n;
                if (n == 255) continue;
                if (packets < 3) {
                    if (length < 7 || prefix[0] != 1 + 2 * packets || prefix[1] != 'v' || prefix[2] != 'o'
                            || prefix[3] != 'r' || prefix[4] != 'b' || prefix[5] != 'i' || prefix[6] != 's') throw invalid();
                    if (packets == 0) {
                        var header = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN);
                        rate = header.getInt(12);
                        int small = prefix[28] & 15, large = (prefix[28] & 255) >>> 4;
                        if (length != 30 || header.getInt(7) != 0 || prefix[11] != 1 || rate < 22050 || rate > 48000
                                || small < 6 || small > large || large > 13 || prefix[29] != 1) throw invalid();
                    }
                } else if (length == 0 || (prefix[0] & 1) != 0) throw invalid();
                packets++;
                length = 0;
            }
            int crc = 0;
            for (int i = start; i < in.position(); i++) {
                int b = i >= start + 22 && i < start + 26 ? 0 : data[i] & 255;
                crc = (crc << 8) ^ CRC[(crc >>> 24) ^ b];
            }
            if (expected != crc || granule < -1 || granule > rate * 30L) throw invalid();
            if (granule != -1) {
                if (granule < samples) throw invalid();
                samples = granule;
            }
            end = (flags & 4) != 0;
            if (end && (granule <= 0 || length != 0)) throw invalid();
        }
        if (!end || packets < 4) throw invalid();
    }

    private static IOException invalid() {
        return new IOException("走行音需要完整单声道 Ogg Vorbis，22050–48000 Hz，时长不超过 30 秒");
    }
}
