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

package party.maigo.visiondisplay.media.quantize;

import java.util.Objects;
import party.maigo.visiondisplay.api.palette.MapPalette;

/**
 * Immutable precomputed Oklab nearest-colour lookup table for a {@link MapPalette} (P3, P9).
 *
 * <p>Uses {@link #COLOUR_BITS} bits per channel ({@code 128 x 128 x 128 = 2 MiB}) so each pixel quantises with a single
 * array read and zero allocations. Thread-safe: all backing arrays are populated once at construction and never
 * mutated afterwards.
 */
public final class OklabPaletteTable {
    /** Number of colour bits indexed per RGB channel ({@code 7} bits = 128 levels, 2 MiB table). */
    public static final int COLOUR_BITS = 7;

    /** Transparent palette index emitted for pixels below the alpha threshold. */
    public static final byte TRANSPARENT = 0;

    private static final int LEVELS = 1 << COLOUR_BITS;
    private static final int SHIFT = 8 - COLOUR_BITS;
    private static final int MASK = LEVELS - 1;
    private static final int TABLE_SIZE = LEVELS * LEVELS * LEVELS;

    private final byte[] table;
    private final int[] paletteArgb;
    private final long paletteHash;

    private OklabPaletteTable(byte[] table, int[] paletteArgb, long paletteHash) {
        this.table = table;
        this.paletteArgb = paletteArgb;
        this.paletteHash = paletteHash;
    }

    /**
     * Builds an Oklab lookup table for {@code palette}.
     *
     * @param palette the target map palette
     * @return the immutable lookup table
     */
    public static OklabPaletteTable from(MapPalette palette) {
        Objects.requireNonNull(palette, "palette");

        int size = palette.size();
        int[] argb = new int[size];
        int opaqueCount = 0;

        for (int i = 0; i < size; i++) {
            argb[i] = palette.argb(i);
            if (!palette.isTransparent(i)) {
                opaqueCount++;
            }
        }

        if (opaqueCount == 0) {
            throw new IllegalArgumentException("palette contains no opaque colours");
        }

        byte[] opaqueIndices = new byte[opaqueCount];
        float[] palL = new float[opaqueCount];
        float[] palA = new float[opaqueCount];
        float[] palB = new float[opaqueCount];
        populatePaletteOklab(palette, argb, opaqueIndices, palL, palA, palB);

        byte[] lut = buildLookupTable(opaqueIndices, palL, palA, palB);

        return new OklabPaletteTable(lut, argb, palette.hash());
    }

    /**
     * Returns the 64-bit hash of the palette this table was built from.
     *
     * @return the palette hash
     */
    public long paletteHash() {
        return paletteHash;
    }

    /**
     * Returns the 32-bit ARGB colour of an unsigned palette index without calling through an interface (P3).
     *
     * @param unsignedIndex the unsigned palette index in {@code [0, size)}
     * @return the ARGB colour
     */
    public int paletteArgb(int unsignedIndex) {
        return paletteArgb[unsignedIndex];
    }

    /**
     * Looks up the nearest opaque palette index for an RGB triple in {@code [0, 255]} without allocating.
     *
     * @param r red channel ({@code 0..255})
     * @param g green channel ({@code 0..255})
     * @param b blue channel ({@code 0..255})
     * @return the nearest palette index
     */
    public byte lookupRgb(int r, int g, int b) {
        int index = (((r >>> SHIFT) & MASK) << (COLOUR_BITS * 2))
                | (((g >>> SHIFT) & MASK) << COLOUR_BITS)
                | ((b >>> SHIFT) & MASK);

        return table[index];
    }

    /**
     * Looks up the nearest palette index for a 32-bit ARGB pixel, returning {@link #TRANSPARENT} when its alpha is
     * below {@code alphaThreshold}, without allocating.
     *
     * @param argb the 32-bit ARGB pixel
     * @param alphaThreshold alpha threshold in {@code [0, 255]}
     * @return the palette index
     */
    public byte lookupArgb(int argb, int alphaThreshold) {
        if ((argb >>> 24) < alphaThreshold) {
            return TRANSPARENT;
        }

        int index = (((argb >>> (16 + SHIFT)) & MASK) << (COLOUR_BITS * 2))
                | (((argb >>> (8 + SHIFT)) & MASK) << COLOUR_BITS)
                | ((argb >>> SHIFT) & MASK);

        return table[index];
    }

