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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.PlayerView;

final class BukkitTaskSchedulerTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @Test
    void catchesAndLogsRuntimeExceptionsInScheduledTasks() {
        var tasks = new ArrayList<Runnable>();
        var logger = new RecordingLogger();
        Plugin plugin = fakePlugin(tasks, new AtomicReference<>());
        var scheduler = new BukkitTaskScheduler(plugin, logger);

        scheduler.runGlobal(() -> {
            throw new IllegalStateException("global boom");
        });
        scheduler.runGlobalRepeating(
                () -> {
                    throw new IllegalStateException("repeating boom");
                },
                5L);

        for (Runnable task : tasks) {
            task.run();
        }

        assertThat(logger.warnings()).isEqualTo(2);
    }

    @Test
    void samplesOnlinePlayerAndRetiresOnceWhenPlayerLeaves() {
        var tasks = new ArrayList<Runnable>();
        var online = new AtomicBoolean(true);
        var playerRef = new AtomicReference<@Nullable Player>(fakePlayer(online));
        var logger = new RecordingLogger();
        Plugin plugin = fakePlugin(tasks, playerRef);
        var scheduler = new BukkitTaskScheduler(plugin, logger);

        var samples = new ArrayList<PlayerView>();
        var retiredCount = new AtomicInteger();

        Cancellable handle =
                scheduler.runForPlayerRepeating(PLAYER_ID, samples::add, retiredCount::incrementAndGet, 4L);

        tasks.getFirst().run();
        assertThat(samples).containsExactly(new PlayerView(PLAYER_ID, "Alice", WORLD_ID, 12.5, 64.0, -3.5));
        assertThat(retiredCount.get()).isZero();

        online.set(false);
        tasks.getFirst().run();
        tasks.getFirst().run();

        assertThat(retiredCount.get()).isEqualTo(1);
        handle.cancel();
    }

    @Test
    void doesNotInvokeOnRetiredAfterExplicitCancellation() {
        var tasks = new ArrayList<Runnable>();
        var playerRef = new AtomicReference<@Nullable Player>(null);
        Plugin plugin = fakePlugin(tasks, playerRef);
        var scheduler = new BukkitTaskScheduler(plugin, new RecordingLogger());
        var retiredCount = new AtomicInteger();

        Cancellable handle =
                scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, retiredCount::incrementAndGet, 4L);
        handle.cancel();
        tasks.getFirst().run();

        assertThat(retiredCount.get()).isZero();
    }

    @Test
    void refusesNonPositivePeriod() {
        var scheduler =
                new BukkitTaskScheduler(fakePlugin(new ArrayList<>(), new AtomicReference<>()), new RecordingLogger());

        assertThatThrownBy(() -> scheduler.runGlobalRepeating(() -> {}, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, () -> {}, 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Plugin fakePlugin(List<Runnable> scheduled, AtomicReference<@Nullable Player> playerRef) {
        BukkitScheduler bukkitScheduler = (BukkitScheduler) Proxy.newProxyInstance(
                BukkitScheduler.class.getClassLoader(),
                new Class<?>[] {BukkitScheduler.class},
                (proxy, method, args) -> {
                    if ("runTask".equals(method.getName()) || "runTaskTimer".equals(method.getName())) {
                        scheduled.add((Runnable) args[1]);
                        return fakeTask();
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        Server server = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(),
                new Class<?>[] {Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getScheduler" -> bukkitScheduler;
                    case "getPlayer" -> PLAYER_ID.equals(args[0]) ? playerRef.get() : null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[] {Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getServer" -> server;
                    case "getName" -> "VisionDisplay";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static BukkitTask fakeTask() {
        var cancelled = new AtomicBoolean();
        return (BukkitTask) Proxy.newProxyInstance(
                BukkitTask.class.getClassLoader(),
                new Class<?>[] {BukkitTask.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "cancel" -> {
                        cancelled.set(true);
                        yield null;
                    }
                    case "isCancelled" -> cancelled.get();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Player fakePlayer(AtomicBoolean online) {
        World world = (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[] {World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUID" -> WORLD_ID;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        Location location = new Location(world, 12.5, 64.0, -3.5);

        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[] {Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isOnline" -> online.get();
                    case "getName" -> "Alice";
                    case "getLocation" -> location;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class RecordingLogger implements System.Logger {
        private final List<Level> levels = new CopyOnWriteArrayList<>();

        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            levels.add(level);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            levels.add(level);
        }

        private long warnings() {
            return levels.stream().filter(level -> level == Level.WARNING).count();
        }
    }
}
