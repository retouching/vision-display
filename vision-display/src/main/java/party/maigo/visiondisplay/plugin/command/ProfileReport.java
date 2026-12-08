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

package party.maigo.visiondisplay.plugin.command;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable performance profile collected for one screen over a bounded time window.
 *
 * <p>CPU percentages are negative ({@code -1.0}) when JVM thread CPU time is unavailable.
 *
 * @param screenId the profiled screen identifier
 * @param duration the measured elapsed window duration
 * @param activeViewers active viewers at the end of the window
 * @param pausedViewers paused viewers at the end of the window
 * @param contentGroups active content groups at the end of the window
 * @param framesSent frames broadcast during the window
 * @param framesDropped frames dropped or deferred during the window
 * @param underruns pulled-provider underruns during the window
 * @param bytesSent map packet bytes sent during the window
 * @param framesPerSecond average frames broadcast per second during the window
 * @param bytesPerSecond average total bytes sent per second during the window
 * @param bytesPerViewerPerSecond average bytes sent per active viewer and second during the window
 * @param turnSampleCount number of broadcast turns sampled during the window
 * @param turnMedianNanos median (p50) broadcast turn duration in nanoseconds
 * @param turnP99Nanos 99th-percentile (p99) broadcast turn duration in nanoseconds
 * @param broadcastCpuPercent broadcast pool CPU percentage, or {@code -1.0} if unavailable
 * @param videoCpuPercent video pool CPU percentage, or {@code -1.0} if unavailable
 * @param mediaCpuPercent media pool CPU percentage, or {@code -1.0} if unavailable
 * @param nettyCpuPercent Netty thread CPU percentage, or {@code -1.0} if unavailable
 * @param heapStartBytes JVM heap used at the start of the window, in bytes
 * @param heapEndBytes JVM heap used at the end of the window, in bytes
 */
public record ProfileReport(
        String screenId,
        Duration duration,
        int activeViewers,
        int pausedViewers,
        int contentGroups,
        long framesSent,
        long framesDropped,
        long underruns,
        long bytesSent,
        double framesPerSecond,
        double bytesPerSecond,
        double bytesPerViewerPerSecond,
        int turnSampleCount,
        long turnMedianNanos,
        long turnP99Nanos,
        double broadcastCpuPercent,
        double videoCpuPercent,
        double mediaCpuPercent,
        double nettyCpuPercent,
        long heapStartBytes,
        long heapEndBytes) {
    private static final double NANOS_PER_MILLI = 1_000_000.0;
    private static final double BYTES_PER_KIB = 1024.0;
    private static final double BYTES_PER_MIB = 1024.0 * 1024.0;

    /** Validates non-null references and non-negative counters. */
    public ProfileReport {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(duration, "duration");
        requireNonNegative("activeViewers", activeViewers);
        requireNonNegative("pausedViewers", pausedViewers);
        requireNonNegative("contentGroups", contentGroups);
        requireNonNegative("framesSent", framesSent);
        requireNonNegative("framesDropped", framesDropped);
        requireNonNegative("underruns", underruns);
        requireNonNegative("bytesSent", bytesSent);
        requireNonNegative("turnSampleCount", turnSampleCount);
        requireNonNegative("turnMedianNanos", turnMedianNanos);
        requireNonNegative("turnP99Nanos", turnP99Nanos);
        requireNonNegative("heapStartBytes", heapStartBytes);
        requireNonNegative("heapEndBytes", heapEndBytes);
    }

    /**
     * Returns a compact single-line summary suitable for copying into performance notes.
     *
     * @return the compact summary line
     */
    public String compactSummary() {
        return String.format(
                Locale.ROOT,
                "screen=%s dur=%s viewers=%d/%d groups=%d fps=%.1f sent=%d drop=%d underruns=%d bw=%s (%s/v)"
                        + " p50=%.2fms p99=%.2fms n=%d cpu=bcast=%s,video=%s,media=%s,netty=%s"
                        + " heap=%.1f->%.1fMiB",
                screenId,
                formatDuration(duration),
                activeViewers,
                pausedViewers,
                contentGroups,
                framesPerSecond,
                framesSent,
                framesDropped,
                underruns,
                formatRate(bytesPerSecond),
                formatRate(bytesPerViewerPerSecond),
                turnMedianNanos / NANOS_PER_MILLI,
                turnP99Nanos / NANOS_PER_MILLI,
                turnSampleCount,
                formatCpu(broadcastCpuPercent),
                formatCpu(videoCpuPercent),
                formatCpu(mediaCpuPercent),
                formatCpu(nettyCpuPercent),
                heapStartBytes / BYTES_PER_MIB,
                heapEndBytes / BYTES_PER_MIB);
    }

    static String formatDuration(Duration duration) {
        long millis = Math.max(0L, duration.toMillis());
        if (millis % 1_000L == 0L) {
            return (millis / 1_000L) + "s";
        }

        return String.format(Locale.ROOT, "%.1fs", millis / 1_000.0);
    }

    static String formatRate(double bytesPerSecond) {
        if (bytesPerSecond >= BYTES_PER_MIB) {
            return String.format(Locale.ROOT, "%.2f MiB/s", bytesPerSecond / BYTES_PER_MIB);
        }
        if (bytesPerSecond >= BYTES_PER_KIB) {
            return String.format(Locale.ROOT, "%.1f KiB/s", bytesPerSecond / BYTES_PER_KIB);
        }

        return String.format(Locale.ROOT, "%.0f B/s", bytesPerSecond);
    }

    static String formatCpu(double percent) {
        if (percent < 0.0 || !Double.isFinite(percent)) {
            return "n/a";
        }

        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    static double toMillis(long nanos) {
        return nanos / NANOS_PER_MILLI;
    }

    static double toMiB(long bytes) {
        return bytes / BYTES_PER_MIB;
    }

    private static void requireNonNegative(String name, long value) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative, found " + value);
        }
    }
}
