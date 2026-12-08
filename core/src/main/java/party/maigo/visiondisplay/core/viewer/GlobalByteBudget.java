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

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lock-free token bucket shared across all broadcast threads to bound total server map bandwidth (P5).
 *
 * <p>Thread-safe: backed by {@link AtomicLong} CAS updates with no locks.
 */
public final class GlobalByteBudget {
    private static final long MAX_IDLE_MILLIS = 60_000L;
    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final long bytesPerSecond;
    private final long capacity;
    private final AtomicLong available;
    private final AtomicLong refilledAtNanos;

    /**
     * Creates a full global byte budget refilling at {@code bytesPerSecond}.
     *
     * @param bytesPerSecond the total server refill rate in bytes per second (must be positive)
     * @param nowNanos the initial monotonic timestamp in nanoseconds
     * @throws IllegalArgumentException if {@code bytesPerSecond <= 0}
     */
    public GlobalByteBudget(long bytesPerSecond, long nowNanos) {
        if (bytesPerSecond <= 0L) {
            throw new IllegalArgumentException("bytesPerSecond must be positive: " + bytesPerSecond);
        }

        this.bytesPerSecond = bytesPerSecond;
        this.capacity = Math.max(bytesPerSecond, ByteBudget.MIN_CAPACITY_BYTES);
        this.available = new AtomicLong(this.capacity);
        this.refilledAtNanos = new AtomicLong(nowNanos);
    }

    /**
     * Refills the global bucket up to {@code nowNanos} and atomically consumes {@code bytes} if available.
     *
     * @param bytes the non-negative byte cost to take
     * @param nowNanos the current monotonic timestamp in nanoseconds
     * @return {@code true} if the bytes were consumed, {@code false} otherwise
     */
    public boolean tryTake(int bytes, long nowNanos) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative: " + bytes);
        }

        refill(nowNanos);

        while (true) {
            long current = available.get();

            if (bytes > current) {
                return false;
            }

            if (available.compareAndSet(current, current - bytes)) {
                return true;
            }
        }
    }

    /**
     * Returns the currently available global bytes without refilling.
     *
     * @return available bytes
     */
    public long available() {
        return available.get();
    }

    private void refill(long nowNanos) {
        long last = refilledAtNanos.get();
        long elapsedMillis = (nowNanos - last) / NANOS_PER_MILLI;

        if (elapsedMillis <= 0L) {
            return;
        }

        long nextRefillNanos = last + elapsedMillis * NANOS_PER_MILLI;
        if (!refilledAtNanos.compareAndSet(last, nextRefillNanos)) {
            return;
        }

        long clampedMillis = Math.min(elapsedMillis, MAX_IDLE_MILLIS);
        long refill = clampedMillis * bytesPerSecond / 1_000L;

        available.accumulateAndGet(refill, (current, add) -> Math.min(capacity, current + add));
    }
}
