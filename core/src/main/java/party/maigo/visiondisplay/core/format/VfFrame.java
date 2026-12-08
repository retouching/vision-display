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

package party.maigo.visiondisplay.core.format;

import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Decoded {@code .vf} frame holding its per-map dirty bitmask and packed changed 16x16 tiles.
 *
 * <p>Not a record because it owns primitive arrays ({@link #tileMasks} and {@link #tileData}). Callers must not mutate
 * the arrays after construction.
 */
public final class VfFrame {
    private final int frameIndex;
    private final boolean keyFrame;
    private final long[] tileMasks;
    private final byte[] tileData;
    private final int changedTileCount;

    /**
     * Creates a decoded frame.
     *
     * @param frameIndex zero-based frame index
     * @param keyFrame whether this frame is the initial key frame of a block
     * @param tileMasks per-map 64-bit dirty bitmasks
     * @param tileData packed 256-byte raw tiles in ascending tile order
     * @param changedTileCount number of set bits across {@code tileMasks}
     */
    public VfFrame(int frameIndex, boolean keyFrame, long[] tileMasks, byte[] tileData, int changedTileCount) {
        this.frameIndex = frameIndex;
        this.keyFrame = keyFrame;
        this.tileMasks = Objects.requireNonNull(tileMasks, "tileMasks");
        this.tileData = Objects.requireNonNull(tileData, "tileData");
        this.changedTileCount = changedTileCount;
    }

    /**
     * Returns the zero-based frame index.
     *
     * @return frame index
     */
    public int frameIndex() {
        return frameIndex;
    }

    /**
     * Returns whether this frame is a block key frame.
     *
     * @return {@code true} if key frame
     */
    public boolean isKeyFrame() {
        return keyFrame;
    }

    /**
     * Returns the number of changed tiles stored in this frame.
     *
     * @return changed tile count
     */
    public int changedTileCount() {
        return changedTileCount;
    }

    /**
     * Applies this frame's changed tiles to {@code canvas} and ORs its masks into {@code dirty} without allocating
     * (P3).
     *
     * @param canvas destination tile-ordered canvas buffer
     * @param dirty destination per-map dirty mask array
     */
    public void applyTo(byte[] canvas, long[] dirty) {
        applyDelta(tileMasks, tileData, canvas, dirty);
    }

    /**
     * Applies a packed delta ({@code tileMasks} and {@code tileData}) to {@code canvas} and ORs {@code tileMasks} into
     * {@code dirty} without allocating (P3).
     *
     * @param tileMasks per-map 64-bit tile bitmasks
     * @param tileData packed 256-byte raw tiles in ascending tile order
     * @param canvas destination tile-ordered canvas buffer
     * @param dirty destination per-map dirty mask array
     */
    public static void applyDelta(long[] tileMasks, byte[] tileData, byte[] canvas, long[] dirty) {
        Objects.checkFromIndexSize(0, tileMasks.length, dirty.length);
        Objects.checkFromIndexSize(0, Math.multiplyExact(tileMasks.length, Canvas.MAP_BYTES), canvas.length);

        int srcOffset = 0;

        for (int map = 0; map < tileMasks.length; map++) {
            long mask = tileMasks[map];
            if (mask == 0L) {
                continue;
            }

            dirty[map] |= mask;
            int mapOffset = map * Canvas.MAP_BYTES;
            long remaining = mask;

            while (remaining != 0L) {
                int tile = Long.numberOfTrailingZeros(remaining);
                System.arraycopy(tileData, srcOffset, canvas, mapOffset + tile * Canvas.TILE_BYTES, Canvas.TILE_BYTES);
                srcOffset += Canvas.TILE_BYTES;
                remaining &= remaining - 1L;
            }
        }
    }

    /**
     * Applies a packed delta to {@code canvas} without updating a dirty mask (used during seek reconstruction).
     *
     * @param tileMasks per-map 64-bit tile bitmasks
     * @param tileData packed 256-byte raw tiles in ascending tile order
     * @param canvas destination tile-ordered canvas buffer
     */
    public static void applyDeltaToCanvas(long[] tileMasks, byte[] tileData, byte[] canvas) {
        Objects.checkFromIndexSize(0, Math.multiplyExact(tileMasks.length, Canvas.MAP_BYTES), canvas.length);

        int srcOffset = 0;

        for (int map = 0; map < tileMasks.length; map++) {
            long mask = tileMasks[map];
            if (mask == 0L) {
                continue;
            }

            int mapOffset = map * Canvas.MAP_BYTES;
            long remaining = mask;

            while (remaining != 0L) {
                int tile = Long.numberOfTrailingZeros(remaining);
                System.arraycopy(tileData, srcOffset, canvas, mapOffset + tile * Canvas.TILE_BYTES, Canvas.TILE_BYTES);
                srcOffset += Canvas.TILE_BYTES;
                remaining &= remaining - 1L;
            }
        }
    }
}
