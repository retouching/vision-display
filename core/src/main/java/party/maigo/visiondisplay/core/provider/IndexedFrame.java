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

package party.maigo.visiondisplay.core.provider;

import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * A complete indexed frame stored in tile order, ready to be compared against a {@link Canvas}.
 *
 * <p>The provider that constructs this frame populates {@code pixels} before handing ownership to this object; nothing
 * mutates {@code pixels} afterwards.
 */
public final class IndexedFrame {
    private final int columns;
    private final int rows;
    private final byte[] pixels;

    /**
     * Wraps a tile-ordered pixel array without copying it.
     *
     * @param columns the width in maps (at least {@code 1})
     * @param rows the height in maps (at least {@code 1})
     * @param pixels the tile-ordered palette indices of exact length {@code columns * rows * Canvas.MAP_BYTES};
     *     ownership passes to this frame
     * @throws IllegalArgumentException if dimensions are non-positive or {@code pixels.length} does not match
     */
    public IndexedFrame(int columns, int rows, byte[] pixels) {
        Objects.requireNonNull(pixels, "pixels");
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("frame dimensions must be at least 1x1: " + columns + "x" + rows);
        }

        int expectedLength = Math.multiplyExact(Math.multiplyExact(columns, rows), Canvas.MAP_BYTES);
        if (pixels.length != expectedLength) {
            throw new IllegalArgumentException(
                    "frame pixel length mismatch: expected " + expectedLength + ", found " + pixels.length);
        }

        this.columns = columns;
        this.rows = rows;
        this.pixels = pixels;
    }

    /**
     * Returns the width in maps.
     *
     * @return the column count
     */
    public int columns() {
        return columns;
    }

    /**
     * Returns the height in maps.
     *
     * @return the row count
     */
    public int rows() {
        return rows;
    }

    /**
     * Returns the width in pixels ({@code columns() * 128}).
     *
     * @return the pixel width
     */
    public int width() {
        return columns * Canvas.MAP_SIZE;
    }

    /**
     * Returns the height in pixels ({@code rows() * 128}).
     *
     * @return the pixel height
     */
    public int height() {
        return rows * Canvas.MAP_SIZE;
    }

    /**
     * Returns the tile-ordered palette indices. Callers read this array and never mutate it.
     *
     * @return the tile-ordered pixel buffer
     */
    public byte[] pixels() {
        return pixels;
    }
}
