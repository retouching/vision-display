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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.backend.bukkit.bootstrap.TaskSchedulerProvider;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.PlayerView;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

final class PaperTaskSchedulerProviderTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @Test
    void discoversPaperTaskSchedulerProviderThroughServiceLoader() {
        var harness = new SchedulerHarness();
        var logger = new RecordingLogger();

        TaskSchedulerProvider provider = ServiceLoader.load(
                        TaskSchedulerProvider.class, PaperTaskSchedulerProvider.class.getClassLoader())
                .findFirst()
                .orElseThrow();
        TaskScheduler scheduler = provider.create(harness.plugin(), logger);

        assertThat(provider).isInstanceOf(PaperTaskSchedulerProvider.class);
        assertThat(scheduler).isInstanceOf(RegionTaskScheduler.class);
    }

    @Test
    void routesGlobalTasksToGlobalRegionScheduler() {
        var harness = new SchedulerHarness();
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());
        var oneShotRuns = new AtomicInteger();
        var repeatingRuns = new AtomicInteger();

        scheduler.runGlobal(oneShotRuns::incrementAndGet);
        Cancellable handle = scheduler.runGlobalRepeating(repeatingRuns::incrementAndGet, 7L);

        assertThat(harness.globalOneShots).hasSize(1);
        assertThat(harness.globalRepeating).hasSize(1);
        assertThat(harness.globalRepeating.getFirst().initialDelayTicks()).isGreaterThanOrEqualTo(1L);
        assertThat(harness.globalRepeating.getFirst().periodTicks()).isEqualTo(7L);

        harness.globalOneShots.getFirst().run();
        harness.globalRepeating.getFirst().tick();
        handle.cancel();

        assertThat(oneShotRuns.get()).isEqualTo(1);
        assertThat(repeatingRuns.get()).isEqualTo(1);
        assertThat(harness.globalRepeating.getFirst().isCancelled()).isTrue();
    }

    @Test
    void routesOneShotPlayerTaskToEntitySchedulerAndSkipsOfflinePlayer() {
        var harness = new SchedulerHarness();
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());
        var runs = new AtomicInteger();

        scheduler.runForPlayer(PLAYER_ID, runs::incrementAndGet);
        assertThat(harness.entityOneShots).isEmpty();

        harness.setPlayerOnline(true);
        scheduler.runForPlayer(PLAYER_ID, runs::incrementAndGet);
        assertThat(harness.entityOneShots).hasSize(1);

        harness.entityOneShots.getFirst().tick();

        assertThat(runs.get()).isEqualTo(1);
    }

    @Test
    void samplesOnlinePlayerOnEntitySchedulerAndRetiresOnceOnEntityRetirement() {
        var harness = new SchedulerHarness();
        harness.setPlayerOnline(true);
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());
        var samples = new ArrayList<PlayerView>();
        var retiredCount = new AtomicInteger();

        Cancellable handle =
                scheduler.runForPlayerRepeating(PLAYER_ID, samples::add, retiredCount::incrementAndGet, 4L);

        assertThat(harness.entityRepeating).hasSize(1);
        ScheduledEntityTask scheduled = harness.entityRepeating.getFirst();
        assertThat(scheduled.initialDelayTicks()).isGreaterThanOrEqualTo(1L);
        assertThat(scheduled.periodTicks()).isEqualTo(4L);

        scheduled.tick();
        assertThat(samples).containsExactly(new PlayerView(PLAYER_ID, "Alice", WORLD_ID, 12.5, 64.0, -3.5));
        assertThat(retiredCount.get()).isZero();

        scheduled.retire();
        scheduled.retire();
        scheduled.tick();
        handle.cancel();

        assertThat(retiredCount.get()).isEqualTo(1);
        assertThat(scheduled.isCancelled()).isTrue();
    }

    @Test
    void doesNotInvokeOnRetiredAfterExplicitCancellation() {
        var harness = new SchedulerHarness();
        harness.setPlayerOnline(true);
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());
        var retiredCount = new AtomicInteger();

        Cancellable handle =
                scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, retiredCount::incrementAndGet, 4L);
        handle.cancel();

        ScheduledEntityTask scheduled = harness.entityRepeating.getFirst();
        scheduled.retire();
        scheduled.tick();

        assertThat(retiredCount.get()).isZero();
        assertThat(scheduled.isCancelled()).isTrue();
    }

    @Test
    void retiresViaGlobalSchedulerWhenPlayerIsOfflineOrEntityAlreadyRetired() {
        var harness = new SchedulerHarness();
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());
        var offlineRetired = new AtomicInteger();

        scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, offlineRetired::incrementAndGet, 4L);
        assertThat(harness.globalOneShots).hasSize(1);
        harness.globalOneShots.getFirst().run();

        assertThat(offlineRetired.get()).isEqualTo(1);

        harness.setPlayerOnline(true);
        harness.rejectEntityScheduling.set(true);
        var cancelledRetired = new AtomicInteger();

        Cancellable handle =
                scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, cancelledRetired::incrementAndGet, 4L);
        handle.cancel();
        harness.globalOneShots.get(1).run();

        assertThat(cancelledRetired.get()).isZero();
    }

    @Test
    void catchesAndLogsRuntimeExceptionsInAllScheduledTasks() {
        var harness = new SchedulerHarness();
        harness.setPlayerOnline(true);
        var logger = new RecordingLogger();
        var scheduler = new RegionTaskScheduler(harness.plugin(), logger);

        scheduler.runGlobal(() -> {
            throw new IllegalStateException("global boom");
        });
        scheduler.runGlobalRepeating(
                () -> {
                    throw new IllegalStateException("global repeating boom");
                },
                5L);
        scheduler.runForPlayer(PLAYER_ID, () -> {
            throw new IllegalStateException("player boom");
        });
        scheduler.runForPlayerRepeating(
                PLAYER_ID,
                ignored -> {
                    throw new IllegalStateException("sample boom");
                },
                () -> {
                    throw new IllegalStateException("retired boom");
                },
                5L);

        harness.globalOneShots.getFirst().run();
        harness.globalRepeating.getFirst().tick();
        harness.entityOneShots.getFirst().tick();
        harness.entityRepeating.getFirst().tick();
        harness.entityRepeating.getFirst().retire();

        assertThat(logger.warnings()).isEqualTo(5);
    }

    @Test
    void refusesNonPositivePeriod() {
        var harness = new SchedulerHarness();
        var scheduler = new RegionTaskScheduler(harness.plugin(), new RecordingLogger());

        assertThatThrownBy(() -> scheduler.runGlobalRepeating(() -> {}, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scheduler.runForPlayerRepeating(PLAYER_ID, ignored -> {}, () -> {}, 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final class SchedulerHarness {
        private final List<Runnable> globalOneShots = new ArrayList<>();
        private final List<ScheduledGlobalTask> globalRepeating = new ArrayList<>();
        private final List<ScheduledEntityTask> entityOneShots = new ArrayList<>();
        private final List<ScheduledEntityTask> entityRepeating = new ArrayList<>();
        private final AtomicBoolean online = new AtomicBoolean();
        private final AtomicBoolean rejectEntityScheduling = new AtomicBoolean();
        private final AtomicReference<@Nullable Player> playerRef = new AtomicReference<>();
        private final Plugin plugin;

        private SchedulerHarness() {
            GlobalRegionScheduler globalScheduler = (GlobalRegionScheduler) Proxy.newProxyInstance(
                    GlobalRegionScheduler.class.getClassLoader(),
                    new Class<?>[] {GlobalRegionScheduler.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "execute" -> {
                            globalOneShots.add((Runnable) args[1]);
                            yield null;
                        }
                        case "runAtFixedRate" -> {
                            @SuppressWarnings("unchecked") // Paper API signature is Consumer<ScheduledTask>
                            var consumer = (Consumer<ScheduledTask>) args[1];
                            long initialDelay = (Long) args[2];
                            long period = (Long) args[3];
                            var scheduled = new ScheduledGlobalTask(consumer, initialDelay, period);
                            globalRepeating.add(scheduled);
                            yield scheduled.handle();
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            Server server = (Server) Proxy.newProxyInstance(
                    Server.class.getClassLoader(),
                    new Class<?>[] {Server.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getGlobalRegionScheduler" -> globalScheduler;
                        case "getPlayer" -> PLAYER_ID.equals(args[0]) ? playerRef.get() : null;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            this.plugin = (Plugin) Proxy.newProxyInstance(
                    Plugin.class.getClassLoader(),
                    new Class<?>[] {Plugin.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getServer" -> server;
                        case "getName" -> "VisionDisplay";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private Plugin plugin() {
            return plugin;
        }

        private void setPlayerOnline(boolean isOnline) {
            online.set(isOnline);
            playerRef.set(isOnline ? fakePlayer() : null);
        }

        private Player fakePlayer() {
            World world = (World) Proxy.newProxyInstance(
                    World.class.getClassLoader(),
                    new Class<?>[] {World.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getUID" -> WORLD_ID;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            Location location = new Location(world, 12.5, 64.0, -3.5);

            EntityScheduler entityScheduler = (EntityScheduler) Proxy.newProxyInstance(
                    EntityScheduler.class.getClassLoader(),
                    new Class<?>[] {EntityScheduler.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "run" -> {
                            if (rejectEntityScheduling.get()) {
                                yield null;
                            }
                            @SuppressWarnings("unchecked") // Paper API signature is Consumer<ScheduledTask>
                            var consumer = (Consumer<ScheduledTask>) args[1];
                            var retired = (@Nullable Runnable) args[2];
                            var scheduled = new ScheduledEntityTask(consumer, retired, 0L, 0L);
                            entityOneShots.add(scheduled);
                            yield scheduled.handle();
                        }
                        case "runAtFixedRate" -> {
                            if (rejectEntityScheduling.get()) {
                                yield null;
                            }
                            @SuppressWarnings("unchecked") // Paper API signature is Consumer<ScheduledTask>
                            var consumer = (Consumer<ScheduledTask>) args[1];
                            var retired = (@Nullable Runnable) args[2];
                            long initialDelay = (Long) args[3];
                            long period = (Long) args[4];
                            var scheduled = new ScheduledEntityTask(consumer, retired, initialDelay, period);
                            entityRepeating.add(scheduled);
                            yield scheduled.handle();
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            return (Player) Proxy.newProxyInstance(
                    Player.class.getClassLoader(),
                    new Class<?>[] {Player.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isOnline" -> online.get();
                        case "getName" -> "Alice";
                        case "getLocation" -> location;
                        case "getScheduler" -> entityScheduler;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static final class ScheduledGlobalTask {
        private final Consumer<ScheduledTask> consumer;
        private final long initialDelayTicks;
        private final long periodTicks;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final ScheduledTask handle;

        private ScheduledGlobalTask(Consumer<ScheduledTask> consumer, long initialDelayTicks, long periodTicks) {
            this.consumer = consumer;
            this.initialDelayTicks = initialDelayTicks;
            this.periodTicks = periodTicks;
            this.handle = fakeScheduledTask(cancelled);
        }

        private long initialDelayTicks() {
            return initialDelayTicks;
        }

        private long periodTicks() {
            return periodTicks;
        }

        private boolean isCancelled() {
            return cancelled.get();
        }

        private ScheduledTask handle() {
            return handle;
        }

        private void tick() {
            consumer.accept(handle);
        }
    }

    private static final class ScheduledEntityTask {
        private final Consumer<ScheduledTask> consumer;
        private final @Nullable Runnable retired;
        private final long initialDelayTicks;
        private final long periodTicks;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final ScheduledTask handle;

        private ScheduledEntityTask(
                Consumer<ScheduledTask> consumer,
                @Nullable Runnable retired,
                long initialDelayTicks,
                long periodTicks) {
            this.consumer = consumer;
            this.retired = retired;
            this.initialDelayTicks = initialDelayTicks;
            this.periodTicks = periodTicks;
            this.handle = fakeScheduledTask(cancelled);
        }

        private long initialDelayTicks() {
            return initialDelayTicks;
        }

        private long periodTicks() {
            return periodTicks;
        }

        private boolean isCancelled() {
            return cancelled.get();
        }

        private ScheduledTask handle() {
            return handle;
        }

        private void tick() {
            consumer.accept(handle);
        }

        private void retire() {
            if (retired != null) {
                retired.run();
            }
        }
    }

    private static ScheduledTask fakeScheduledTask(AtomicBoolean cancelled) {
        return (ScheduledTask) Proxy.newProxyInstance(
                ScheduledTask.class.getClassLoader(),
                new Class<?>[] {ScheduledTask.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "cancel" -> {
                        boolean first = cancelled.compareAndSet(false, true);
                        yield first
                                ? ScheduledTask.CancelledState.CANCELLED_BY_CALLER
                                : ScheduledTask.CancelledState.CANCELLED_ALREADY;
                    }
                    case "isCancelled" -> cancelled.get();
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
