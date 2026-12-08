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

package party.maigo.visiondisplay.core.tile;

import java.util.Arrays;
import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Per-screen dirty tile set backed by a {@code long[]} of length {@code columns * rows}, where bit {@code ty * 8 + tx}
 * of {@code masks[map]} marks tile {@code (tx, ty)} of map {@code map}.
 *
 * <p>Confined to the broadcast thread of its content group; not thread-safe.
 */
public final class DirtySet {
    private final long[] masks;

    /**
     * Creates an empty dirty set for {@code mapCount} maps.
     *
     * @param mapCount the number of maps in the screen (at least {@code 1})
     * @throws IllegalArgumentException if {@code mapCount < 1}
     */
    public DirtySet(int mapCount) {
        if (mapCount < 1) {
            throw new IllegalArgumentException("mapCount must be positive: " + mapCount);
        }

        this.masks = new long[mapCount];
    }

    private DirtySet(long[] masks) {
        this.masks = masks;
    }

    /**
     * Returns the number of maps tracked by this set.
     *
     * @return the map count
     */
    public int mapCount() {
        return masks.length;
    }

    /**
     * Returns the 64-bit dirty tile mask of {@code map}.
     *
     * @param map the linear map index
     * @return the 64-bit dirty mask
     */
    public long mask(int map) {
        return masks[map];
    }

    /**
     * Returns the backing per-map mask array.
     *
     * <p>Confined to the broadcast thread of the owning content group; callers must not retain or publish references
     * across turns.
     *
     * @return the backing {@code long[]} of length {@code mapCount()}
     */
    public long[] masks() {
        return masks;
    }

    /**
     * Returns whether no tile is marked dirty in any map.
     *
     * @return {@code true} if all masks are zero
     */
    public boolean isEmpty() {
        for (long mask : masks) {
            if (mask != 0L) {
                return false;
            }
        }

        return true;
    }

    /**
     * Returns the total number of dirty tiles across all maps.
     *
     * @return the dirty tile count
     */
    public int dirtyTileCount() {
        int total = 0;

        for (long mask : masks) {
            total += Long.bitCount(mask);
        }

        return total;
    }

    /** Marks every tile of every map dirty. */
    public void markAll() {
        Arrays.fill(masks, -1L);
    }

    /** Clears all dirty tiles across all maps. */
    public void clear() {
        Arrays.fill(masks, 0L);
    }

    /**
     * Clears all dirty tiles of one map.
     *
     * @param map the linear map index
     */
    public void clearMap(int map) {
        masks[map] = 0L;
    }

    /**
     * Marks a single tile dirty.
     *
     * @param map the linear map index
     * @param tileX the tile column, in {@code [0, 8)}
     * @param tileY the tile row, in {@code [0, 8)}
     */
    public void markTile(int map, int tileX, int tileY) {
        Objects.checkIndex(map, masks.length);
        if (tileX < 0 || tileX >= Canvas.TILES_PER_ROW || tileY < 0 || tileY >= Canvas.TILES_PER_ROW) {
            throw new IllegalArgumentException("tile coordinates out of bounds: (" + tileX + ", " + tileY + ")");
        }

        masks[map] |= 1L << (tileY * Canvas.TILES_PER_ROW + tileX);
    }

    /**
     * Marks all tiles inside a tile rectangle dirty.
     *
     * @param map the linear map index
     * @param tileX the starting tile column, in {@code [0, 8)}
     * @param tileY the starting tile row, in {@code [0, 8)}
     * @param widthTiles the width, in tiles
     * @param heightTiles the height, in tiles
     */
    public void markRect(int map, int tileX, int tileY, int widthTiles, int heightTiles) {
        Objects.checkIndex(map, masks.length);
        masks[map] |= rectangleMask(tileX, tileY, widthTiles, heightTiles);
    }

    /**
     * Clears all tiles inside a tile rectangle.
     *
     * @param map the linear map index
     * @param tileX the starting tile column, in {@code [0, 8)}
     * @param tileY the starting tile row, in {@code [0, 8)}
     * @param widthTiles the width, in tiles
     * @param heightTiles the height, in tiles
     */
    public void clearRect(int map, int tileX, int tileY, int widthTiles, int heightTiles) {
        Objects.checkIndex(map, masks.length);
        masks[map] &= ~rectangleMask(tileX, tileY, widthTiles, heightTiles);
    }

    /**
     * ORs the masks of {@code other} into this dirty set.
     *
     * @param other the source dirty set (must have the same map count)
     */
    public void orWith(DirtySet other) {
        Objects.requireNonNull(other, "other");
        orWith(other.masks);
    }

    /**
     * ORs an array of per-map masks into this dirty set.
     *
     * @param otherMasks the source masks (must have length {@code mapCount()})
     */
    public void orWith(long[] otherMasks) {
        Objects.requireNonNull(otherMasks, "otherMasks");
        if (otherMasks.length != masks.length) {
            throw new IllegalArgumentException(
                    "mask length mismatch: expected " + masks.length + ", found " + otherMasks.length);
        }

        for (int i = 0; i < masks.length; i++) {
            masks[i] |= otherMasks[i];
        }
    }

    /**
     * Overwrites this dirty set with the masks of {@code other}.
     *
     * @param other the source dirty set (must have the same map count)
     */
    public void copyFrom(DirtySet other) {
        Objects.requireNonNull(other, "other");
        if (other.masks.length != masks.length) {
            throw new IllegalArgumentException(
                    "mask length mismatch: expected " + masks.length + ", found " + other.masks.length);
        }

        System.arraycopy(other.masks, 0, masks, 0, masks.length);
    }

    /**
     * Returns an independent copy of this dirty set.
     *
     * @return a new dirty set with the same masks
     */
    public DirtySet copy() {
        return new DirtySet(Arrays.copyOf(masks, masks.length));
    }

    private static long rectangleMask(int tileX, int tileY, int widthTiles, int heightTiles) {
        if (tileX < 0
                || tileY < 0
                || widthTiles < 1
                || heightTiles < 1
                || tileX >= Canvas.TILES_PER_ROW
                || tileY >= Canvas.TILES_PER_ROW
                || widthTiles > Canvas.TILES_PER_ROW - tileX
                || heightTiles > Canvas.TILES_PER_ROW - tileY) {
            throw new IllegalArgumentException(
                    "tile rectangle out of bounds: (" + tileX + "," + tileY + ") " + widthTiles + "x" + heightTiles);
        }

        long rowBits = ((1L << widthTiles) - 1L) << tileX;
        long mask = 0L;

        for (int y = tileY; y < tileY + heightTiles; y++) {
            mask |= rowBits << (y * Canvas.TILES_PER_ROW);
        }

        return mask;
    }
}
