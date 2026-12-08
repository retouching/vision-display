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

package party.maigo.visiondisplay.backend.bukkit.schedule;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.PlayerView;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

/**
 * {@link TaskScheduler} implementation for Spigot servers built on {@code org.bukkit.scheduler.BukkitScheduler} (L5).
 *
 * <p>This is the sole class in the project permitted to import {@code org.bukkit.scheduler..}. Every scheduled task
 * catches {@link RuntimeException} and logs it so no plugin exception reaches the server scheduler and repeating tasks
 * continue running.
 */
public final class BukkitTaskScheduler implements TaskScheduler {
    private final Plugin plugin;
    private final System.Logger logger;

    /**
     * Creates a scheduler bound to {@code plugin}.
     *
     * @param plugin the owning plugin
     * @param logger the injected plugin logger
     */
    public BukkitTaskScheduler(Plugin plugin, System.Logger logger) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public void runGlobal(Runnable task) {
        Objects.requireNonNull(task, "task");

        plugin.getServer().getScheduler().runTask(plugin, () -> runSafely("global task", task));
    }

    @Override
    public Cancellable runGlobalRepeating(Runnable task, long periodTicks) {
        Objects.requireNonNull(task, "task");
        requirePeriod(periodTicks);

        BukkitTask handle = plugin.getServer()
                .getScheduler()
                .runTaskTimer(plugin, () -> runSafely("global repeating task", task), 0L, periodTicks);

        return handle::cancel;
    }

    @Override
    public void runForPlayer(UUID playerId, Runnable task) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(task, "task");

        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> runSafely("player task", () -> {
                            Player player = plugin.getServer().getPlayer(playerId);
                            if (player != null && player.isOnline()) {
                                task.run();
                            }
                        }));
    }

    @Override
    public Cancellable runForPlayerRepeating(
            UUID playerId, Consumer<PlayerView> onSample, Runnable onRetired, long periodTicks) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(onSample, "onSample");
        Objects.requireNonNull(onRetired, "onRetired");
        requirePeriod(periodTicks);

        var cancelled = new AtomicBoolean();
        var handleRef = new AtomicReference<@Nullable BukkitTask>();

        BukkitTask task = plugin.getServer()
                .getScheduler()
                .runTaskTimer(
                        plugin,
                        () -> runSafely("player sampling task", () -> {
                            if (cancelled.get()) {
                                cancelTask(handleRef);
                                return;
                            }

                            Player player = plugin.getServer().getPlayer(playerId);

                            if (player == null || !player.isOnline()) {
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
                        0L,
                        periodTicks);

        handleRef.set(task);

        if (cancelled.get()) {
            cancelTask(handleRef);
        }

        return () -> {
            cancelled.set(true);
            cancelTask(handleRef);
        };
    }

    private void runSafely(String label, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "Scheduled " + label + " failed", failure);
        }
    }

    private static void cancelTask(AtomicReference<@Nullable BukkitTask> handleRef) {
        BukkitTask current = handleRef.getAndSet(null);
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
