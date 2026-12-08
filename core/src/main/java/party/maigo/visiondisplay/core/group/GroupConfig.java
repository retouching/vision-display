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

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable broadcast parameters for a {@link ContentGroup}.
 *
 * @param maxFps maximum frames sent per second (at least {@code 1})
 * @param bandwidthPerViewerBytes per-viewer byte budget in bytes per second (positive)
 * @param groupGrace grace delay before an empty group is destroyed (non-negative)
 */
public record GroupConfig(int maxFps, long bandwidthPerViewerBytes, Duration groupGrace) {
    /** Validates configuration bounds. */
    public GroupConfig {
        Objects.requireNonNull(groupGrace, "groupGrace");

        if (maxFps < 1) {
            throw new IllegalArgumentException("maxFps must be at least 1: " + maxFps);
        }

        if (bandwidthPerViewerBytes <= 0L) {
            throw new IllegalArgumentException("bandwidthPerViewerBytes must be positive: " + bandwidthPerViewerBytes);
        }

        if (groupGrace.isNegative()) {
            throw new IllegalArgumentException("groupGrace must not be negative: " + groupGrace);
        }
    }

    /**
     * Returns the minimum interval between frames in nanoseconds ({@code 1_000_000_000L / maxFps}).
     *
     * @return the minimum frame interval in nanoseconds
     */
    public long minFrameIntervalNanos() {
        return 1_000_000_000L / maxFps;
    }
}
