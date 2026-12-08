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

package party.maigo.visiondisplay.media.url;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.time.Duration;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Bounded single-thread timer scheduling periodic URL refreshes without an unbounded {@code ScheduledThreadPoolExecutor}
 * (P4, P8, P13).
 *
 * <p>Thread-safe: all mutable state ({@code queue}, {@code nextSequence}, {@code stopped}) is guarded by {@link #lock}.
 * Due refresh tasks are dispatched to the shared virtual-thread {@code ioExecutor} outside the lock.
 */
final class RefreshTimer {
    static final String THREAD_NAME = "VisionDisplay-url-timer";
    static final int MAX_PENDING_TASKS = 1024;

    private final Executor ioExecutor;
    private final Ticker ticker;
    private final System.Logger logger;
    private final int maxPending;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition wakeup = lock.newCondition();

    @GuardedBy("lock") private final PriorityQueue<ScheduledEntry> queue = new PriorityQueue<>();

    @GuardedBy("lock") private long nextSequence;

    @GuardedBy("lock") private boolean stopped;

    private final Thread thread;

    RefreshTimer(Executor ioExecutor, Ticker ticker, System.Logger logger) {
        this(ioExecutor, ticker, logger, MAX_PENDING_TASKS);
    }

    RefreshTimer(Executor ioExecutor, Ticker ticker, System.Logger logger, int maxPending) {
        if (maxPending < 1) {
            throw new IllegalArgumentException("maxPending must be positive: " + maxPending);
        }

        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.maxPending = maxPending;
        this.thread = Thread.ofPlatform()
                .name(THREAD_NAME)
                .daemon(true)
                .uncaughtExceptionHandler((t, error) ->
                        this.logger.log(System.Logger.Level.ERROR, "Uncaught error on " + t.getName(), error))
                .start(this::runLoop);
    }

    Cancellable schedule(Runnable task, Duration delay) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");

        long delayNanos = Math.max(1L, delay.toNanos());
        long dueNanos = ticker.nanos() + delayNanos;

        lock.lock();
        try {
            if (stopped) {
                return () -> {};
            }

            purgeCancelledLocked();
            if (queue.size() >= maxPending) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "URL refresh timer queue full ({0}); dropping refresh schedule",
                        maxPending);
                return () -> {};
            }

            var entry = new ScheduledEntry(dueNanos, nextSequence++, task);
            boolean earliest = queue.isEmpty() || entry.compareTo(queue.peek()) < 0;
            queue.add(entry);
            if (earliest) {
                wakeup.signal();
            }

            return () -> cancelEntry(entry);
        } finally {
            lock.unlock();
        }
    }

    void stop(long deadlineNanos) {
        lock.lock();
        try {
            stopped = true;
            queue.clear();
            wakeup.signalAll();
        } finally {
            lock.unlock();
        }

        thread.interrupt();

        long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());
        if (waitNanos <= 0L) {
            return;
        }

        try {
            long waitMillis = Math.max(1L, waitNanos / 1_000_000L);
            thread.join(waitMillis);
            if (thread.isAlive()) {
                logger.log(System.Logger.Level.WARNING, "VisionDisplay URL timer was still running when stopped");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void cancelEntry(ScheduledEntry entry) {
        lock.lock();
        try {
            if (!entry.cancelled) {
                entry.cancelled = true;
                queue.remove(entry);
            }
        } finally {
            lock.unlock();
        }
    }

    private void runLoop() {
        while (true) {
            Runnable readyTask;

            lock.lock();
            try {
                readyTask = awaitNextDueTaskLocked();
                if (readyTask == null) {
                    return;
                }
            } catch (InterruptedException interrupted) {
                if (isStopped()) {
                    return;
                }
                continue;
            } finally {
                lock.unlock();
            }

            try {
                ioExecutor.execute(readyTask);
            } catch (RejectedExecutionException ignored) {
                // Plugin shutting down; drop refresh.
            }
        }
    }

    @GuardedBy("lock") private @Nullable Runnable awaitNextDueTaskLocked() throws InterruptedException {
        while (!stopped) {
            purgeCancelledLocked();
            ScheduledEntry head = queue.peek();
            if (head == null) {
                wakeup.await();
                continue;
            }

            long remainingNanos = head.dueNanos - ticker.nanos();
            if (remainingNanos <= 0L) {
                queue.poll();
                return head.task;
            }

            wakeup.awaitNanos(remainingNanos);
        }

        return null;
    }

    @GuardedBy("lock") private void purgeCancelledLocked() {
        while (!queue.isEmpty() && queue.peek().cancelled) {
            queue.poll();
        }
    }

    private boolean isStopped() {
        lock.lock();
        try {
            return stopped;
        } finally {
            lock.unlock();
        }
    }

    private static final class ScheduledEntry implements Comparable<ScheduledEntry> {
        private final long dueNanos;
        private final long sequence;
        private final Runnable task;
        private boolean cancelled;

        private ScheduledEntry(long dueNanos, long sequence, Runnable task) {
            this.dueNanos = dueNanos;
            this.sequence = sequence;
            this.task = task;
        }

        @Override
        public int compareTo(ScheduledEntry other) {
            int cmp = Long.compare(this.dueNanos, other.dueNanos);
            return cmp != 0 ? cmp : Long.compare(this.sequence, other.sequence);
        }
    }
}
