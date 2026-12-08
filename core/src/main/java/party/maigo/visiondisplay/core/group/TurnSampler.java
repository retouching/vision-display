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

package party.maigo.visiondisplay.core.group;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.Arrays;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounded per-screen collector of {@link ContentGroup} turn durations used during profiling (P4).
 *
 * <p>Thread-safe: all mutable state is guarded by {@link #lock}. Once 4096 durations have been recorded, further calls
 * to {@link #record(long)} are ignored so memory stays strictly bounded.
 */
public final class TurnSampler {
    static final int MAX_SAMPLES = 4096;

    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final long[] samples = new long[MAX_SAMPLES];

    @GuardedBy("lock") private int count;

    /** Creates an empty turn sampler. */
    public TurnSampler() {}

    /**
     * Records a single broadcast turn duration in nanoseconds, ignoring the sample once 4096 samples have been
     * collected.
     *
     * @param durationNanos the elapsed turn duration in nanoseconds; negative values are clamped to zero
     */
    public void record(long durationNanos) {
        long clamped = Math.max(0L, durationNanos);

        lock.lock();
        try {
            if (count < MAX_SAMPLES) {
                samples[count++] = clamped;
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Computes a percentile summary over the samples recorded so far.
     *
     * @return the turn duration summary, or {@link TurnSummary#EMPTY} if no samples were recorded
     */
    public TurnSummary snapshot() {
        long[] copy;
        int captured;

        lock.lock();
        try {
            captured = count;
            if (captured == 0) {
                return TurnSummary.EMPTY;
            }

            copy = Arrays.copyOf(samples, captured);
        } finally {
            lock.unlock();
        }

        Arrays.sort(copy);
        long median = percentile(copy, 50);
        long p99 = percentile(copy, 99);

        return new TurnSummary(captured, median, p99);
    }

    private static long percentile(long[] sorted, int pct) {
        int index = (int) (((long) sorted.length * pct + 99L) / 100L) - 1;

        return sorted[index];
    }

    /**
     * Immutable summary of sampled broadcast turn durations.
     *
     * @param sampleCount number of recorded turn samples
     * @param medianNanos median (p50) turn duration in nanoseconds
     * @param p99Nanos 99th-percentile (p99) turn duration in nanoseconds
     */
    public record TurnSummary(int sampleCount, long medianNanos, long p99Nanos) {
        /** Summary returned when no turn samples have been recorded. */
        public static final TurnSummary EMPTY = new TurnSummary(0, 0L, 0L);
    }
}
