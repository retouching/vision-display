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

package party.maigo.visiondisplay.core.engine;

import java.time.Duration;
import java.util.Objects;
import party.maigo.visiondisplay.core.viewer.ByteBudget;

/**
 * Immutable settings and hard ceilings consumed by {@link Engine} (L15, S15).
 *
 * @param maxFps maximum broadcast rate per content group in frames per second ({@code 1..20})
 * @param broadcastThreads size of the broadcast thread pool ({@code 1..8})
 * @param bandwidthPerViewerBytes per-viewer uncompressed map bandwidth in bytes per second
 * @param bandwidthTotalBytes global uncompressed map bandwidth across all viewers in bytes per second
 * @param maxTotalMemoryBytes maximum total memory in bytes for canvases and decoded content
 * @param maxScreens maximum number of concurrent screens ({@code 1..512})
 * @param maxScreenColumns maximum width of a single screen in maps ({@code 1..32})
 * @param maxScreenRows maximum height of a single screen in maps ({@code 1..32})
 * @param mapIdStart starting virtual map id allocated to screens ({@code >= 0})
 * @param groupGrace grace delay before an empty content group is destroyed
 */
public record EngineSettings(
        int maxFps,
        int broadcastThreads,
        long bandwidthPerViewerBytes,
        long bandwidthTotalBytes,
        long maxTotalMemoryBytes,
        int maxScreens,
        int maxScreenColumns,
        int maxScreenRows,
        int mapIdStart,
        Duration groupGrace) {
    /** Default maximum frames per second per content group. */
    public static final int DEFAULT_MAX_FPS = 20;

    /** Hard ceiling for {@code engine.max-fps}. */
    public static final int MAX_FPS_CEILING = 20;

    /** Default number of broadcast pool threads. */
    public static final int DEFAULT_BROADCAST_THREADS = 2;

    /** Hard ceiling for {@code engine.broadcast-threads}. */
    public static final int BROADCAST_THREADS_CEILING = 8;

    /** Default per-viewer bandwidth in bytes per second (2 MiB). */
    public static final long DEFAULT_BANDWIDTH_PER_VIEWER_BYTES = 2L * 1024 * 1024;

    /** Hard ceiling for {@code engine.bandwidth-per-viewer} (16 MiB). */
    public static final long BANDWIDTH_PER_VIEWER_CEILING = 16L * 1024 * 1024;

    /** Default total bandwidth across all viewers in bytes per second (32 MiB). */
    public static final long DEFAULT_BANDWIDTH_TOTAL_BYTES = 32L * 1024 * 1024;

    /** Hard ceiling for {@code engine.bandwidth-total} (256 MiB). */
    public static final long BANDWIDTH_TOTAL_CEILING = 256L * 1024 * 1024;

    /** Default total memory budget in bytes for decoded content and canvases (256 MiB). */
    public static final long DEFAULT_MAX_TOTAL_MEMORY_BYTES = 256L * 1024 * 1024;

    /** Hard ceiling for {@code limits.max-total-memory} (1024 MiB). */
    public static final long MAX_TOTAL_MEMORY_CEILING = 1024L * 1024 * 1024;

    /** Default maximum number of screens. */
    public static final int DEFAULT_MAX_SCREENS = 64;

    /** Hard ceiling for {@code limits.max-screens}. */
    public static final int MAX_SCREENS_CEILING = 512;

    /** Default maximum screen width in maps. */
    public static final int DEFAULT_MAX_SCREEN_COLUMNS = 16;

    /** Default maximum screen height in maps. */
    public static final int DEFAULT_MAX_SCREEN_ROWS = 9;

    /** Hard ceiling for screen width or height in maps. */
    public static final int MAX_SCREEN_DIMENSION_CEILING = 32;

    /** Default starting virtual map id. */
    public static final int DEFAULT_MAP_ID_START = 1_000_000;

    /** Default grace period before an empty content group is destroyed (P11). */
    public static final Duration DEFAULT_GROUP_GRACE = Duration.ofSeconds(30);

    /** Hard ceiling for the empty group grace period. */
    public static final Duration GROUP_GRACE_CEILING = Duration.ofMinutes(10);

    /** Validates every limit against its lower bound and hard ceiling (S15). */
    public EngineSettings {
        Objects.requireNonNull(groupGrace, "groupGrace");
        requireRange("maxFps", maxFps, 1, MAX_FPS_CEILING);
        requireRange("broadcastThreads", broadcastThreads, 1, BROADCAST_THREADS_CEILING);
        requireRange(
                "bandwidthPerViewerBytes",
                bandwidthPerViewerBytes,
                ByteBudget.MIN_CAPACITY_BYTES,
                BANDWIDTH_PER_VIEWER_CEILING);
        requireRange(
                "bandwidthTotalBytes", bandwidthTotalBytes, ByteBudget.MIN_CAPACITY_BYTES, BANDWIDTH_TOTAL_CEILING);
        requireRange("maxTotalMemoryBytes", maxTotalMemoryBytes, 1024L * 1024, MAX_TOTAL_MEMORY_CEILING);
        requireRange("maxScreens", maxScreens, 1, MAX_SCREENS_CEILING);
        requireRange("maxScreenColumns", maxScreenColumns, 1, MAX_SCREEN_DIMENSION_CEILING);
        requireRange("maxScreenRows", maxScreenRows, 1, MAX_SCREEN_DIMENSION_CEILING);

        if (mapIdStart < 0) {
            throw new IllegalArgumentException("mapIdStart must not be negative: " + mapIdStart);
        }

        if (groupGrace.isNegative() || groupGrace.compareTo(GROUP_GRACE_CEILING) > 0) {
            throw new IllegalArgumentException("groupGrace must be between 0 and " + GROUP_GRACE_CEILING);
        }
    }

    /**
     * Returns the default engine settings.
     *
     * @return default settings
     */
    public static EngineSettings defaults() {
        return new EngineSettings(
                DEFAULT_MAX_FPS,
                DEFAULT_BROADCAST_THREADS,
                DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                DEFAULT_BANDWIDTH_TOTAL_BYTES,
                DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                DEFAULT_MAX_SCREENS,
                DEFAULT_MAX_SCREEN_COLUMNS,
                DEFAULT_MAX_SCREEN_ROWS,
                DEFAULT_MAP_ID_START,
                DEFAULT_GROUP_GRACE);
    }

    private static void requireRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "], found " + value);
        }
    }
}
