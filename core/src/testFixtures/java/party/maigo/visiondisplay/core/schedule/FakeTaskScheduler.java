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

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * In-memory fake of {@link TaskScheduler} that queues tasks and runs them only when the test asks.
 *
 * <p>Thread-safe: internal queues are guarded by {@link #lock}.
 */
public final class FakeTaskScheduler implements TaskScheduler {
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final Deque<Runnable> globalQueue = new ArrayDeque<>();

    @GuardedBy("lock") private final Map<UUID, Deque<Runnable>> playerQueues = new HashMap<>();

    @GuardedBy("lock") private final List<ScheduledRepeating> globalRepeating = new ArrayList<>();

    @GuardedBy("lock") private final Map<UUID, List<PlayerRepeating>> playerRepeating = new HashMap<>();

    /** Creates an empty fake task scheduler. */
    public FakeTaskScheduler() {}

    @Override
    public void runGlobal(Runnable task) {
        Objects.requireNonNull(task, "task");

        lock.lock();
        try {
            globalQueue.addLast(task);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Cancellable runGlobalRepeating(Runnable task, long periodTicks) {
        Objects.requireNonNull(task, "task");
        if (periodTicks < 1L) {
            throw new IllegalArgumentException("periodTicks must be at least 1: " + periodTicks);
        }

        var entry = new ScheduledRepeating(task, periodTicks);

        lock.lock();
        try {
            globalRepeating.add(entry);
        } finally {
            lock.unlock();
        }

        return entry::cancel;
    }

    @Override
    public void runForPlayer(UUID playerId, Runnable task) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(task, "task");

        lock.lock();
        try {
            playerQueues
                    .computeIfAbsent(playerId, ignored -> new ArrayDeque<>())
                    .addLast(task);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Cancellable runForPlayerRepeating(
            UUID playerId, Consumer<PlayerView> onSample, Runnable onRetired, long periodTicks) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(onSample, "onSample");
        Objects.requireNonNull(onRetired, "onRetired");
        if (periodTicks < 1L) {
            throw new IllegalArgumentException("periodTicks must be at least 1: " + periodTicks);
        }

        var entry = new PlayerRepeating(onSample, onRetired, periodTicks);

        lock.lock();
        try {
            playerRepeating
                    .computeIfAbsent(playerId, ignored -> new ArrayList<>())
                    .add(entry);
        } finally {
            lock.unlock();
        }

        return entry::cancel;
    }

    /** Runs all queued one-shot global tasks in FIFO order. */
    public void runPendingGlobal() {
        List<Runnable> tasks;

        lock.lock();
        try {
            tasks = List.copyOf(globalQueue);
            globalQueue.clear();
        } finally {
            lock.unlock();
        }

        for (Runnable task : tasks) {
            task.run();
        }
    }

    /**
     * Runs all queued one-shot tasks for {@code playerId} in FIFO order.
     *
     * @param playerId the player id
     */
    public void runPendingForPlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        List<Runnable> tasks;

        lock.lock();
        try {
            Deque<Runnable> queue = playerQueues.remove(playerId);
            tasks = queue == null ? List.of() : List.copyOf(queue);
        } finally {
            lock.unlock();
        }

        for (Runnable task : tasks) {
            task.run();
        }
    }

    /** Runs one tick of all active global repeating tasks. */
    public void runGlobalRepeatingOnce() {
        List<ScheduledRepeating> snapshot;

        lock.lock();
        try {
            snapshot = List.copyOf(globalRepeating);
        } finally {
            lock.unlock();
        }

        for (ScheduledRepeating entry : snapshot) {
            if (!entry.isCancelled()) {
                entry.task().run();
            }
        }
    }

    /**
     * Delivers a {@link PlayerView} sample to all active repeating tasks for {@code view.playerId()}.
     *
     * @param view the sampled player view
     */
    public void deliverSample(PlayerView view) {
        Objects.requireNonNull(view, "view");
        List<PlayerRepeating> snapshot;

        lock.lock();
        try {
            List<PlayerRepeating> list = playerRepeating.get(view.playerId());
            snapshot = list == null ? List.of() : List.copyOf(list);
        } finally {
            lock.unlock();
        }

        for (PlayerRepeating entry : snapshot) {
            if (!entry.isCancelled()) {
                entry.onSample().accept(view);
            }
        }
    }

    /**
     * Simulates entity retirement for {@code playerId}, invoking {@code onRetired} on active repeating tasks.
     *
     * @param playerId the player id
     */
    public void retirePlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        List<PlayerRepeating> snapshot;

        lock.lock();
        try {
            List<PlayerRepeating> list = playerRepeating.remove(playerId);
            snapshot = list == null ? List.of() : List.copyOf(list);
        } finally {
            lock.unlock();
        }

        for (PlayerRepeating entry : snapshot) {
            if (!entry.isCancelled()) {
                entry.cancel();
                entry.onRetired().run();
            }
        }
    }

    /**
     * Returns the number of active (non-cancelled) repeating tasks registered for {@code playerId}.
     *
     * @param playerId the player id
     * @return the active repeating task count
     */
    public int activePlayerTaskCount(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");

        lock.lock();
        try {
            List<PlayerRepeating> list = playerRepeating.get(playerId);
            if (list == null) {
                return 0;
            }

            int active = 0;
            for (PlayerRepeating entry : list) {
                if (!entry.isCancelled()) {
                    active++;
                }
            }

            return active;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the sampling periods (in ticks) of all active repeating tasks for {@code playerId}.
     *
     * @param playerId the player id
     * @return an immutable list of active task periods
     */
    public List<Long> activePlayerTaskPeriods(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");

        lock.lock();
        try {
            List<PlayerRepeating> list = playerRepeating.get(playerId);
            if (list == null) {
                return List.of();
            }

            List<Long> periods = new ArrayList<>();
            for (PlayerRepeating entry : list) {
                if (!entry.isCancelled()) {
                    periods.add(entry.periodTicks());
                }
            }

            return List.copyOf(periods);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the periods (in ticks) of all active global repeating tasks.
     *
     * @return an immutable list of active global task periods
     */
    public List<Long> activeGlobalTaskPeriods() {
        lock.lock();
        try {
            List<Long> periods = new ArrayList<>();
            for (ScheduledRepeating entry : globalRepeating) {
                if (!entry.isCancelled()) {
                    periods.add(entry.periodTicks());
                }
            }

            return List.copyOf(periods);
        } finally {
            lock.unlock();
        }
    }

    private static final class ScheduledRepeating {
        private final Runnable task;
        private final long periodTicks;
        private volatile boolean cancelled;

        private ScheduledRepeating(Runnable task, long periodTicks) {
            this.task = task;
            this.periodTicks = periodTicks;
        }

        private Runnable task() {
            return task;
        }

        private long periodTicks() {
            return periodTicks;
        }

        private boolean isCancelled() {
            return cancelled;
        }

        private void cancel() {
            cancelled = true;
        }
    }

    private static final class PlayerRepeating {
        private final Consumer<PlayerView> onSample;
        private final Runnable onRetired;
        private final long periodTicks;
        private volatile boolean cancelled;

        private PlayerRepeating(Consumer<PlayerView> onSample, Runnable onRetired, long periodTicks) {
            this.onSample = onSample;
            this.onRetired = onRetired;
            this.periodTicks = periodTicks;
        }

        private Consumer<PlayerView> onSample() {
            return onSample;
        }

        private Runnable onRetired() {
            return onRetired;
        }

        private long periodTicks() {
            return periodTicks;
        }

        private boolean isCancelled() {
            return cancelled;
        }

        private void cancel() {
            cancelled = true;
        }
    }
}
