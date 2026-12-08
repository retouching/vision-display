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

package party.maigo.visiondisplay.core.viewer;

import java.util.Objects;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.transport.MapPatch;

/**
 * Per-viewer token bucket in bytes before compression (P5).
 *
 * <p>Confined to the broadcast thread of its owning content group; not thread-safe.
 */
public final class ByteBudget {
    /** Estimated packet header overhead counted per map patch, in bytes (P5). */
    public static final int MAP_PACKET_OVERHEAD = 24;

    /** Minimum capacity of any byte budget: one full map packet. */
    public static final int MIN_CAPACITY_BYTES = Canvas.MAP_BYTES + MAP_PACKET_OVERHEAD;

    private static final long MAX_IDLE_MILLIS = 60_000L;
    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final long bytesPerSecond;
    private final long capacity;
    private long available;
    private long refilledAtNanos;

    /**
     * Creates a full token bucket refilling at {@code bytesPerSecond}.
     *
     * @param bytesPerSecond the refill rate in bytes per second (must be positive)
     * @param nowNanos the initial monotonic timestamp in nanoseconds
     * @throws IllegalArgumentException if {@code bytesPerSecond <= 0}
     */
    public ByteBudget(long bytesPerSecond, long nowNanos) {
        if (bytesPerSecond <= 0L) {
            throw new IllegalArgumentException("bytesPerSecond must be positive: " + bytesPerSecond);
        }

        this.bytesPerSecond = bytesPerSecond;
        this.capacity = Math.max(bytesPerSecond, MIN_CAPACITY_BYTES);
        this.available = this.capacity;
        this.refilledAtNanos = nowNanos;
    }

    /**
     * Returns the uncompressed byte cost of sending {@code patch}.
     *
     * @param patch the map patch
     * @return {@code patch.width() * patch.height() + MAP_PACKET_OVERHEAD}
     */
    public static int costOf(MapPatch patch) {
        Objects.requireNonNull(patch, "patch");
        return patch.width() * patch.height() + MAP_PACKET_OVERHEAD;
    }

    /**
     * Refills the bucket up to {@code nowNanos} and consumes {@code bytes} if available.
     *
     * @param bytes the non-negative byte cost to take
     * @param nowNanos the current monotonic timestamp in nanoseconds
     * @return {@code true} if the bytes were consumed, {@code false} if insufficient budget remains
     */
    public boolean tryTake(int bytes, long nowNanos) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative: " + bytes);
        }

        refill(nowNanos);

        if (bytes > available) {
            return false;
        }

        available -= bytes;

        return true;
    }

    /**
     * Returns {@code bytes} previously taken from this bucket (for example when the global budget refuses a patch),
     * capped at {@link #capacity}.
     *
     * @param bytes the non-negative bytes to refund
     */
    public void refund(int bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative: " + bytes);
        }

        available = Math.min(capacity, available + bytes);
    }

    /**
     * Returns the currently available bytes without refilling.
     *
     * @return available bytes
     */
    public long available() {
        return available;
    }

    private void refill(long nowNanos) {
        long elapsedMillis = (nowNanos - refilledAtNanos) / NANOS_PER_MILLI;

        if (elapsedMillis <= 0L) {
            return;
        }

        long clampedMillis = Math.min(elapsedMillis, MAX_IDLE_MILLIS);
        long refill = clampedMillis * bytesPerSecond / 1_000L;

        available = Math.min(capacity, available + refill);
        refilledAtNanos += elapsedMillis * NANOS_PER_MILLI;
    }
}
