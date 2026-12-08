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

package party.maigo.visiondisplay.core.schedule;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

/**
 * Dedicated platform thread ({@code VisionDisplay-clock}) that wakes due content groups and parks until the earliest
 * next due time (P6, P8, P11).
 *
 * <p>Never performs pixel work, I/O or packet sends.
 */
public final class ClockThread {
    /** Thread name mandated by the thread inventory (P8). */
    public static final String THREAD_NAME = "VisionDisplay-clock";

    private static final long FAILURE_BACKOFF_NANOS = Duration.ofMillis(50).toNanos();

    private final Ticker ticker;
    private final LongSupplier tickPass;
    private final System.Logger logger;
    private final Thread thread;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean woken = new AtomicBoolean();
    private volatile boolean running = true;

    /**
     * Creates a clock thread that invokes {@code tickPass} on each wake-up.
     *
     * @param ticker the monotonic time source
     * @param tickPass runs one pass and returns the earliest next due timestamp in nanos, or {@link Long#MAX_VALUE}
     *     when idle
     * @param logger the logger for unexpected pass failures
     */
    public ClockThread(Ticker ticker, LongSupplier tickPass, System.Logger logger) {
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.tickPass = Objects.requireNonNull(tickPass, "tickPass");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.thread = Thread.ofPlatform()
                .name(THREAD_NAME)
                .daemon(true)
                .uncaughtExceptionHandler((t, error) ->
                        this.logger.log(System.Logger.Level.ERROR, "Uncaught error on " + t.getName(), error))
                .unstarted(this::loop);
    }

    /** Starts the clock thread if not already started. */
    public void start() {
        if (started.compareAndSet(false, true)) {
            thread.start();
        }
    }

    /** Wakes the clock thread immediately so it recomputes the next due time. */
    public void wake() {
        woken.set(true);
        LockSupport.unpark(thread);
    }

    /**
     * Stops the clock thread and waits up to {@code deadlineNanos} for it to terminate (P8).
     *
     * @param deadlineNanos the monotonic deadline in nanoseconds
     */
    public void stop(long deadlineNanos) {
        running = false;
        thread.interrupt();
        LockSupport.unpark(thread);

        if (!started.get()) {
            return;
        }

        try {
            long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());

            if (!thread.join(Duration.ofNanos(waitNanos))) {
                logger.log(System.Logger.Level.WARNING, "{0} was still running when the plugin stopped", THREAD_NAME);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void loop() {
        while (running) {
            woken.set(false);
            long nextDueNanos = runPassSafely();

            if (!running) {
                return;
            }

            if (woken.getAndSet(false)) {
                continue;
            }

            if (nextDueNanos == Long.MAX_VALUE) {
                LockSupport.park(this);
            } else {
                long delayNanos = nextDueNanos - ticker.nanos();
                if (delayNanos > 0L) {
                    LockSupport.parkNanos(this, delayNanos);
                }
            }
        }
    }

    private long runPassSafely() {
        try {
            return tickPass.getAsLong();
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "Clock thread pass failed", failure);
            return ticker.nanos() + FAILURE_BACKOFF_NANOS;
        }
    }
}
