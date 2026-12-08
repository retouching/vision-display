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

package party.maigo.visiondisplay.media.decode;

import java.util.Objects;

/**
 * Decoded row-major ARGB image produced by {@link ImageDecoder}.
 *
 * <p>The decoder populates {@code argb} and hands ownership to this object; callers read {@link #argb()} without
 * mutating it, and the instance is discarded once conversion to an indexed frame completes (P9).
 */
public final class DecodedImage {
    private final int width;
    private final int height;
    private final int[] argb;

    /**
     * Wraps a decoded row-major ARGB array without copying it.
     *
     * @param width image width in pixels (at least {@code 1})
     * @param height image height in pixels (at least {@code 1})
     * @param argb row-major ARGB pixels of exact length {@code width * height}
     */
    public DecodedImage(int width, int height, int[] argb) {
        Objects.requireNonNull(argb, "argb");
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("decoded image dimensions must be positive: " + width + "x" + height);
        }

        int expected = Math.multiplyExact(width, height);
        if (argb.length != expected) {
            throw new IllegalArgumentException(
                    "decoded pixel length mismatch: expected " + expected + ", found " + argb.length);
        }

        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    /**
     * Returns the width in pixels.
     *
     * @return the image width
     */
    public int width() {
        return width;
    }

    /**
     * Returns the height in pixels.
     *
     * @return the image height
     */
    public int height() {
        return height;
    }

    /**
     * Returns the row-major ARGB pixel buffer. Callers must not mutate the returned array.
     *
     * @return the ARGB pixels
     */
    public int[] argb() {
        return argb;
    }
}
