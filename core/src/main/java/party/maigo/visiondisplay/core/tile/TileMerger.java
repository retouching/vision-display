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

import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Zero-allocation kernel that merges a 64-bit dirty tile mask of one map into bounded non-overlapping rectangles.
 *
 * <p>Horizontal runs of dirty tiles are extended downward while identical runs exist below them, never covering a clean
 * tile. If exact decomposition would exceed {@link #MAX_RECTANGLES_PER_MAP}, the map falls back to the single bounding
 * rectangle of all dirty tiles (P12).
 */
public final class TileMerger {
    /** Maximum number of rectangles emitted for one map in a single frame (P12). */
    public static final int MAX_RECTANGLES_PER_MAP = 8;

    private static final int COORD_MASK = 0x7;
    private static final int SIZE_MASK = 0xF;
    private static final int Y_SHIFT = 3;
    private static final int WIDTH_SHIFT = 6;
    private static final int HEIGHT_SHIFT = 10;

    private TileMerger() {}

    /**
     * Merges the dirty tiles of one map into packed rectangles written into {@code out} starting at {@code outOffset}.
     *
     * @param mask the 64-bit dirty tile mask of the map
     * @param out the caller-allocated destination array (must have room for {@link #MAX_RECTANGLES_PER_MAP} entries)
     * @param outOffset the starting index in {@code out}
     * @return the number of rectangles written, in {@code [0, MAX_RECTANGLES_PER_MAP]}
     */
    public static int mergeMap(long mask, int[] out, int outOffset) {
        Objects.checkFromIndexSize(outOffset, MAX_RECTANGLES_PER_MAP, out.length);

        if (mask == 0L) {
            return 0;
        }
        if (mask == -1L) {
            out[outOffset] = pack(0, 0, Canvas.TILES_PER_ROW, Canvas.TILES_PER_ROW);
            return 1;
        }

        long remaining = mask;
        int count = 0;

        for (int ty = 0; ty < Canvas.TILES_PER_ROW && remaining != 0L; ty++) {
            int rowShift = ty * Canvas.TILES_PER_ROW;
            int rowBits = (int) ((remaining >>> rowShift) & 0xFFL);

            while (rowBits != 0) {
                int tx = Integer.numberOfTrailingZeros(rowBits);
                int shifted = rowBits >>> tx;
                int width = Integer.numberOfTrailingZeros(~shifted);
                int runBits = ((1 << width) - 1) << tx;

                int height = 1;

                while (ty + height < Canvas.TILES_PER_ROW) {
                    int nextRowBits = (int) ((remaining >>> ((ty + height) * Canvas.TILES_PER_ROW)) & 0xFFL);
                    if ((nextRowBits & runBits) != runBits) {
                        break;
                    }
                    height++;
                }

                for (int y = ty; y < ty + height; y++) {
                    remaining &= ~(((long) runBits) << (y * Canvas.TILES_PER_ROW));
                }

                rowBits &= ~runBits;

                if (count == MAX_RECTANGLES_PER_MAP) {
                    out[outOffset] = boundingBox(mask);
                    return 1;
                }

                out[outOffset + count++] = pack(tx, ty, width, height);
            }
        }

        return count;
    }

    /**
     * Extracts the starting tile column from a packed rectangle.
     *
     * @param packed the packed rectangle
     * @return the tile column, in {@code [0, 8)}
     */
    public static int rectX(int packed) {
        return packed & COORD_MASK;
    }

    /**
     * Extracts the starting tile row from a packed rectangle.
     *
     * @param packed the packed rectangle
     * @return the tile row, in {@code [0, 8)}
     */
    public static int rectY(int packed) {
        return (packed >>> Y_SHIFT) & COORD_MASK;
    }

    /**
     * Extracts the width, in tiles, from a packed rectangle.
     *
     * @param packed the packed rectangle
     * @return the width in tiles, in {@code [1, 8]}
     */
    public static int rectWidth(int packed) {
        return (packed >>> WIDTH_SHIFT) & SIZE_MASK;
    }

    /**
     * Extracts the height, in tiles, from a packed rectangle.
     *
     * @param packed the packed rectangle
     * @return the height in tiles, in {@code [1, 8]}
     */
    public static int rectHeight(int packed) {
        return (packed >>> HEIGHT_SHIFT) & SIZE_MASK;
    }

    private static int boundingBox(long mask) {
        int minY = Long.numberOfTrailingZeros(mask) >>> 3;
        int maxY = (63 - Long.numberOfLeadingZeros(mask)) >>> 3;
        int combinedRow = 0;

        for (int y = minY; y <= maxY; y++) {
            combinedRow |= (int) ((mask >>> (y * Canvas.TILES_PER_ROW)) & 0xFFL);
        }

        int minX = Integer.numberOfTrailingZeros(combinedRow);
        int maxX = 31 - Integer.numberOfLeadingZeros(combinedRow);

        return pack(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private static int pack(int tileX, int tileY, int widthTiles, int heightTiles) {
        return (tileX & COORD_MASK)
                | ((tileY & COORD_MASK) << Y_SHIFT)
                | ((widthTiles & SIZE_MASK) << WIDTH_SHIFT)
                | ((heightTiles & SIZE_MASK) << HEIGHT_SHIFT);
    }
}
