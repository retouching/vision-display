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

/** Zero-allocation kernels that compare tile-ordered frames against a canvas and copy changed tiles. */
public final class TileDiff {
    private TileDiff() {}

    /**
     * Compares one map of {@code frame} against {@code canvas} at {@code mapOffset}, copies each differing 16x16 tile
     * into {@code canvas}, and returns the 64-bit mask of changed tiles.
     *
     * @param canvas the tile-ordered canvas buffer to update in place
     * @param frame the incoming tile-ordered frame buffer
     * @param mapOffset the starting byte offset of the map in both buffers
     * @return the 64-bit dirty mask (bit {@code ty * 8 + tx})
     */
    public static long changedTiles(byte[] canvas, byte[] frame, int mapOffset) {
        Objects.checkFromIndexSize(mapOffset, Canvas.MAP_BYTES, canvas.length);
        Objects.checkFromIndexSize(mapOffset, Canvas.MAP_BYTES, frame.length);

        long changed = 0L;

        for (int tile = 0; tile < Canvas.TILES_PER_MAP; tile++) {
            int from = mapOffset + tile * Canvas.TILE_BYTES;
            int to = from + Canvas.TILE_BYTES;

            if (Arrays.mismatch(canvas, from, to, frame, from, to) >= 0) {
                System.arraycopy(frame, from, canvas, from, Canvas.TILE_BYTES);
                changed |= 1L << tile;
            }
        }

        return changed;
    }

    /**
     * Compares every map of {@code frame} against {@code canvas}, copies changed tiles into {@code canvas}, ORs each
     * map's changed mask into {@code dirtyOut}, and returns the total number of changed tiles.
     *
     * @param canvas the tile-ordered canvas buffer to update in place
     * @param frame the incoming tile-ordered frame buffer
     * @param dirtyOut the per-map dirty mask array, of length {@code canvas.length / Canvas.MAP_BYTES}
     * @return the number of tiles that differed across the entire screen
     */
    public static int diffScreen(byte[] canvas, byte[] frame, long[] dirtyOut) {
        int maps = dirtyOut.length;
        int totalBytes = Math.multiplyExact(maps, Canvas.MAP_BYTES);
        Objects.checkFromIndexSize(0, totalBytes, canvas.length);
        Objects.checkFromIndexSize(0, totalBytes, frame.length);

        int changedCount = 0;

        for (int map = 0; map < maps; map++) {
            long changed = changedTiles(canvas, frame, map * Canvas.MAP_BYTES);
            if (changed != 0L) {
                dirtyOut[map] |= changed;
                changedCount += Long.bitCount(changed);
            }
        }

        return changedCount;
    }
}
