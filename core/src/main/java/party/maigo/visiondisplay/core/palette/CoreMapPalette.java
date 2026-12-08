/*
 * Copyright 2026 retouching
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package party.maigo.visiondisplay.core.palette;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import party.maigo.visiondisplay.api.palette.MapPalette;

/**
 * Immutable Minecraft map palette backed by a data file in {@code core} resources.
 *
 * <p>The 64-bit palette hash is the first 8 bytes (big-endian) of the SHA-256 digest computed over the expanded RGB
 * table in index order: 3 bytes {@code (R, G, B)} per entry from index {@code 0} to {@code size() - 1}. Instances are
 * immutable and safe to share across threads.
 */
public final class CoreMapPalette implements MapPalette {
    private static final int SHADES_PER_BASE = 4;
    private static final int ALPHA_THRESHOLD = 128;
    private static final int MAX_ENTRIES = 256;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String MINECRAFT_1_21_RESOURCE = "minecraft-1.21.palette";

    private static final CoreMapPalette MINECRAFT_1_21 = load(MINECRAFT_1_21_RESOURCE);

    private final int[] argb;
    private final long hash;

    private CoreMapPalette(int[] argb, long hash) {
        this.argb = argb;
        this.hash = hash;
    }

    /**
     * Returns the standard Minecraft 1.21 through 26.3 map palette (248 entries: 4 transparent, 244 opaque).
     *
     * @return the Minecraft 1.21 map palette
     */
    public static CoreMapPalette minecraft1_21() {
        return MINECRAFT_1_21;
    }

    /**
     * Validates that every unsigned byte in {@code indices} is within {@code palette.size()}, allocating zero bytes
     * (P3, P14).
     *
     * @param indices palette index buffer to check
     * @param palette active map palette
     * @return {@code -1} when every byte is valid, or the first offending position in {@code indices}
     */
    public static int validateIndices(byte[] indices, MapPalette palette) {
        Objects.requireNonNull(indices, "indices");
        Objects.requireNonNull(palette, "palette");

        int paletteSize = palette.size();

        for (int i = 0; i < indices.length; i++) {
            if (Byte.toUnsignedInt(indices[i]) >= paletteSize) {
                return i;
            }
        }

        return -1;
    }

    private static CoreMapPalette load(String resourceName) {
        Objects.requireNonNull(resourceName, "resourceName");

        InputStream stream = CoreMapPalette.class.getResourceAsStream(resourceName);
        if (stream == null) {
            throw new IllegalStateException("palette resource missing: " + resourceName);
        }

        List<String> lines = new ArrayList<>();

        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (IOException failure) {
            throw new IllegalStateException("palette resource unreadable: " + resourceName, failure);
        }

        return parse(lines);
    }

    static CoreMapPalette parse(List<String> lines) {
        Objects.requireNonNull(lines, "lines");

        int[] shades = null;
        List<Integer> baseRgb = new ArrayList<>();

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            if (line.startsWith("shades ")) {
                if (shades != null) {
                    throw new IllegalArgumentException("palette shades declared more than once");
                }

                shades = parseShades(line);
                continue;
            }

            if (shades == null) {
                throw new IllegalArgumentException("palette shades must appear before base colours");
            }

            int expectedBase = baseRgb.size();
            baseRgb.add(parseBaseColour(line, expectedBase));
        }

        if (shades == null || baseRgb.size() < 2) {
            throw new IllegalArgumentException("palette definition must include shades and at least one opaque base");
        }

        int totalEntries = Math.multiplyExact(baseRgb.size(), SHADES_PER_BASE);
        if (totalEntries > MAX_ENTRIES) {
            throw new IllegalArgumentException("palette exceeds 256 entries: " + totalEntries);
        }

        int[] expanded = expandColours(baseRgb, shades, totalEntries);
        long computedHash = computeHash(expanded);

