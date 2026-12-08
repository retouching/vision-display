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

package party.maigo.visiondisplay.backend.bukkit.tracking;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.PlayerView;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;
import party.maigo.visiondisplay.core.viewer.PlayerSnapshot;
import party.maigo.visiondisplay.core.viewer.ViewerCuller;

/**
 * Tracks online players and schedules per-player position sampling through {@link TaskScheduler} without using
 * {@code PlayerMoveEvent} (P2, P11, P20).
 *
 * <p>Players in worlds with no screens have no sampling task. Players in worlds with at least one screen sample at
 * {@link ViewerCuller#NEAR_SAMPLE_TICKS} when within {@code viewDistance + SAMPLE_MARGIN_BLOCKS} of any screen in
 * their world, and at {@link ViewerCuller#FAR_SAMPLE_TICKS} otherwise.
 *
 * <p>Thread-safe: screen bounds and player entries live in concurrent maps, per-player task transitions are guarded
 * by {@link TrackedPlayer#lock}, and {@link #noteRespawn(UUID)} is lock-free for Netty threads.
 */
public final class PlayerTracker {
    private final Engine engine;
    private final TaskScheduler scheduler;
    private final Map<String, ScreenBound> screens = new ConcurrentHashMap<>();
    private final Map<UUID, TrackedPlayer> players = new ConcurrentHashMap<>();
    private final Set<UUID> pendingRespawns = ConcurrentHashMap.newKeySet();
    private volatile boolean stopped;

    /**
     * Creates a player tracker feeding immutable snapshots into {@code engine}.
     *
     * @param engine the core engine
     * @param scheduler the server thread scheduler
     */
    public PlayerTracker(Engine engine, TaskScheduler scheduler) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    /**
     * Registers a screen so online players in its world start sampling.
     *
     * @param screenId the screen identifier
     * @param layout the screen layout
     * @param viewDistance the screen view distance in blocks
     */
    public void onScreenAdded(String screenId, ScreenLayout layout, int viewDistance) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(layout, "layout");

        UUID worldId = layout.geometry().world();
        screens.put(normalizeId(screenId), new ScreenBound(worldId, layout, viewDistance));

        if (stopped) {
            return;
        }

