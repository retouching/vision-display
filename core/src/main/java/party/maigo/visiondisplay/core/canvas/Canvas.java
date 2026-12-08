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

package party.maigo.visiondisplay.core.canvas;

import java.util.Arrays;
import java.util.Objects;

/**
 * Current indexed frame of one content group, stored in tile order.
 *
 * <p>Layout: {@code map = row * columns + column}, {@code tile = map * 64 + ty * 8 + tx}, and tile {@code n} occupies
 * the {@code 256} bytes starting at {@code n * 256} in row-major order ({@code py * 16 + px}).
 *
 * <p>Confined to the broadcast thread of its content group; not thread-safe.
 */
public final class Canvas {
    /** Width and height of one Minecraft map, in pixels. */
    public static final int MAP_SIZE = 128;

    /** Byte size of one Minecraft map ({@code 128 * 128}). */
    public static final int MAP_BYTES = MAP_SIZE * MAP_SIZE;

    /** Width and height of one tile, in pixels. */
    public static final int TILE_SIZE = 16;

    /** Byte size of one tile ({@code 16 * 16}). */
    public static final int TILE_BYTES = TILE_SIZE * TILE_SIZE;

    /** Number of tiles along each edge of a map ({@code 128 / 16}). */
    public static final int TILES_PER_ROW = MAP_SIZE / TILE_SIZE;

    /** Total number of tiles in one map ({@code 8 * 8}). */
    public static final int TILES_PER_MAP = TILES_PER_ROW * TILES_PER_ROW;

    private final int columns;
    private final int rows;
    private final int mapCount;
    private final byte[] pixels;

    /**
     * Allocates a zero-initialized canvas for a screen of {@code columns x rows} maps.
     *
     * @param columns width of the screen, in maps (at least {@code 1})
     * @param rows height of the screen, in maps (at least {@code 1})
     * @throws IllegalArgumentException if dimensions are non-positive or the byte size overflows {@code int}
     */
    public Canvas(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("canvas dimensions must be at least 1x1: " + columns + "x" + rows);
        }

        int totalMaps;
        int totalBytes;
        try {
            totalMaps = Math.multiplyExact(columns, rows);
            totalBytes = Math.multiplyExact(totalMaps, MAP_BYTES);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("canvas byte size overflows int for " + columns + "x" + rows, overflow);
        }