        return new CoreMapPalette(expanded, computedHash);
    }

    @Override
    public int size() {
        return argb.length;
    }

    @Override
    public boolean isValidIndex(int index) {
        return index >= 0 && index < argb.length;
    }

    @Override
    public boolean isTransparent(int index) {
        checkIndex(index);

        return (argb[index] >>> 24) == 0;
    }

    @Override
    public int argb(int index) {
        checkIndex(index);

        return argb[index];
    }

    @Override
    public byte nearest(int argbColor) {
        if ((argbColor >>> 24) < ALPHA_THRESHOLD) {
            return 0;
        }

        int r = (argbColor >>> 16) & 0xFF;
        int g = (argbColor >>> 8) & 0xFF;
        int b = argbColor & 0xFF;
        int bestIndex = SHADES_PER_BASE;
        int bestDistance = Integer.MAX_VALUE;

        for (int i = SHADES_PER_BASE; i < argb.length; i++) {
            int entry = argb[i];
            int dr = r - ((entry >>> 16) & 0xFF);
            int dg = g - ((entry >>> 8) & 0xFF);
            int db = b - (entry & 0xFF);
            int distance = dr * dr + dg * dg + db * db;

            if (distance < bestDistance) {
                bestDistance = distance;
                bestIndex = i;
                if (distance == 0) {
                    break;
                }
            }
        }

        return (byte) bestIndex;
    }

    @Override
    public long hash() {
        return hash;
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= argb.length) {
            throw new IllegalArgumentException("palette index out of range: " + index);
        }
    }

    private static int[] parseShades(String line) {
        String[] parts = WHITESPACE.split(line, -1);
        if (parts.length != SHADES_PER_BASE + 1) {
            throw new IllegalArgumentException("palette shades must have 4 multipliers: " + line);
        }

        int[] shades = new int[SHADES_PER_BASE];

        for (int i = 0; i < SHADES_PER_BASE; i++) {
            int value = parseDecimal(parts[i + 1], "shade multiplier");
            if (value < 0 || value > 255) {
                throw new IllegalArgumentException("shade multiplier out of range: " + value);
            }

            shades[i] = value;
        }

        return shades;
    }

    private static int parseBaseColour(String line, int expectedBase) {
        String[] parts = WHITESPACE.split(line, -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("palette base line malformed: " + line);
        }

        int baseIndex = parseDecimal(parts[0], "base index");
        if (baseIndex != expectedBase) {
            throw new IllegalArgumentException(
                    "palette base index out of order: expected " + expectedBase + ", found " + baseIndex);
        }

        String hex = parts[1];
        if (hex.length() != 6) {
            throw new IllegalArgumentException("palette RGB hex must be 6 digits: " + hex);
        }

        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("palette RGB hex invalid: " + hex, failure);
        }
    }

    private static int parseDecimal(String text, String label) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("palette " + label + " invalid: " + text, failure);
        }
    }

    private static int[] expandColours(List<Integer> baseRgb, int[] shades, int totalEntries) {
        int[] expanded = new int[totalEntries];

        for (int base = 1; base < baseRgb.size(); base++) {
            int rgb = baseRgb.get(base);
            int br = (rgb >>> 16) & 0xFF;
            int bg = (rgb >>> 8) & 0xFF;
            int bb = rgb & 0xFF;

            for (int shade = 0; shade < SHADES_PER_BASE; shade++) {
                int mult = shades[shade];
                int r = (br * mult) / 255;
                int g = (bg * mult) / 255;
                int b = (bb * mult) / 255;

                expanded[base * SHADES_PER_BASE + shade] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }

        return expanded;
    }

    private static long computeHash(int[] expanded) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", failure);
        }

        byte[] rgbBytes = new byte[expanded.length * 3];

        for (int i = 0; i < expanded.length; i++) {
            int entry = expanded[i];
            int offset = i * 3;
            rgbBytes[offset] = (byte) (entry >>> 16);
            rgbBytes[offset + 1] = (byte) (entry >>> 8);
            rgbBytes[offset + 2] = (byte) entry;
        }

        byte[] sum = digest.digest(rgbBytes);
        long value = 0L;

        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (sum[i] & 0xFFL);
        }

        return value;
    }
}
