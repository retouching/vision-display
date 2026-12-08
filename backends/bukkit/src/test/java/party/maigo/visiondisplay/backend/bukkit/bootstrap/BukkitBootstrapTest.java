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

package party.maigo.visiondisplay.backend.bukkit.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.util.PEVersion;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.LongConsumer;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.backend.bukkit.schedule.BukkitTaskScheduler;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

final class BukkitBootstrapTest {
    private static final System.Logger LOGGER = System.getLogger("test");

    @Test
    void picksBukkitTaskSchedulerWhenRegionSchedulersAreAbsent() {
        Plugin plugin = fakePlugin();

        TaskScheduler scheduler = BukkitBootstrap.pickScheduler(
                plugin,
                LOGGER,
                BukkitBootstrapTest.class.getClassLoader(),
                ignored -> false,
                ignored -> Optional.empty());

        assertThat(scheduler).isInstanceOf(BukkitTaskScheduler.class);
    }

    @Test
    void picksServiceLoaderProviderWhenRegionSchedulersArePresent() {
        Plugin plugin = fakePlugin();
        var regionScheduler = new FakeTaskScheduler();

        TaskScheduler scheduler = BukkitBootstrap.pickScheduler(
                plugin,
                LOGGER,
                BukkitBootstrapTest.class.getClassLoader(),
                ignored -> true,
                ignored -> Optional.of((ignoredPlugin, ignoredLogger) -> regionScheduler));

        assertThat(scheduler).isSameAs(regionScheduler);
    }

    @Test
    void failsStartupWhenRegionSchedulersArePresentWithoutPaperBackendProvider() {
        Plugin plugin = fakePlugin();

        assertThatThrownBy(() -> BukkitBootstrap.pickScheduler(
                        plugin,
                        LOGGER,
                        BukkitBootstrapTest.class.getClassLoader(),
                        ignored -> true,
                        ignored -> Optional.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Paper backend missing");
    }

    @Test
    void rollsBackAlreadyStartedStepsInReverseOrderWithSharedDeadline() {
        List<String> events = new ArrayList<>();
        List<Long> deadlines = new ArrayList<>();
        Deque<LongConsumer> stops = new ArrayDeque<>();
        var ticker = new ManualTicker();

        assertThatThrownBy(() -> BukkitBootstrap.runWithRollback(stops, ticker, LOGGER, () -> {
                    events.add("start-1");
                    stops.addFirst(deadline -> {
                        events.add("stop-1");
                        deadlines.add(deadline);
                    });

                    events.add("start-2");
                    stops.addFirst(deadline -> {
                        events.add("stop-2");
                        deadlines.add(deadline);
                    });

                    events.add("start-3-fails");
                    throw new IllegalStateException("boom");
                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");

        assertThat(events).containsExactly("start-1", "start-2", "start-3-fails", "stop-2", "stop-1");
        assertThat(deadlines).containsExactly(Engine.SHUTDOWN_WAIT.toNanos(), Engine.SHUTDOWN_WAIT.toNanos());
    }

    @Test
    void doesNotCatchErrorDuringStartup() {
        List<String> events = new ArrayList<>();
        Deque<LongConsumer> stops = new ArrayDeque<>();
        stops.addFirst(ignored -> events.add("should-not-run"));

        assertThatThrownBy(() -> BukkitBootstrap.runWithRollback(stops, new ManualTicker(), LOGGER, () -> {
                    throw new AssertionError("fatal jvm error");
                }))
                .isInstanceOf(AssertionError.class);

        assertThat(events).isEmpty();
    }

    @Test
    void runsAllStopStepsInReverseOrderWithSharedDeadlineEvenWhenOneThrows() {
        List<String> executed = new ArrayList<>();
        List<Long> deadlines = new ArrayList<>();
        List<LongConsumer> stops = List.of(
                deadline -> {
                    executed.add("stop-3");
                    deadlines.add(deadline);
                    throw new IllegalStateException("stop failure");
                },
                deadline -> {
                    executed.add("stop-2");
                    deadlines.add(deadline);
                },
                deadline -> {
                    executed.add("stop-1");
                    deadlines.add(deadline);
                });

        BukkitBootstrap.runStops(stops, 42_000L, LOGGER);

        assertThat(executed).containsExactly("stop-3", "stop-2", "stop-1");
        assertThat(deadlines).containsExactly(42_000L, 42_000L, 42_000L);
    }

    @Test
    void verifiesMinimumPacketEventsVersion() {
        BukkitBootstrap.requirePacketEventsVersion(new PEVersion(2, 14, 0));
        BukkitBootstrap.requirePacketEventsVersion(new PEVersion(2, 15, 0));

        assertThatThrownBy(() -> BukkitBootstrap.requirePacketEventsVersion(new PEVersion(2, 13, 9)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2.14.0");
    }

    @Test
    void namesBothServerVersionAndPacketEventsVersionWhenServerIsUnsupported() {
        assertThatThrownBy(() -> BukkitBootstrap.resolveRunningVersion(
                        ServerVersion.ERROR, "git-Paper-999 (MC: 99.0)", new PEVersion(2, 14, 0)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2.14.0")
                .hasMessageContaining("git-Paper-999 (MC: 99.0)");
    }

    private static Plugin fakePlugin() {
        return (Plugin) java.lang.reflect.Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[] {Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "VisionDisplay";
                    case "isEnabled" -> true;
                    case "equals" -> args[0] instanceof Plugin other && "VisionDisplay".equals(other.getName());
                    case "hashCode" -> "VisionDisplay".hashCode();
                    case "toString" -> "FakePlugin";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
