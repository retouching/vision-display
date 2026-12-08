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

package party.maigo.visiondisplay.media.dither;

import java.util.Arrays;
import java.util.Objects;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

/**
 * Allocation-free dithering kernels supporting {@link DitherMode#NONE}, {@link DitherMode#BAYER},
 * {@link DitherMode#BLUE_NOISE} and {@link DitherMode#FLOYD_STEINBERG} (P3).
 */
public final class Ditherer {
    private static final int ORDERED_SPREAD = 32;

    private static final int[] BAYER_8X8 = {
        0, 32, 8, 40, 2, 34, 10, 42,
        48, 16, 56, 24, 50, 18, 58, 26,
        12, 44, 4, 36, 14, 46, 6, 38,
        60, 28, 52, 20, 62, 30, 54, 22,
        3, 35, 11, 43, 1, 33, 9, 41,
        51, 19, 59, 27, 49, 17, 57, 25,
        15, 47, 7, 39, 13, 45, 5, 37,
        63, 31, 55, 23, 61, 29, 53, 21
    };

    // 16x16 blue-noise-like threshold tile (0..255) computed from interleaved gradient noise for temporal stability.
    private static final int[] BLUE_NOISE_16X16 = buildBlueNoiseTile();

    private Ditherer() {}

    /**
     * Allocates a reusable error-diffusion scratch row sized for a frame of {@code width} pixels.
     *
     * @param width frame width in pixels (at least {@code 1})
     * @return a zero-initialized {@code int[]} of length {@code (width + 2) * 3}
     */
    public static int[] allocateErrorRow(int width) {
        if (width < 1) {
            throw new IllegalArgumentException("width must be positive: " + width);
        }

        return new int[Math.multiplyExact(Math.addExact(width, 2), 3)];
    }

    /**
     * Quantises and dithers a row-major ARGB frame into palette indices without allocating (P3).
     *
     * @param argb source row-major ARGB pixels
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @param options rendering options supplying {@link DitherMode} and {@code alphaThreshold}
     * @param table precomputed Oklab palette lookup table
     * @param out destination row-major palette indices
     * @param scratchA reusable Floyd-Steinberg error row of length at least {@code (width + 2) * 3}
     * @param scratchB reusable Floyd-Steinberg error row of length at least {@code (width + 2) * 3}
     */
    public static void dither(
            int[] argb,
            int width,
            int height,
            RenderOptions options,
            OklabPaletteTable table,
            byte[] out,
            int[] scratchA,
            int[] scratchB) {
        Objects.requireNonNull(argb, "argb");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(scratchA, "scratchA");
        Objects.requireNonNull(scratchB, "scratchB");

        int alphaThreshold = options.alphaThreshold();

        switch (options.ditherMode()) {
            case NONE -> table.quantizeFrame(argb, width, height, alphaThreshold, out);
            case BAYER -> bayer(argb, width, height, alphaThreshold, table, out);
            case BLUE_NOISE -> blueNoise(argb, width, height, alphaThreshold, table, out);
            case FLOYD_STEINBERG -> floydSteinberg(argb, width, height, alphaThreshold, table, out, scratchA, scratchB);
        }
    }

    private static void bayer(
            int[] argb, int width, int height, int alphaThreshold, OklabPaletteTable table, byte[] out) {
        validateFrame(argb, width, height, out);

        for (int y = 0; y < height; y++) {
            int rowOffset = y * width;
            int matrixRow = (y & 7) << 3;

            for (int x = 0; x < width; x++) {
                int pixel = argb[rowOffset + x];
                if ((pixel >>> 24) < alphaThreshold) {
                    out[rowOffset + x] = OklabPaletteTable.TRANSPARENT;
                } else {
                    int delta = ((BAYER_8X8[matrixRow | (x & 7)] - 32) * ORDERED_SPREAD) >> 6;
                    int r = clampByte(((pixel >>> 16) & 0xFF) + delta);
                    int g = clampByte(((pixel >>> 8) & 0xFF) + delta);
                    int b = clampByte((pixel & 0xFF) + delta);
                    out[rowOffset + x] = table.lookupRgb(r, g, b);
                }
            }
        }
    }