        for (TrackedPlayer player : players.values()) {
            player.ensureSamplingIfInWorld(worldId, this);
        }
    }

    /**
     * Unregisters a screen and stops sampling for players in its world when no screens remain there.
     *
     * @param screenId the screen identifier
     */
    public void onScreenRemoved(String screenId) {
        Objects.requireNonNull(screenId, "screenId");

        ScreenBound removed = screens.remove(normalizeId(screenId));
        if (removed == null) {
            return;
        }

        UUID worldId = removed.worldId();
        if (hasScreenInWorld(worldId)) {
            return;
        }

        for (TrackedPlayer player : players.values()) {
            player.stopSamplingIfInWorld(worldId);
        }
    }

    /**
     * Records that {@code playerId} joined in {@code worldId} and starts sampling only if {@code worldId} has a screen.
     *
     * @param playerId the player unique id
     * @param worldId the world unique id
     */
    public void onPlayerJoin(UUID playerId, UUID worldId) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(worldId, "worldId");

        if (stopped) {
            return;
        }

        TrackedPlayer tracked = players.computeIfAbsent(playerId, id -> new TrackedPlayer(id, worldId));
        tracked.switchWorld(worldId, hasScreenInWorld(worldId), this);
    }

    /**
     * Handles a player changing world: cancels existing sampling, detaches the player in the engine, and starts
     * sampling in {@code newWorldId} only if that world has a screen.
     *
     * @param playerId the player unique id
     * @param newWorldId the destination world unique id
     */
    public void onPlayerWorldChange(UUID playerId, UUID newWorldId) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(newWorldId, "newWorldId");

        pendingRespawns.remove(playerId);
        engine.onPlayerWorldChange(playerId);

        if (stopped) {
            return;
        }

        TrackedPlayer tracked = players.computeIfAbsent(playerId, id -> new TrackedPlayer(id, newWorldId));
        tracked.switchWorld(newWorldId, hasScreenInWorld(newWorldId), this);
    }

    /**
     * Handles a player quitting: cancels sampling, clears tracking state and notifies the engine (P20).
     *
     * @param playerId the player unique id
     */
    public void onPlayerQuit(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");

        pendingRespawns.remove(playerId);
        TrackedPlayer removed = players.remove(playerId);
        if (removed != null) {
            removed.stopSampling();
        }

        engine.onPlayerQuit(playerId);
    }

    /**
     * Lock-free notification from the Netty packet listener that an outbound {@code Respawn} packet was sent.
     *
     * <p>Performs no locking, no engine calls and no logging.
     *
     * @param playerId the player unique id
     */
    public void noteRespawn(UUID playerId) {
        pendingRespawns.add(playerId);
    }

    /** Stops all active sampling tasks and clears all tracking tables. */
    public void stop() {
        stopped = true;
        pendingRespawns.clear();

        for (UUID playerId : List.copyOf(players.keySet())) {
            TrackedPlayer removed = players.remove(playerId);
            if (removed != null) {
                removed.stopSampling();
            }
        }

        screens.clear();
    }

    private void onSample(TrackedPlayer tracked, PlayerView view) {
        if (stopped || !players.containsKey(tracked.playerId)) {
            return;
        }

        UUID playerId = view.playerId();
        if (pendingRespawns.remove(playerId)) {
            engine.onPlayerRespawn(playerId);
            return;
        }

        engine.onPlayerSample(PlayerSnapshot.of(view));

        long desiredPeriod = desiredPeriodTicks(view);
        tracked.adjustPeriod(desiredPeriod, this);
    }

    private void onRetired(UUID playerId) {
        TrackedPlayer removed = players.remove(playerId);
        if (removed != null) {
            removed.stopSampling();
        }

        pendingRespawns.remove(playerId);
        engine.onPlayerQuit(playerId);
    }

    private boolean hasScreenInWorld(UUID worldId) {
        for (ScreenBound bound : screens.values()) {
            if (bound.worldId().equals(worldId)) {
                return true;
            }
        }

        return false;
    }

    private long desiredPeriodTicks(PlayerView view) {
        for (ScreenBound bound : screens.values()) {
            if (!bound.worldId().equals(view.worldId())) {
                continue;
            }

            double nearRadius = (double) bound.viewDistance() + ViewerCuller.SAMPLE_MARGIN_BLOCKS;
            if (bound.layout().distanceSquaredTo(view.x(), view.y(), view.z()) <= nearRadius * nearRadius) {
                return ViewerCuller.NEAR_SAMPLE_TICKS;
            }
        }

        return ViewerCuller.FAR_SAMPLE_TICKS;
    }

    private Cancellable startSamplingTask(TrackedPlayer tracked, long periodTicks) {
        return scheduler.runForPlayerRepeating(
                tracked.playerId, view -> onSample(tracked, view), () -> onRetired(tracked.playerId), periodTicks);
    }

    private static String normalizeId(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    private record ScreenBound(UUID worldId, ScreenLayout layout, int viewDistance) {}

    /**
     * Per-player tracking state. Mutable fields {@code worldId}, {@code periodTicks} and {@code sampling} are guarded
     * by {@link #lock}.
     */
    private static final class TrackedPlayer {
        private final UUID playerId;
        private final ReentrantLock lock = new ReentrantLock();

        @GuardedBy("lock") private UUID worldId;

        @GuardedBy("lock") private long periodTicks;

        @GuardedBy("lock") private @Nullable Cancellable sampling;

        private TrackedPlayer(UUID playerId, UUID worldId) {
            this.playerId = playerId;
            this.worldId = worldId;
        }

        private void switchWorld(UUID newWorldId, boolean shouldSample, PlayerTracker tracker) {
            lock.lock();
            try {
                cancelCurrent();
                this.worldId = newWorldId;

                if (shouldSample && !tracker.stopped) {
                    schedule(ViewerCuller.NEAR_SAMPLE_TICKS, tracker);
                }
            } finally {
                lock.unlock();
            }
        }

        private void ensureSamplingIfInWorld(UUID targetWorldId, PlayerTracker tracker) {
            lock.lock();
            try {
                if (this.worldId.equals(targetWorldId) && this.sampling == null && !tracker.stopped) {
                    schedule(ViewerCuller.NEAR_SAMPLE_TICKS, tracker);
                }
            } finally {
                lock.unlock();
            }
        }

        private void stopSamplingIfInWorld(UUID targetWorldId) {
            lock.lock();
            try {
                if (this.worldId.equals(targetWorldId)) {
                    cancelCurrent();
                }
            } finally {
                lock.unlock();
            }
        }

        private void adjustPeriod(long desiredPeriod, PlayerTracker tracker) {
            lock.lock();
            try {
                if (this.sampling == null || this.periodTicks == desiredPeriod || tracker.stopped) {
                    return;
                }

                cancelCurrent();
                schedule(desiredPeriod, tracker);
            } finally {
                lock.unlock();
            }
        }

        private void stopSampling() {
            lock.lock();
            try {
                cancelCurrent();
            } finally {
                lock.unlock();
            }
        }

        @GuardedBy("lock") private void schedule(long period, PlayerTracker tracker) {
            this.periodTicks = period;
            Cancellable handle = tracker.startSamplingTask(this, period);

            if (tracker.stopped || tracker.players.get(playerId) != this) {
                this.periodTicks = 0L;
                handle.cancel();
                return;
            }

            this.sampling = handle;
        }

        @GuardedBy("lock") private void cancelCurrent() {
            Cancellable current = this.sampling;
            this.sampling = null;
            this.periodTicks = 0L;

            if (current != null) {
                current.cancel();
            }
        }
    }
}