    /**
     * Quantises one row of ARGB pixels into palette indices without allocating (P3).
     *
     * @param argb source ARGB pixels
     * @param srcOffset starting offset in {@code argb}
     * @param width number of pixels to quantise
     * @param alphaThreshold alpha threshold in {@code [0, 255]}
     * @param out destination palette-index buffer
     * @param outOffset starting offset in {@code out}
     */
    public void quantizeRow(int[] argb, int srcOffset, int width, int alphaThreshold, byte[] out, int outOffset) {
        Objects.checkFromIndexSize(srcOffset, width, argb.length);
        Objects.checkFromIndexSize(outOffset, width, out.length);

        byte[] lut = this.table;

        for (int x = 0; x < width; x++) {
            int pixel = argb[srcOffset + x];
            if ((pixel >>> 24) < alphaThreshold) {
                out[outOffset + x] = TRANSPARENT;
            } else {
                int lutIndex = (((pixel >>> (16 + SHIFT)) & MASK) << (COLOUR_BITS * 2))
                        | (((pixel >>> (8 + SHIFT)) & MASK) << COLOUR_BITS)
                        | ((pixel >>> SHIFT) & MASK);
                out[outOffset + x] = lut[lutIndex];
            }
        }
    }

    /**
     * Quantises an entire row-major ARGB frame into palette indices without allocating (P3).
     *
     * @param argb source row-major ARGB pixels
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @param alphaThreshold alpha threshold in {@code [0, 255]}
     * @param out destination row-major palette indices
     */
    public void quantizeFrame(int[] argb, int width, int height, int alphaThreshold, byte[] out) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("quantize dimensions must be positive: " + width + "x" + height);
        }

        int pixelCount = Math.multiplyExact(width, height);
        quantizeRow(argb, 0, pixelCount, alphaThreshold, out, 0);
    }

    private static void populatePaletteOklab(
            MapPalette palette, int[] argb, byte[] opaqueIndices, float[] palL, float[] palA, float[] palB) {
        int next = 0;

        for (int i = 0; i < argb.length; i++) {
            if (palette.isTransparent(i)) {
                continue;
            }

            int color = argb[i];
            double lr = srgbToLinear(((color >>> 16) & 0xFF) / 255.0);
            double lg = srgbToLinear(((color >>> 8) & 0xFF) / 255.0);
            double lb = srgbToLinear((color & 0xFF) / 255.0);

            double l = Math.cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb);
            double m = Math.cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb);
            double s = Math.cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb);

            opaqueIndices[next] = (byte) i;
            palL[next] = (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s);
            palA[next] = (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s);
            palB[next] = (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);
            next++;
        }
    }

    private static byte[] buildLookupTable(byte[] opaqueIndices, float[] palL, float[] palA, float[] palB) {
        double[] linearLevels = new double[LEVELS];
        for (int i = 0; i < LEVELS; i++) {
            int representative = (i << SHIFT) | (1 << (SHIFT - 1));
            linearLevels[i] = srgbToLinear(Math.min(255, representative) / 255.0);
        }

        byte[] lut = new byte[TABLE_SIZE];
        int count = opaqueIndices.length;

        for (int r = 0; r < LEVELS; r++) {
            double lr = linearLevels[r];
            int rBase = r << (COLOUR_BITS * 2);

            for (int g = 0; g < LEVELS; g++) {
                double lg = linearLevels[g];
                int rgBase = rBase | (g << COLOUR_BITS);
                double lBase = 0.4122214708 * lr + 0.5363325363 * lg;
                double mBase = 0.2119034982 * lr + 0.6806995451 * lg;
                double sBase = 0.0883024619 * lr + 0.2817188376 * lg;

                for (int b = 0; b < LEVELS; b++) {
                    double lb = linearLevels[b];
                    double l = Math.cbrt(lBase + 0.0514459929 * lb);
                    double m = Math.cbrt(mBase + 0.1073969566 * lb);
                    double s = Math.cbrt(sBase + 0.6299787005 * lb);

                    float okL = (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s);
                    float okA = (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s);
                    float okB = (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);

                    lut[rgBase | b] = nearestOklab(okL, okA, okB, opaqueIndices, palL, palA, palB, count);
                }
            }
        }

        return lut;
    }

    private static byte nearestOklab(
            float okL,
            float okA,
            float okB,
            byte[] opaqueIndices,
            float[] palL,
            float[] palA,
            float[] palB,
            int count) {
        byte bestIndex = opaqueIndices[0];
        float bestDistance = Float.POSITIVE_INFINITY;

        for (int i = 0; i < count; i++) {
            float dL = okL - palL[i];
            float da = okA - palA[i];
            float db = okB - palB[i];
            float dist = dL * dL + da * da + db * db;

            if (dist < bestDistance) {
                bestDistance = dist;
                bestIndex = opaqueIndices[i];
            }
        }

        return bestIndex;
    }

    private static double srgbToLinear(double c) {
        if (c <= 0.04045) {
            return c / 12.92;
        }

        return Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
