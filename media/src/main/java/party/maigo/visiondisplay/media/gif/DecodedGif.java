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

package party.maigo.visiondisplay.media.gif;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.format.VfFrame;
import party.maigo.visiondisplay.core.provider.IndexedFrame;

/**
 * Immutable animated GIF stored as pre-computed 16x16 tile deltas, including the wrap-around delta from the last frame
 * back to frame 0 (P17, S17).
 *
 * <p>Thread-safe: delta arrays are never mutated after construction; {@link #release()} is idempotent.
 */
public final class DecodedGif {
    private final int columns;
    private final int rows;
    private final int mapCount;
    private final Delta[] frames;
    private final Delta wrapDelta;
    private final long[] frameEndNanos;
    private final long durationNanos;
    private final long storedBytes;
    private final MemoryBudget budget;
    private final AtomicInteger refCount = new AtomicInteger(1);

    DecodedGif(
            int columns,
            int rows,
            Delta[] frames,
            Delta wrapDelta,
            long[] frameEndNanos,
            long durationNanos,
            long storedBytes,
            MemoryBudget budget) {
        this.columns = columns;
        this.rows = rows;
        this.mapCount = columns * rows;
        this.frames = Objects.requireNonNull(frames, "frames");
        this.wrapDelta = Objects.requireNonNull(wrapDelta, "wrapDelta");
        this.frameEndNanos = Objects.requireNonNull(frameEndNanos, "frameEndNanos");
        this.durationNanos = durationNanos;
        this.storedBytes = storedBytes;
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /**
     * Returns the number of decoded frames.
     *
     * @return frame count ({@code >= 1})
     */
    public int frameCount() {
        return frames.length;
    }

    /**
     * Returns the total duration of one loop in nanoseconds.
     *
     * @return duration in nanoseconds
     */
    public long durationNanos() {
        return durationNanos;
    }

    /**
     * Returns the exact stored delta byte size accounted against S17 budgets.
     *
     * @return stored byte size
     */
    public long storedBytes() {
        return storedBytes;
    }

    /**
     * Returns the screen map count ({@code columns * rows}).
     *
     * @return map count
     */
    public int mapCount() {
        return mapCount;
    }

    /**
     * Extracts frame 0 as a standalone {@link IndexedFrame} (used when a GIF contains only 1 frame).
     *
     * @return frame 0 as a tile-ordered indexed frame
     */
    public IndexedFrame firstFrameAsIndexed() {
        byte[] pixels = new byte[Math.multiplyExact(mapCount, Canvas.MAP_BYTES)];
        VfFrame.applyDeltaToCanvas(frames[0].masks, frames[0].tileData, pixels);

        return new IndexedFrame(columns, rows, pixels);
    }

    /**
     * Increments the reference count when another {@link GifFrameProvider} shares this decoded animation (P9).
     *
     * @return {@code true} if the animation was still active and retained
     */
    public boolean retain() {
        while (true) {
            int current = refCount.get();
            if (current <= 0) {
                return false;
            }
            if (refCount.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    /** Releases one reference and returns reserved bytes to {@link MemoryBudget} when the last reference closes. */
    public void release() {
        while (true) {
            int current = refCount.get();
            if (current <= 0) {
                return;
            }
            if (refCount.compareAndSet(current, current - 1)) {
                if (current == 1) {
                    budget.release(storedBytes);
                }
                return;
            }
        }
    }

    int frameIndexAt(long clampedPositionNanos) {
        int lo = 0;
        int hi = frameEndNanos.length - 1;

        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (clampedPositionNanos < frameEndNanos[mid]) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }

        return lo;
    }

    long frameEndNanos(int index) {
        return frameEndNanos[index];
    }

    void applyFrame(int index, byte[] canvas, long[] dirty) {
        Delta delta = frames[index];
        VfFrame.applyDelta(delta.masks, delta.tileData, canvas, dirty);
    }

    void applyWrapToZero(byte[] canvas, long[] dirty) {
        VfFrame.applyDelta(wrapDelta.masks, wrapDelta.tileData, canvas, dirty);
    }

    static final class Delta {
        private final long[] masks;
        private final byte[] tileData;

        Delta(long[] masks, byte[] tileData) {
            this.masks = masks;
            this.tileData = tileData;
        }

        long byteSize() {
            return (long) masks.length * Long.BYTES + tileData.length;
        }
    }
}
