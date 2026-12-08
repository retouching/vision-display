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

package party.maigo.visiondisplay.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Immutable snapshot of runtime statistics for a {@link Screen}.
 *
 * <p>Instances are immutable and safe to share across threads. {@link Builder} instances are mutable and not
 * thread-safe.
 *
 * @since 0.1.0
 */
public final class ScreenStats {
    private final int activeViewers;
    private final int pausedViewers;
    private final int contentGroups;
    private final long framesSent;
    private final long bytesSent;
    private final long framesDropped;
    private final double framesPerSecond;

    private ScreenStats(Builder builder) {
        this.activeViewers = builder.activeViewers;
        this.pausedViewers = builder.pausedViewers;
        this.contentGroups = builder.contentGroups;
        this.framesSent = builder.framesSent;
        this.bytesSent = builder.bytesSent;
        this.framesDropped = builder.framesDropped;
        this.framesPerSecond = builder.framesPerSecond;
    }

    /**
     * Returns a new builder initialised with zero counters.
     *
     * @return a new builder
     * @since 0.1.0
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of viewers currently receiving map updates for this screen.
     *
     * @return the active viewer count
     * @since 0.1.0
     */
    public int activeViewers() {
        return activeViewers;
    }

    /**
     * Returns the number of viewers with spawned item frames whose map updates are currently paused.
     *
     * @return the paused viewer count
     * @since 0.1.0
     */
    public int pausedViewers() {
        return pausedViewers;
    }

    /**
     * Returns the number of active content groups on this screen.
     *
     * @return the content group count
     * @since 0.1.0
     */
    public int contentGroups() {
        return contentGroups;
    }

    /**
     * Returns the cumulative number of frames broadcast on this screen.
     *
     * @return the total frames sent
     * @since 0.1.0
     */
    public long framesSent() {
        return framesSent;
    }

    /**
     * Returns the cumulative number of map packet bytes sent for this screen.
     *
     * @return the total bytes sent
     * @since 0.1.0
     */
    public long bytesSent() {
        return bytesSent;
    }

    /**
     * Returns the cumulative number of updates deferred or skipped due to backpressure or bandwidth limits.
     *
     * @return the total frames dropped
     * @since 0.1.0
     */
    public long framesDropped() {
        return framesDropped;
    }

    /**
     * Returns the recent effective broadcast rate in frames per second.
     *
     * @return the effective frames per second
     * @since 0.1.0
     */
    public double framesPerSecond() {
        return framesPerSecond;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ScreenStats that)) {
            return false;
        }

        return activeViewers == that.activeViewers
                && pausedViewers == that.pausedViewers
                && contentGroups == that.contentGroups
                && framesSent == that.framesSent
                && bytesSent == that.bytesSent
                && framesDropped == that.framesDropped
                && Double.compare(framesPerSecond, that.framesPerSecond) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                activeViewers, pausedViewers, contentGroups, framesSent, bytesSent, framesDropped, framesPerSecond);
    }

    @Override
    public String toString() {
        return "ScreenStats[activeViewers="
                + activeViewers
                + ", pausedViewers="
                + pausedViewers
                + ", contentGroups="
                + contentGroups
                + ", framesSent="
                + framesSent
                + ", bytesSent="
                + bytesSent
                + ", framesDropped="
                + framesDropped
                + ", framesPerSecond="
                + framesPerSecond
                + "]";
    }

    /**
     * Builder for {@link ScreenStats}.
     *
     * <p>Builder instances are mutable and must be confined to a single thread.
     *
     * @since 0.1.0
     */
    public static final class Builder {
        private int activeViewers;
        private int pausedViewers;
        private int contentGroups;
        private long framesSent;
        private long bytesSent;
        private long framesDropped;
        private double framesPerSecond;

        private Builder() {}

        /**
         * Sets the active viewer count.
         *
         * @param activeViewers the active viewer count (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code activeViewers} is negative
         * @since 0.1.0
         */
        public Builder activeViewers(int activeViewers) {
            requireNonNegative("activeViewers", activeViewers);
            this.activeViewers = activeViewers;
            return this;
        }

        /**
         * Sets the paused viewer count.
         *
         * @param pausedViewers the paused viewer count (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code pausedViewers} is negative
         * @since 0.1.0
         */
        public Builder pausedViewers(int pausedViewers) {
            requireNonNegative("pausedViewers", pausedViewers);
            this.pausedViewers = pausedViewers;
            return this;
        }

        /**
         * Sets the active content group count.
         *
         * @param contentGroups the content group count (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code contentGroups} is negative
         * @since 0.1.0
         */
        public Builder contentGroups(int contentGroups) {
            requireNonNegative("contentGroups", contentGroups);
            this.contentGroups = contentGroups;
            return this;
        }

        /**
         * Sets the cumulative number of frames sent.
         *
         * @param framesSent the total frames sent (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code framesSent} is negative
         * @since 0.1.0
         */
        public Builder framesSent(long framesSent) {
            requireNonNegative("framesSent", framesSent);
            this.framesSent = framesSent;
            return this;
        }

        /**
         * Sets the cumulative number of bytes sent.
         *
         * @param bytesSent the total bytes sent (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code bytesSent} is negative
         * @since 0.1.0
         */
        public Builder bytesSent(long bytesSent) {
            requireNonNegative("bytesSent", bytesSent);
            this.bytesSent = bytesSent;
            return this;
        }

        /**
         * Sets the cumulative number of dropped or deferred frames.
         *
         * @param framesDropped the total frames dropped (non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code framesDropped} is negative
         * @since 0.1.0
         */
        public Builder framesDropped(long framesDropped) {
            requireNonNegative("framesDropped", framesDropped);
            this.framesDropped = framesDropped;
            return this;
        }

        /**
         * Sets the recent effective broadcast rate in frames per second.
         *
         * @param framesPerSecond the effective frames per second (finite and non-negative)
         * @return this builder
         * @throws IllegalArgumentException if {@code framesPerSecond} is negative or not finite
         * @since 0.1.0
         */
        public Builder framesPerSecond(double framesPerSecond) {
            if (!Double.isFinite(framesPerSecond) || framesPerSecond < 0.0) {
                throw new IllegalArgumentException(
                        "framesPerSecond must be finite and non-negative, found " + framesPerSecond);
            }

            this.framesPerSecond = framesPerSecond;
            return this;
        }

        /**
         * Builds an immutable {@link ScreenStats} snapshot.
         *
         * @return the built statistics snapshot
         * @since 0.1.0
         */
        public ScreenStats build() {
            return new ScreenStats(this);
        }

        private static void requireNonNegative(String name, long value) {
            if (value < 0) {
                throw new IllegalArgumentException(name + " must not be negative, found " + value);
            }
        }
    }
}
