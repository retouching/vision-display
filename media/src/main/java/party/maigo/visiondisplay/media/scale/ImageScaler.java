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

package party.maigo.visiondisplay.media.scale;

import java.util.Arrays;
import java.util.Objects;
import party.maigo.visiondisplay.api.source.FitMode;

/**
 * Allocation-free ARGB image scaling kernels (P3).
 *
 * <p>Uses area averaging when downscaling, bilinear interpolation when upscaling, and direct row copy when source and
 * destination region dimensions match.
 */
public final class ImageScaler {
    private ImageScaler() {}

    /**
     * Scales a row-major ARGB source buffer into a row-major ARGB destination buffer according to {@code fitMode}
     * without allocating.
     *
     * @param src source row-major ARGB pixels
     * @param srcWidth source width in pixels (at least {@code 1})
     * @param srcHeight source height in pixels (at least {@code 1})
     * @param dst destination row-major ARGB pixels
     * @param dstWidth destination width in pixels (at least {@code 1})
     * @param dstHeight destination height in pixels (at least {@code 1})
     * @param fitMode how the source is fitted into the destination
     */
    public static void scale(
            int[] src, int srcWidth, int srcHeight, int[] dst, int dstWidth, int dstHeight, FitMode fitMode) {
        Objects.requireNonNull(src, "src");
        Objects.requireNonNull(dst, "dst");
        Objects.requireNonNull(fitMode, "fitMode");
        validateDimensions(src, srcWidth, srcHeight, dst, dstWidth, dstHeight);

        switch (fitMode) {
            case STRETCH ->
                scaleRegion(src, srcWidth, 0, 0, srcWidth, srcHeight, dst, dstWidth, 0, 0, dstWidth, dstHeight);
            case FIT -> scaleFit(src, srcWidth, srcHeight, dst, dstWidth, dstHeight);
            case FILL -> scaleFill(src, srcWidth, srcHeight, dst, dstWidth, dstHeight);
        }
    }

    private static void validateDimensions(
            int[] src, int srcWidth, int srcHeight, int[] dst, int dstWidth, int dstHeight) {
        if (srcWidth < 1 || srcHeight < 1 || dstWidth < 1 || dstHeight < 1) {
            throw new IllegalArgumentException("scale dimensions must be positive: " + srcWidth + "x" + srcHeight
                    + " -> " + dstWidth + "x" + dstHeight);
        }

        Objects.checkFromIndexSize(0, Math.multiplyExact(srcWidth, srcHeight), src.length);
        Objects.checkFromIndexSize(0, Math.multiplyExact(dstWidth, dstHeight), dst.length);
    }

    private static void scaleFit(int[] src, int srcWidth, int srcHeight, int[] dst, int dstWidth, int dstHeight) {
        Arrays.fill(dst, 0, dstWidth * dstHeight, 0);

        int scaledWidth;
        int scaledHeight;

        if ((long) srcWidth * dstHeight >= (long) dstWidth * srcHeight) {
            scaledWidth = dstWidth;
            scaledHeight = clampDimension((int) Math.round((double) srcHeight * dstWidth / srcWidth), dstHeight);
        } else {
            scaledHeight = dstHeight;
            scaledWidth = clampDimension((int) Math.round((double) srcWidth * dstHeight / srcHeight), dstWidth);
        }

        int offsetX = (dstWidth - scaledWidth) / 2;
        int offsetY = (dstHeight - scaledHeight) / 2;

        scaleRegion(
                src, srcWidth, 0, 0, srcWidth, srcHeight, dst, dstWidth, offsetX, offsetY, scaledWidth, scaledHeight);
    }

    private static void scaleFill(int[] src, int srcWidth, int srcHeight, int[] dst, int dstWidth, int dstHeight) {
        int cropX;
        int cropY;
        int cropWidth;
        int cropHeight;

        if ((long) srcWidth * dstHeight >= (long) dstWidth * srcHeight) {
            cropHeight = srcHeight;
            cropWidth = clampDimension((int) Math.round((double) srcHeight * dstWidth / dstHeight), srcWidth);
            cropX = (srcWidth - cropWidth) / 2;
            cropY = 0;
        } else {
            cropWidth = srcWidth;
            cropHeight = clampDimension((int) Math.round((double) srcWidth * dstHeight / dstWidth), srcHeight);
            cropX = 0;
            cropY = (srcHeight - cropHeight) / 2;
        }

        scaleRegion(src, srcWidth, cropX, cropY, cropWidth, cropHeight, dst, dstWidth, 0, 0, dstWidth, dstHeight);
    }

    private static void scaleRegion(
            int[] src,
            int srcStride,
            int srcX,
            int srcY,
            int srcW,
            int srcH,
            int[] dst,
            int dstStride,
            int dstX,
            int dstY,
            int dstW,
            int dstH) {
        if (srcW == dstW && srcH == dstH) {
            copyExact(src, srcStride, srcX, srcY, dst, dstStride, dstX, dstY, dstW, dstH);
            return;
        }

        if (srcW >= dstW && srcH >= dstH) {
            areaAverage(src, srcStride, srcX, srcY, srcW, srcH, dst, dstStride, dstX, dstY, dstW, dstH);
            return;
        }

        bilinear(src, srcStride, srcX, srcY, srcW, srcH, dst, dstStride, dstX, dstY, dstW, dstH);
    }