    private static void blueNoise(
            int[] argb, int width, int height, int alphaThreshold, OklabPaletteTable table, byte[] out) {
        validateFrame(argb, width, height, out);

        for (int y = 0; y < height; y++) {
            int rowOffset = y * width;
            int matrixRow = (y & 15) << 4;

            for (int x = 0; x < width; x++) {
                int pixel = argb[rowOffset + x];
                if ((pixel >>> 24) < alphaThreshold) {
                    out[rowOffset + x] = OklabPaletteTable.TRANSPARENT;
                } else {
                    int delta = ((BLUE_NOISE_16X16[matrixRow | (x & 15)] - 128) * ORDERED_SPREAD) >> 8;
                    int r = clampByte(((pixel >>> 16) & 0xFF) + delta);
                    int g = clampByte(((pixel >>> 8) & 0xFF) + delta);
                    int b = clampByte((pixel & 0xFF) + delta);
                    out[rowOffset + x] = table.lookupRgb(r, g, b);
                }
            }
        }
    }

    private static void floydSteinberg(
            int[] argb,
            int width,
            int height,
            int alphaThreshold,
            OklabPaletteTable table,
            byte[] out,
            int[] errCurr,
            int[] errNext) {
        validateFrame(argb, width, height, out);
        int rowStride = Math.multiplyExact(Math.addExact(width, 2), 3);
        Objects.checkFromIndexSize(0, rowStride, errCurr.length);
        Objects.checkFromIndexSize(0, rowStride, errNext.length);

        int[] curr = errCurr;
        int[] next = errNext;
        Arrays.fill(curr, 0, rowStride, 0);

        for (int y = 0; y < height; y++) {
            Arrays.fill(next, 0, rowStride, 0);
            int rowOffset = y * width;

            for (int x = 0; x < width; x++) {
                int pixel = argb[rowOffset + x];
                if ((pixel >>> 24) < alphaThreshold) {
                    out[rowOffset + x] = OklabPaletteTable.TRANSPARENT;
                    continue;
                }

                int eBase = (x + 1) * 3;
                int r = clampByte(((pixel >>> 16) & 0xFF) + (curr[eBase] >> 4));
                int g = clampByte(((pixel >>> 8) & 0xFF) + (curr[eBase + 1] >> 4));
                int b = clampByte((pixel & 0xFF) + (curr[eBase + 2] >> 4));

                byte index = table.lookupRgb(r, g, b);
                out[rowOffset + x] = index;

                int qArgb = table.paletteArgb(index & 0xFF);
                int er = r - ((qArgb >>> 16) & 0xFF);
                int eg = g - ((qArgb >>> 8) & 0xFF);
                int eb = b - (qArgb & 0xFF);

                diffuseError(curr, next, eBase, er, eg, eb);
            }

            int[] swap = curr;
            curr = next;
            next = swap;
        }
    }

    private static void diffuseError(int[] curr, int[] next, int eBase, int er, int eg, int eb) {
        int right = eBase + 3;
        curr[right] += er * 7;
        curr[right + 1] += eg * 7;
        curr[right + 2] += eb * 7;

        int downLeft = eBase - 3;
        next[downLeft] += er * 3;
        next[downLeft + 1] += eg * 3;
        next[downLeft + 2] += eb * 3;

        next[eBase] += er * 5;
        next[eBase + 1] += eg * 5;
        next[eBase + 2] += eb * 5;

        next[right] += er;
        next[right + 1] += eg;
        next[right + 2] += eb;
    }

    private static void validateFrame(int[] argb, int width, int height, byte[] out) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("dither dimensions must be positive: " + width + "x" + height);
        }

        int pixelCount = Math.multiplyExact(width, height);
        Objects.checkFromIndexSize(0, pixelCount, argb.length);
        Objects.checkFromIndexSize(0, pixelCount, out.length);
    }

    private static int clampByte(int value) {
        if (value < 0) {
            return 0;
        }
        if (value > 255) {
            return 255;
        }

        return value;
    }

    private static int[] buildBlueNoiseTile() {
        int[] tile = new int[256];

        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                double n = (52.9829189 * ((0.06711056 * x + 0.00583715 * y) % 1.0)) % 1.0;
                tile[(y << 4) | x] = (int) Math.floor(n * 256.0);
            }
        }

        return tile;
    }
}