        this.columns = columns;
        this.rows = rows;
        this.mapCount = totalMaps;
        this.pixels = new byte[totalBytes];
    }

    /**
     * Returns the width of this canvas, in maps.
     *
     * @return the column count
     */
    public int columns() {
        return columns;
    }

    /**
     * Returns the height of this canvas, in maps.
     *
     * @return the row count
     */
    public int rows() {
        return rows;
    }

    /**
     * Returns the total number of maps ({@code columns * rows}).
     *
     * @return the map count
     */
    public int mapCount() {
        return mapCount;
    }

    /**
     * Returns the total byte length of the backing pixel array.
     *
     * @return {@code mapCount * 16384}
     */
    public int byteLength() {
        return pixels.length;
    }

    /**
     * Returns the backing tile-ordered pixel array.
     *
     * <p>Confined to the broadcast thread of the owning content group; callers must not retain or publish references
     * across turns.
     *
     * @return the tile-ordered pixel buffer
     */
    public byte[] pixels() {
        return pixels;
    }

    /**
     * Fills the entire canvas with a single palette index.
     *
     * @param index the palette index
     */
    public void clear(byte index) {
        Arrays.fill(pixels, index);
    }

    /**
     * Copies one 16x16 tile into this canvas at {@code (map, tile)}.
     *
     * @param map the linear map index
     * @param tile the tile index within the map, in {@code [0, 64)}
     * @param source the source array containing the tile bytes
     * @param sourceOffset the starting offset in {@code source}
     */
    public void applyTile(int map, int tile, byte[] source, int sourceOffset) {
        Objects.checkIndex(map, mapCount);
        Objects.checkIndex(tile, TILES_PER_MAP);
        Objects.checkFromIndexSize(sourceOffset, TILE_BYTES, source.length);

        int destOffset = map * MAP_BYTES + tile * TILE_BYTES;
        System.arraycopy(source, sourceOffset, pixels, destOffset, TILE_BYTES);
    }

    /**
     * Extracts a tile-aligned rectangle from one map into a row-major pixel buffer without allocating.
     *
     * @param map the linear map index
     * @param tileX the starting tile column, in {@code [0, 8)}
     * @param tileY the starting tile row, in {@code [0, 8)}
     * @param widthTiles the rectangle width, in tiles
     * @param heightTiles the rectangle height, in tiles
     * @param dest the destination row-major pixel buffer
     * @param destOffset the starting offset in {@code dest}
     */
    public void copyRect(int map, int tileX, int tileY, int widthTiles, int heightTiles, byte[] dest, int destOffset) {
        Objects.checkIndex(map, mapCount);
        if (tileX < 0
                || tileY < 0
                || widthTiles < 1
                || heightTiles < 1
                || tileX >= TILES_PER_ROW
                || tileY >= TILES_PER_ROW
                || widthTiles > TILES_PER_ROW - tileX
                || heightTiles > TILES_PER_ROW - tileY) {
            throw new IllegalArgumentException(
                    "tile rectangle out of bounds: (" + tileX + "," + tileY + ") " + widthTiles + "x" + heightTiles);
        }

        int widthPx = widthTiles * TILE_SIZE;
        int heightPx = heightTiles * TILE_SIZE;
        Objects.checkFromIndexSize(destOffset, widthPx * heightPx, dest.length);

        int mapBase = map * MAP_BYTES;

        for (int ty = 0; ty < heightTiles; ty++) {
            int rowBaseTile = (tileY + ty) * TILES_PER_ROW + tileX;
            int destTileRowBase = destOffset + ty * TILE_SIZE * widthPx;

            for (int tx = 0; tx < widthTiles; tx++) {
                int srcTileOffset = mapBase + (rowBaseTile + tx) * TILE_BYTES;
                int destColOffset = destTileRowBase + tx * TILE_SIZE;

                for (int py = 0; py < TILE_SIZE; py++) {
                    System.arraycopy(
                            pixels, srcTileOffset + py * TILE_SIZE, dest, destColOffset + py * widthPx, TILE_SIZE);
                }
            }
        }
    }

    /**
     * Converts a row-major screen buffer ({@code columns * 128} by {@code rows * 128}) into tile order without
     * allocating.
     *
     * @param screenRows the row-major screen pixel buffer
     * @param columns the screen width, in maps
     * @param rows the screen height, in maps
     * @param tileOrderOut the destination tile-ordered buffer
     */
    public static void fromScreenRows(byte[] screenRows, int columns, int rows, byte[] tileOrderOut) {
        validateConversionBuffers(screenRows, columns, rows, tileOrderOut);
        int screenWidth = columns * MAP_SIZE;

        for (int mapRow = 0; mapRow < rows; mapRow++) {
            int mapBaseY = mapRow * MAP_SIZE;

            for (int mapCol = 0; mapCol < columns; mapCol++) {
                int mapIndex = mapRow * columns + mapCol;
                int mapBaseX = mapCol * MAP_SIZE;
                int mapOffset = mapIndex * MAP_BYTES;

                for (int ty = 0; ty < TILES_PER_ROW; ty++) {
                    int tileBaseY = mapBaseY + ty * TILE_SIZE;

                    for (int tx = 0; tx < TILES_PER_ROW; tx++) {
                        int tileBaseX = mapBaseX + tx * TILE_SIZE;
                        int tileOffset = mapOffset + (ty * TILES_PER_ROW + tx) * TILE_BYTES;

                        for (int py = 0; py < TILE_SIZE; py++) {
                            int srcOffset = (tileBaseY + py) * screenWidth + tileBaseX;
                            System.arraycopy(
                                    screenRows, srcOffset, tileOrderOut, tileOffset + py * TILE_SIZE, TILE_SIZE);
                        }
                    }
                }
            }
        }
    }

    /**
     * Converts a tile-ordered buffer into a row-major screen buffer ({@code columns * 128} by {@code rows * 128})
     * without allocating.
     *
     * @param tileOrder the tile-ordered pixel buffer
     * @param columns the screen width, in maps
     * @param rows the screen height, in maps
     * @param screenRowsOut the destination row-major screen buffer
     */
    public static void toScreenRows(byte[] tileOrder, int columns, int rows, byte[] screenRowsOut) {
        validateConversionBuffers(tileOrder, columns, rows, screenRowsOut);
        int screenWidth = columns * MAP_SIZE;

        for (int mapRow = 0; mapRow < rows; mapRow++) {
            int mapBaseY = mapRow * MAP_SIZE;

            for (int mapCol = 0; mapCol < columns; mapCol++) {
                int mapIndex = mapRow * columns + mapCol;
                int mapBaseX = mapCol * MAP_SIZE;
                int mapOffset = mapIndex * MAP_BYTES;

                for (int ty = 0; ty < TILES_PER_ROW; ty++) {
                    int tileBaseY = mapBaseY + ty * TILE_SIZE;

                    for (int tx = 0; tx < TILES_PER_ROW; tx++) {
                        int tileBaseX = mapBaseX + tx * TILE_SIZE;
                        int tileOffset = mapOffset + (ty * TILES_PER_ROW + tx) * TILE_BYTES;

                        for (int py = 0; py < TILE_SIZE; py++) {
                            int destOffset = (tileBaseY + py) * screenWidth + tileBaseX;
                            System.arraycopy(
                                    tileOrder, tileOffset + py * TILE_SIZE, screenRowsOut, destOffset, TILE_SIZE);
                        }
                    }
                }
            }
        }
    }

    private static void validateConversionBuffers(byte[] src, int columns, int rows, byte[] dest) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("dimensions must be at least 1x1: " + columns + "x" + rows);
        }

        int totalBytes = Math.multiplyExact(Math.multiplyExact(columns, rows), MAP_BYTES);
        Objects.checkFromIndexSize(0, totalBytes, src.length);
        Objects.checkFromIndexSize(0, totalBytes, dest.length);
    }
}
