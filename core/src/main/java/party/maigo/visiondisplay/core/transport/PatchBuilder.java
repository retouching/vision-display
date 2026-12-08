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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.tile.DirtySet;
import party.maigo.visiondisplay.core.tile.TileMerger;

/**
 * Builds {@link MapPatch} lists from a {@link Canvas}, {@link ScreenLayout} and {@link DirtySet}.
 *
 * <p>Holds a reusable per-map scratch buffer for merged rectangles; confined to the broadcast thread of its owning
 * content group and not thread-safe.
 */
public final class PatchBuilder {
    private final int[] scratchRects = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

    /** Creates a patch builder with its reusable rectangle scratch buffer. */
    public PatchBuilder() {}

    /**
     * Merges dirty tiles map by map starting at {@code startMap} (wrapping around) and extracts one {@link MapPatch}
     * per rectangle.
     *
     * @param canvas the current canvas in tile order
     * @param layout the screen layout supplying map ids
     * @param dirty the dirty tiles to emit
     * @param startMap the starting map index for round-robin fair delivery (P5)
     * @return an immutable list of patches, empty when {@code dirty} is empty
     */
    public List<MapPatch> build(Canvas canvas, ScreenLayout layout, DirtySet dirty, int startMap) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(dirty, "dirty");

        int mapCount = layout.mapCount();
        if (canvas.mapCount() != mapCount || dirty.mapCount() != mapCount) {
            throw new IllegalArgumentException("map count mismatch: layout=" + mapCount + ", canvas="
                    + canvas.mapCount() + ", dirty=" + dirty.mapCount());
        }

        if (dirty.isEmpty()) {
            return List.of();
        }

        int normalizedStart = Math.floorMod(startMap, mapCount);
        List<MapPatch> patches = new ArrayList<>();

        for (int step = 0; step < mapCount; step++) {
            int mapIndex = (normalizedStart + step) % mapCount;
            long mask = dirty.mask(mapIndex);
            if (mask == 0L) {
                continue;
            }

            int rectCount = TileMerger.mergeMap(mask, scratchRects, 0);
            int mapId = layout.mapId(mapIndex);

            for (int r = 0; r < rectCount; r++) {
                int packed = scratchRects[r];
                int tx = TileMerger.rectX(packed);
                int ty = TileMerger.rectY(packed);
                int widthTiles = TileMerger.rectWidth(packed);
                int heightTiles = TileMerger.rectHeight(packed);
                int widthPx = widthTiles * Canvas.TILE_SIZE;
                int heightPx = heightTiles * Canvas.TILE_SIZE;

                byte[] indices = new byte[widthPx * heightPx];
                canvas.copyRect(mapIndex, tx, ty, widthTiles, heightTiles, indices, 0);
                patches.add(
                        new MapPatch(mapId, tx * Canvas.TILE_SIZE, ty * Canvas.TILE_SIZE, widthPx, heightPx, indices));
            }
        }

        return List.copyOf(patches);
    }
}
