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

package party.maigo.visiondisplay.cli.progress;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Reports periodic encoding progress and final summary statistics to a {@link PrintStream}.
 *
 * <p>Not thread-safe; {@code lastReportNanos} is confined to the single encoding thread.
 */
public final class ProgressReporter {
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private final PrintStream out;
    private final Ticker ticker;
    private final long minIntervalNanos;
    private final long startNanos;
    private long lastReportNanos;

    /**
     * Creates a progress reporter throttled by {@code minInterval}.
     *
     * @param out destination output stream
     * @param ticker monotonic clock source
     * @param minInterval minimum elapsed interval between periodic lines
     */
    public ProgressReporter(PrintStream out, Ticker ticker, Duration minInterval) {
        this.out = Objects.requireNonNull(out, "out");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.minIntervalNanos =
                Objects.requireNonNull(minInterval, "minInterval").toNanos();
        this.startNanos = ticker.nanos();
        this.lastReportNanos = this.startNanos;
    }

    /**
     * Prints a progress line when at least {@code minInterval} has elapsed since the previous line.
     *
     * @param framesEncoded number of frames encoded so far
     */
    public void report(int framesEncoded) {
        long now = ticker.nanos();
        if (now - lastReportNanos < minIntervalNanos) {
            return;
        }

        lastReportNanos = now;
        double elapsedSeconds = Math.max(0.0, (now - startNanos) / NANOS_PER_SECOND);
        double rate = elapsedSeconds > 0.0 ? framesEncoded / elapsedSeconds : 0.0;

        out.printf(Locale.ROOT, "Encoded %d frames (%.1f s, %.1f fps)%n", framesEncoded, elapsedSeconds, rate);
    }

    /**
     * Prints the final encoding summary line.
     *
     * @param framesEncoded total encoded frames
     * @param outputBytes final file size in bytes
     * @param output final output path
     */
    public void finish(int framesEncoded, long outputBytes, Path output) {
        double elapsedSeconds = Math.max(0.0, (ticker.nanos() - startNanos) / NANOS_PER_SECOND);
        double rate = elapsedSeconds > 0.0 ? framesEncoded / elapsedSeconds : 0.0;

        out.printf(
                Locale.ROOT,
                "Finished %s: %d frames, %d bytes in %.2f s (%.1f fps)%n",
                output.getFileName(),
                framesEncoded,
                outputBytes,
                elapsedSeconds,
                rate);
    }
}
