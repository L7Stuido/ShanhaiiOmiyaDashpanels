package jp.omiyalab.omiyasignals.rail;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

public final class TrainNumbers {
    private TrainNumbers() {}

    public static String allocate(Collection<String> used) {
        Set<String> taken = new HashSet<>();
        if (used != null) {
            for (String value : used) {
                if (value != null && !value.isBlank()) {
                    taken.add(value.trim());
                }
            }
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 1024; attempt++) {
            String candidate = String.format("%04d", random.nextInt(10000));
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
        return String.format("%04d", random.nextInt(10000));
    }

    public static String colorFor(String trainNumber) {
        int hash = trainNumber == null ? 0 : trainNumber.hashCode();
        float hue = Math.floorMod(hash, 360) / 360f;
        return rgb(hsl(hue, 0.62f, 0.52f));
    }

    public static boolean matches(String expression, String name) {
        if (expression == null || expression.isBlank() || name == null || name.isBlank()) {
            return false;
        }
        String normalizedName = name.toLowerCase(Locale.ROOT);
        for (String raw : expression.split("[,;|]")) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) {
                continue;
            }
            if (!token.contains("*") && !token.contains("?")) {
                if (normalizedName.contains(token) || token.equals(normalizedName)) {
                    return true;
                }
                continue;
            }
            StringBuilder regex = new StringBuilder();
            for (char character : token.toCharArray()) {
                if (character == '*') regex.append(".*");
                else if (character == '?') regex.append('.');
                else regex.append(Pattern.quote(String.valueOf(character)));
            }
            if (normalizedName.matches(regex.toString())) {
                return true;
            }
        }
        return false;
    }

    private static float[] hsl(float h, float s, float l) {
        float q = l < 0.5f ? l * (1 + s) : l + s - l * s;
        float p = 2 * l - q;
        return new float[] { hue(p, q, h + 1f / 3f), hue(p, q, h), hue(p, q, h - 1f / 3f) };
    }

    private static float hue(float p, float q, float t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1f / 6f) return p + (q - p) * 6 * t;
        if (t < 0.5f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6;
        return p;
    }

    private static String rgb(float[] channels) {
        int r = Math.round(channels[0] * 255);
        int g = Math.round(channels[1] * 255);
        int b = Math.round(channels[2] * 255);
        return String.format("#%02X%02X%02X", r, g, b);
    }
}