    private static void copyExact(
            int[] src,
            int srcStride,
            int srcX,
            int srcY,
            int[] dst,
            int dstStride,
            int dstX,
            int dstY,
            int width,
            int height) {
        for (int y = 0; y < height; y++) {
            int srcRow = (srcY + y) * srcStride + srcX;
            int dstRow = (dstY + y) * dstStride + dstX;
            System.arraycopy(src, srcRow, dst, dstRow, width);
        }
    }

    private static void areaAverage(
            int[] src,
            int srcStride,
            int srcX,
            int srcY,
            int srcW,
            int srcH,
            int[] dst,
            int dstStride,
            int dstX,
            int dstY,
            int dstW,
            int dstH) {
        for (int dy = 0; dy < dstH; dy++) {
            int sy0 = srcY + (int) (((long) dy * srcH) / dstH);
            int sy1 = Math.max(sy0 + 1, srcY + (int) (((long) (dy + 1) * srcH) / dstH));
            int dstRow = (dstY + dy) * dstStride + dstX;

            for (int dx = 0; dx < dstW; dx++) {
                int sx0 = srcX + (int) (((long) dx * srcW) / dstW);
                int sx1 = Math.max(sx0 + 1, srcX + (int) (((long) (dx + 1) * srcW) / dstW));
                dst[dstRow + dx] = averageBox(src, srcStride, sx0, sy0, sx1, sy1);
            }
        }
    }

    private static int averageBox(int[] src, int srcStride, int sx0, int sy0, int sx1, int sy1) {
        long sumA = 0;
        long sumR = 0;
        long sumG = 0;
        long sumB = 0;
        int count = 0;

        for (int sy = sy0; sy < sy1; sy++) {
            int rowBase = sy * srcStride;
            for (int sx = sx0; sx < sx1; sx++) {
                int pixel = src[rowBase + sx];
                sumA += (pixel >>> 24) & 0xFF;
                sumR += (pixel >>> 16) & 0xFF;
                sumG += (pixel >>> 8) & 0xFF;
                sumB += pixel & 0xFF;
                count++;
            }
        }

        int half = count >>> 1;
        int a = (int) ((sumA + half) / count);
        int r = (int) ((sumR + half) / count);
        int g = (int) ((sumG + half) / count);
        int b = (int) ((sumB + half) / count);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void bilinear(
            int[] src,
            int srcStride,
            int srcX,
            int srcY,
            int srcW,
            int srcH,
            int[] dst,
            int dstStride,
            int dstX,
            int dstY,
            int dstW,
            int dstH) {
        float scaleX = (float) srcW / dstW;
        float scaleY = (float) srcH / dstH;
        int maxSrcX = srcX + srcW - 1;
        int maxSrcY = srcY + srcH - 1;

        for (int dy = 0; dy < dstH; dy++) {
            float fy = (dy + 0.5f) * scaleY - 0.5f;
            int y0 = clampIndex(srcY + (int) Math.floor(fy), srcY, maxSrcY);
            int y1 = Math.min(y0 + 1, maxSrcY);
            float wy = clampWeight(fy - (y0 - srcY));
            int row0 = y0 * srcStride;
            int row1 = y1 * srcStride;
            int dstRow = (dstY + dy) * dstStride + dstX;

            for (int dx = 0; dx < dstW; dx++) {
                float fx = (dx + 0.5f) * scaleX - 0.5f;
                int x0 = clampIndex(srcX + (int) Math.floor(fx), srcX, maxSrcX);
                int x1 = Math.min(x0 + 1, maxSrcX);
                float wx = clampWeight(fx - (x0 - srcX));

                dst[dstRow + dx] =
                        sampleBilinear(src[row0 + x0], src[row0 + x1], src[row1 + x0], src[row1 + x1], wx, wy);
            }
        }
    }

    private static int sampleBilinear(int p00, int p10, int p01, int p11, float wx, float wy) {
        float invWx = 1.0f - wx;
        float invWy = 1.0f - wy;
        float w00 = invWx * invWy;
        float w10 = wx * invWy;
        float w01 = invWx * wy;
        float w11 = wx * wy;

        int a = blendChannel(p00 >>> 24, p10 >>> 24, p01 >>> 24, p11 >>> 24, w00, w10, w01, w11);
        int r = blendChannel(
                (p00 >>> 16) & 0xFF, (p10 >>> 16) & 0xFF, (p01 >>> 16) & 0xFF, (p11 >>> 16) & 0xFF, w00, w10, w01, w11);
        int g = blendChannel(
                (p00 >>> 8) & 0xFF, (p10 >>> 8) & 0xFF, (p01 >>> 8) & 0xFF, (p11 >>> 8) & 0xFF, w00, w10, w01, w11);
        int b = blendChannel(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, w00, w10, w01, w11);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int blendChannel(int c00, int c10, int c01, int c11, float w00, float w10, float w01, float w11) {
        int value = Math.round(c00 * w00 + c10 * w10 + c01 * w01 + c11 * w11);

        return Math.max(0, Math.min(255, value));
    }

    private static int clampDimension(int value, int max) {
        return Math.max(1, Math.min(max, value));
    }

    private static int clampIndex(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clampWeight(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }
}
