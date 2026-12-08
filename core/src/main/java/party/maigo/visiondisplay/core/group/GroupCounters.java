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

import java.util.concurrent.atomic.AtomicLong;

/**
 * Runtime counters for one {@link ContentGroup}.
 *
 * <p>Written exclusively on the broadcast thread during the group's turn and published via atomic/volatile fields so
 * any thread can read a snapshot without locking.
 */
public final class GroupCounters {
    private static final long FPS_WINDOW_NANOS = 1_000_000_000L;

    private final AtomicLong framesSent = new AtomicLong();
    private final AtomicLong bytesSent = new AtomicLong();
    private final AtomicLong framesDropped = new AtomicLong();
    private final AtomicLong underruns = new AtomicLong();
    private volatile int activeViewers;
    private volatile int pausedViewers;
    private volatile double framesPerSecond;

    private long windowStartNanos;
    private long windowFrames;

    /**
     * Creates zeroed counters initialized at {@code nowNanos}.
     *
     * @param nowNanos the initial monotonic timestamp in nanoseconds
     */
    public GroupCounters(long nowNanos) {
        this.windowStartNanos = nowNanos;
    }

    /**
     * Returns the current active viewer count.
     *
     * @return active viewers
     */
    public int activeViewers() {
        return activeViewers;
    }

    /**
     * Returns the current paused viewer count.
     *
     * @return paused viewers
     */
    public int pausedViewers() {
        return pausedViewers;
    }

    /**
     * Returns the cumulative frames sent.
     *
     * @return frames sent
     */
    public long framesSent() {
        return framesSent.get();
    }

    /**
     * Returns the cumulative map packet bytes sent before compression.
     *
     * @return bytes sent
     */
    public long bytesSent() {
        return bytesSent.get();
    }

    /**
     * Returns the cumulative deferred or skipped viewer sends due to backpressure or bandwidth limits.
     *
     * @return frames dropped
     */
    public long framesDropped() {
        return framesDropped.get();
    }

    /**
     * Returns the cumulative pulled-provider underruns (P15).
     *
     * @return underrun count
     */
    public long underruns() {
        return underruns.get();
    }

    /**
     * Returns the recent effective broadcast rate in frames per second.
     *
     * @return frames per second
     */
    public double framesPerSecond() {
        return framesPerSecond;
    }

    void recordViewerCounts(int active, int paused) {
        this.activeViewers = active;
        this.pausedViewers = paused;
    }

    void recordBytesSent(int bytes) {
        this.bytesSent.addAndGet(bytes);
    }

    void recordFrameSent(long nowNanos) {
        this.framesSent.incrementAndGet();
        this.windowFrames++;

        long elapsed = nowNanos - windowStartNanos;
        if (elapsed >= FPS_WINDOW_NANOS) {
            this.framesPerSecond = windowFrames * (double) FPS_WINDOW_NANOS / elapsed;
            this.windowStartNanos = nowNanos;
            this.windowFrames = 0L;
        }
    }

    void recordDropped() {
        this.framesDropped.incrementAndGet();
    }

    void recordUnderrun() {
        this.underruns.incrementAndGet();
    }
}
