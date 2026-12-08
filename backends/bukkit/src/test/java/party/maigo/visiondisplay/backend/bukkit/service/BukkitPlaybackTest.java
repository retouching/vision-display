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

package party.maigo.visiondisplay.backend.bukkit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.bukkit.event.Event;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.event.PlaybackEndEvent;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.backend.bukkit.event.BukkitEvents;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTracker;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.format.VfWriter;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.VideoResolver;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.core.viewer.PlayerSnapshot;

final class BukkitPlaybackTest {
    private static final System.Logger LOGGER = System.getLogger("BukkitPlaybackTest");
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();

    @Test
    void reflectsLivePlaybackStatePositionDurationSeekLoopingAndFiresEndEvent(@TempDir Path tempDir)
            throws IOException {
        Path vfFile = tempDir.resolve("clip.vf");
        try (var writer = new VfWriter(vfFile, 1, 1, 20, 1, PALETTE, false, 2)) {
            writer.writeFrame(FrameFixtures.solid(1, (byte) 4), false);
            writer.writeFrame(FrameFixtures.solid(1, (byte) 8), false);
            writer.writeFrame(FrameFixtures.solid(1, (byte) 12), false);
            writer.finish();
        }

        var ticker = new ManualTicker();
        List<Event> fired = new CopyOnWriteArrayList<>();
        var events = new BukkitEvents(fired::add, () -> true, ignored -> true, 64, ticker, LOGGER);
        events.start();
        var transport = new FakeTransport();
        var scheduler = new FakeTaskScheduler();
        var engine = new Engine(EngineSettings.defaults(), PALETTE, transport, scheduler, ticker, events, LOGGER);
        var videoResolver = new VideoResolver(ticker, LOGGER, Runnable::run);
        engine.resolvers().register(videoResolver);

        var entityIds = new AtomicInteger(100);
        var tracker = new PlayerTracker(engine, scheduler);
        var service = new BukkitScreenService(engine, events, tracker, Runnable::run, count -> {
            int[] ids = new int[count];
            for (int i = 0; i < count; i++) {
                ids[i] = entityIds.getAndIncrement();
            }
            return ids;
        });

        try {
            UUID worldId = UUID.randomUUID();
            var geometry = new ScreenGeometry(worldId, 0, 64, 0, ScreenFacing.NORTH, 1, 1);
            Screen screen = service.create(
                    fakePlugin("ClipPlugin"),
                    ScreenSpec.builder("clip", geometry).build());
            Playback playback = screen.playback();

            // Before any animated source, state is STOPPED and duration is ZERO.
            assertThat(playback.state()).isEqualTo(PlaybackState.STOPPED);
            assertThat(playback.duration()).isEqualTo(Duration.ZERO);
            assertThat(playback.position()).isEqualTo(Duration.ZERO);

            // Add a viewer so the group actively plays.
            UUID viewer = UUID.randomUUID();
            screen.setSource(ContentSource.video(vfFile));
            engine.onPlayerSample(new PlayerSnapshot(viewer, "Alice", worldId, 0.5, 64.5, -4.0));

            awaitCondition(() -> playback.state() == PlaybackState.PLAYING);
            assertThat(playback.duration()).isEqualTo(Duration.ofMillis(150));
            assertThat(playback.isLooping()).isFalse();

            playback.pause();
            awaitCondition(() -> playback.state() == PlaybackState.PAUSED);

            playback.seek(Duration.ofMillis(100));
            awaitCondition(() -> playback.position().equals(Duration.ofMillis(100)));

            // Seeking beyond duration clamps to duration.
            playback.seek(Duration.ofSeconds(10));
            awaitCondition(() -> playback.position().equals(Duration.ofMillis(150)));

            playback.seek(Duration.ZERO);
            playback.play();
            awaitCondition(() -> playback.state() == PlaybackState.PLAYING);

            // Advance past the 150ms duration and tick so PlaybackEndEvent fires.
            ticker.advance(Duration.ofMillis(200));
            engine.start();
            awaitCondition(() -> fired.stream().anyMatch(e -> e instanceof PlaybackEndEvent));
            assertThat(playback.state()).isEqualTo(PlaybackState.STOPPED);

            screen.remove();
            assertThatThrownBy(playback::play).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(playback::pause).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> playback.seek(Duration.ZERO)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> playback.setLooping(true)).isInstanceOf(IllegalStateException.class);
        } finally {
            engine.stop();
            videoResolver.stop();
            events.stop(ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos());
        }
    }

    private static void awaitCondition(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met before timeout");
            }
            Thread.onSpinWait();
        }
    }

    private static Plugin fakePlugin(String name) {
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[] {Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "isEnabled" -> true;
                    case "toString" -> "FakePlugin[" + name + "]";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> args[0] instanceof Plugin other && name.equals(other.getName());
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
