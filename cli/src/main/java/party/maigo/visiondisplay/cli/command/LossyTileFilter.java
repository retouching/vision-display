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

package party.maigo.visiondisplay.cli.command;

import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Suppresses tile updates whose maximum per-channel RGB difference from the previous emitted frame does not exceed a
 * configured threshold.
 *
 * <p>When a tile is suppressed, its bytes are replaced with the previous frame's tile bytes so {@code VfWriter} records
 * zero delta for that tile and encoder/decoder states stay identical.
 */
final class LossyTileFilter {
    private LossyTileFilter() {}

    static void suppressSubThresholdTiles(
            byte[] previousTileOrder, byte[] currentTileOrder, int mapCount, MapPalette palette, int threshold) {
        if (threshold <= 0) {
            return;
        }

        for (int map = 0; map < mapCount; map++) {
            int mapOffset = map * Canvas.MAP_BYTES;

            for (int tile = 0; tile < Canvas.TILES_PER_MAP; tile++) {
                int tileOffset = mapOffset + tile * Canvas.TILE_BYTES;
                if (withinThreshold(previousTileOrder, currentTileOrder, tileOffset, palette, threshold)) {
                    System.arraycopy(previousTileOrder, tileOffset, currentTileOrder, tileOffset, Canvas.TILE_BYTES);
                }
            }
        }
    }

    private static boolean withinThreshold(
            byte[] previous, byte[] current, int tileOffset, MapPalette palette, int threshold) {
        for (int i = 0; i < Canvas.TILE_BYTES; i++) {
            int idx = tileOffset + i;
            byte prevByte = previous[idx];
            byte currByte = current[idx];
            if (prevByte == currByte) {
                continue;
            }

            int prevIndex = Byte.toUnsignedInt(prevByte);
            int currIndex = Byte.toUnsignedInt(currByte);
            if (palette.isTransparent(prevIndex) != palette.isTransparent(currIndex)) {
                return false;
            }

            int prevArgb = palette.argb(prevIndex);
            int currArgb = palette.argb(currIndex);
            int dr = Math.abs(((prevArgb >>> 16) & 0xFF) - ((currArgb >>> 16) & 0xFF));
            int dg = Math.abs(((prevArgb >>> 8) & 0xFF) - ((currArgb >>> 8) & 0xFF));
            int db = Math.abs((prevArgb & 0xFF) - (currArgb & 0xFF));

            if (Math.max(dr, Math.max(dg, db)) > threshold) {
                return false;
            }
        }

        return true;
    }
}
