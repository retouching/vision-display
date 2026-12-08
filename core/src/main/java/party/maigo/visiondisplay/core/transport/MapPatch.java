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

package party.maigo.visiondisplay.core.transport;

import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * A rectangular region of palette indices to write onto a single Minecraft map.
 *
 * <p>{@link PatchBuilder} (or the caller constructing this patch) allocates and fills the {@code indices} array before
 * constructing this object, then hands ownership to this patch. Nothing mutates {@code indices} after construction; it
 * may be read by {@code Transport.prepare} and {@code Transport.send} for the duration of the group's turn and is never
 * modified by callers.
 */
public final class MapPatch {
    private final int mapId;
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final byte[] indices;

    /**
     * Wraps a pre-filled row-major array of palette indices without copying it.
     *
     * @param mapId the virtual map id
     * @param x the starting pixel X coordinate inside the map, in {@code [0, 128)}
     * @param y the starting pixel Y coordinate inside the map, in {@code [0, 128)}
     * @param width the patch width in pixels, in {@code [1, 128 - x]}
     * @param height the patch height in pixels, in {@code [1, 128 - y]}
     * @param indices the row-major palette indices of exact length {@code width * height}; ownership passes to this
     *     patch
     * @throws IllegalArgumentException if the rectangle is out of bounds or {@code indices.length != width * height}
     */
    public MapPatch(int mapId, int x, int y, int width, int height, byte[] indices) {
        Objects.requireNonNull(indices, "indices");

        if (x < 0
                || y < 0
                || width < 1
                || height < 1
                || x >= Canvas.MAP_SIZE
                || y >= Canvas.MAP_SIZE
                || width > Canvas.MAP_SIZE - x
                || height > Canvas.MAP_SIZE - y) {
            throw new IllegalArgumentException(
                    "map patch rectangle out of bounds: (" + x + "," + y + ") " + width + "x" + height);
        }

        int expectedLength = Math.multiplyExact(width, height);
        if (indices.length != expectedLength) {
            throw new IllegalArgumentException(
                    "map patch indices length mismatch: expected " + expectedLength + ", found " + indices.length);
        }

        this.mapId = mapId;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.indices = indices;
    }

    /**
     * Returns the virtual map id.
     *
     * @return the map id
     */
    public int mapId() {
        return mapId;
    }

    /**
     * Returns the starting pixel X coordinate inside the map.
     *
     * @return the X coordinate, in {@code [0, 128)}
     */
    public int x() {
        return x;
    }

    /**
     * Returns the starting pixel Y coordinate inside the map.
     *
     * @return the Y coordinate, in {@code [0, 128)}
     */
    public int y() {
        return y;
    }

    /**
     * Returns the width of this patch, in pixels.
     *
     * @return the width
     */
    public int width() {
        return width;
    }

    /**
     * Returns the height of this patch, in pixels.
     *
     * @return the height
     */
    public int height() {
        return height;
    }

    /**
     * Returns the row-major palette indices. Callers read this array and never mutate it.
     *
     * @return the palette indices array of length {@code width() * height()}
     */
    public byte[] indices() {
        return indices;
    }
}
