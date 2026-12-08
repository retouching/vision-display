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

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.engine.RecordingEngineListener;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.schedule.PlayerView;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.core.viewer.ViewerCuller;

final class PlayerTrackerTest {
    private static final UUID WORLD_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID WORLD_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000099");

    private @Nullable Engine engine;

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.stop();
        }
    }

    @Test
    void doesNotScheduleSamplingForAPlayerInAWorldWithoutScreens() {
        var scheduler = new FakeTaskScheduler();
        engine = createEngine(scheduler, new FakeTransport());
        var tracker = new PlayerTracker(engine, scheduler);

        tracker.onPlayerJoin(PLAYER_ID, WORLD_A);

        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isZero();
    }

    @Test
    void switchesBetweenNearAndFarCadenceBasedOnDistance() {
        var scheduler = new FakeTaskScheduler();
        engine = createEngine(scheduler, new FakeTransport());
        var tracker = new PlayerTracker(engine, scheduler);
        ScreenLayout layout = addScreen(engine, tracker, WORLD_A, 32, 24);

        tracker.onPlayerJoin(PLAYER_ID, WORLD_A);
        assertThat(scheduler.activePlayerTaskPeriods(PLAYER_ID)).containsExactly(ViewerCuller.NEAR_SAMPLE_TICKS);

        scheduler.deliverSample(new PlayerView(PLAYER_ID, "Alice", WORLD_A, 0.5, 64.5, 100.0));
        assertThat(scheduler.activePlayerTaskPeriods(PLAYER_ID)).containsExactly(ViewerCuller.FAR_SAMPLE_TICKS);

        scheduler.deliverSample(new PlayerView(PLAYER_ID, "Alice", WORLD_A, 0.5, 64.5, 10.0));
        assertThat(scheduler.activePlayerTaskPeriods(PLAYER_ID)).containsExactly(ViewerCuller.NEAR_SAMPLE_TICKS);
        assertThat(layout.mapCount()).isEqualTo(1);
    }

    @Test
    void startsAndStopsSamplingWhenScreensAreAddedAndRemoved() {
        var scheduler = new FakeTaskScheduler();
        engine = createEngine(scheduler, new FakeTransport());
        var tracker = new PlayerTracker(engine, scheduler);

        tracker.onPlayerJoin(PLAYER_ID, WORLD_A);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isZero();

        addScreen(engine, tracker, WORLD_A, 32, 24);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isEqualTo(1);

        tracker.onScreenRemoved("screen1");
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isZero();
    }

    @Test
    void handlesRespawnNotedTwiceWithoutErrorAndRespawnsFramesOnNextSample() {
        var scheduler = new FakeTaskScheduler();
        var transport = new FakeTransport();
        Engine startedEngine = createEngine(scheduler, transport);
        engine = startedEngine;
        var tracker = new PlayerTracker(startedEngine, scheduler);
        addScreen(startedEngine, tracker, WORLD_A, 32, 24);

        tracker.onPlayerJoin(PLAYER_ID, WORLD_A);
        scheduler.deliverSample(new PlayerView(PLAYER_ID, "Alice", WORLD_A, 0.5, 64.5, 5.0));
        waitUntil(() -> transport.spawnedFor(PLAYER_ID).size() == 1);

        tracker.noteRespawn(PLAYER_ID);
        tracker.noteRespawn(PLAYER_ID);
        scheduler.deliverSample(new PlayerView(PLAYER_ID, "Alice", WORLD_A, 0.5, 64.5, 5.0));
        waitUntil(() -> startedEngine.stats("screen1").activeViewers() == 0);

        scheduler.deliverSample(new PlayerView(PLAYER_ID, "Alice", WORLD_A, 0.5, 64.5, 5.0));
        waitUntil(() -> transport.spawnedFor(PLAYER_ID).size() == 2);

        assertThat(transport.spawnedFor(PLAYER_ID)).hasSize(2);
        assertThat(transport.destroyedFor(PLAYER_ID)).isEmpty();
    }

    @Test
    void cancelsTaskAndClearsStateOnQuitAndWorldChange() {
        var scheduler = new FakeTaskScheduler();
        engine = createEngine(scheduler, new FakeTransport());
        var tracker = new PlayerTracker(engine, scheduler);
        addScreen(engine, tracker, WORLD_A, 32, 24);

        tracker.onPlayerJoin(PLAYER_ID, WORLD_A);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isEqualTo(1);

        tracker.onPlayerWorldChange(PLAYER_ID, WORLD_B);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isZero();

        tracker.onPlayerWorldChange(PLAYER_ID, WORLD_A);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isEqualTo(1);

        tracker.onPlayerQuit(PLAYER_ID);
        assertThat(scheduler.activePlayerTaskCount(PLAYER_ID)).isZero();
        assertThat(engine.isPlayerTracked(PLAYER_ID)).isFalse();
    }

    private static Engine createEngine(FakeTaskScheduler scheduler, FakeTransport transport) {
        var engine = new Engine(
                EngineSettings.defaults(),
                CoreMapPalette.minecraft1_21(),
                transport,
                scheduler,
                new ManualTicker(),
                new RecordingEngineListener(),
                System.getLogger("test"));
        engine.resolvers().register(new StaticResolver());
        return engine;
    }

    private static ScreenLayout addScreen(
            Engine engine, PlayerTracker tracker, UUID worldId, int viewDistance, int updateDistance) {
        ScreenSpec spec = ScreenSpec.builder("screen1", new ScreenGeometry(worldId, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .viewDistance(viewDistance)
                .updateDistance(updateDistance)
                .initialSource(ContentSource.image(Path.of("sample.png"), RenderOptions.defaults()))
                .build();
        ScreenLayout layout = engine.createScreen("TestPlugin", spec, 100);
        tracker.onScreenAdded("screen1", layout, viewDistance);
        return layout;
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    private static final class StaticResolver implements SourceResolver {
        @Override
        public boolean supports(ContentSource source) {
            return true;
        }

        @Override
        public java.util.concurrent.CompletableFuture<FrameProvider> resolve(
                ContentSource source, SourceContext context) {
            FrameProvider provider = new PushedFrameProvider() {
                @Override
                public void start(FrameReceiver receiver) {
                    receiver.submit(new IndexedFrame(
                            context.layout().columns(),
                            context.layout().rows(),
                            FrameFixtures.solid(context.layout().mapCount(), (byte) 4)));
                }

                @Override
                public void close() {}
            };
            return java.util.concurrent.CompletableFuture.completedFuture(provider);
        }
    }
}
