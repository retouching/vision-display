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

package party.maigo.visiondisplay.backend.paper.schedule;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.PlayerView;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

/**
 * {@link TaskScheduler} implementation for Paper, Leaf and Folia servers built on {@code GlobalRegionScheduler} and
 * {@code EntityScheduler} (L5, P2).
 *
 * <p>Every scheduled task catches {@link RuntimeException} and logs it so no plugin exception reaches the server
 * region schedulers and repeating tasks continue running.
 */
final class RegionTaskScheduler implements TaskScheduler {
    private static final long INITIAL_DELAY_TICKS = 1L;

    private final Plugin plugin;
    private final System.Logger logger;

    /**
     * Creates a region-aware scheduler bound to {@code plugin}.
     *
     * @param plugin the owning plugin
     * @param logger the injected plugin logger
     */
    RegionTaskScheduler(Plugin plugin, System.Logger logger) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public void runGlobal(Runnable task) {
        Objects.requireNonNull(task, "task");

        plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> runSafely("global task", task));
    }

    @Override
    public Cancellable runGlobalRepeating(Runnable task, long periodTicks) {
        Objects.requireNonNull(task, "task");
        requirePeriod(periodTicks);

        ScheduledTask handle = plugin.getServer()
                .getGlobalRegionScheduler()
                .runAtFixedRate(
                        plugin, ignored -> runSafely("global repeating task", task), INITIAL_DELAY_TICKS, periodTicks);

        return handle::cancel;
    }

    @Override
    public void runForPlayer(UUID playerId, Runnable task) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(task, "task");

        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null) {
            return;
        }

        player.getScheduler()
                .run(
                        plugin,
                        ignored -> runSafely("player task", () -> {
                            if (player.isOnline()) {
                                task.run();
                            }
                        }),
                        () -> {});
    }

    @Override
    public Cancellable runForPlayerRepeating(
            UUID playerId, Consumer<PlayerView> onSample, Runnable onRetired, long periodTicks) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(onSample, "onSample");
        Objects.requireNonNull(onRetired, "onRetired");
        requirePeriod(periodTicks);

        var cancelled = new AtomicBoolean();
        Player player = plugin.getServer().getPlayer(playerId);

        if (player == null) {
            scheduleRetired(cancelled, onRetired);
            return () -> cancelled.set(true);
        }

        var handleRef = new AtomicReference<@Nullable ScheduledTask>();

        @Nullable ScheduledTask scheduled = player.getScheduler()
                .runAtFixedRate(
                        plugin,
                        ignored -> runSafely("player sampling task", () -> {
                            if (cancelled.get()) {
                                cancelTask(handleRef);
                                return;
                            }

                            if (!player.isOnline()) {
                                if (cancelled.compareAndSet(false, true)) {
                                    cancelTask(handleRef);
                                    onRetired.run();
                                }
                                return;
                            }

                            Location location = player.getLocation();
                            if (location == null) {
                                return;
                            }

                            World world = location.getWorld();
                            if (world == null) {
                                return;
                            }

                            String playerName = player.getName();
                            onSample.accept(new PlayerView(
                                    playerId,
                                    playerName != null ? playerName : "",
                                    world.getUID(),
                                    location.getX(),
                                    location.getY(),
                                    location.getZ()));
                        }),
                        () -> runSafely("player retired callback", () -> {
                            if (cancelled.compareAndSet(false, true)) {
                                cancelTask(handleRef);
                                onRetired.run();
                            }
                        }),
                        INITIAL_DELAY_TICKS,
                        periodTicks);

        if (scheduled == null) {
            scheduleRetired(cancelled, onRetired);
            return () -> cancelled.set(true);
        }

        handleRef.set(scheduled);

        if (cancelled.get()) {
            cancelTask(handleRef);
        }

        return () -> {
            cancelled.set(true);
            cancelTask(handleRef);
        };
    }

    private void scheduleRetired(AtomicBoolean cancelled, Runnable onRetired) {
        runGlobal(() -> {
            if (cancelled.compareAndSet(false, true)) {
                onRetired.run();
            }
        });
    }

    private void runSafely(String label, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "Scheduled " + label + " failed", failure);
        }
    }

    private static void cancelTask(AtomicReference<@Nullable ScheduledTask> handleRef) {
        ScheduledTask current = handleRef.getAndSet(null);
        if (current != null) {
            current.cancel();
        }
    }

    private static void requirePeriod(long periodTicks) {
        if (periodTicks < 1L) {
            throw new IllegalArgumentException("periodTicks must be at least 1: " + periodTicks);
        }
    }
}
