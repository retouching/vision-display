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

package party.maigo.visiondisplay.core.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.ImageSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlSource;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.group.TurnSampler;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PulledFrameProvider;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.core.viewer.PlayerSnapshot;

final class EngineTest {
    private static final UUID WORLD = new UUID(10L, 10L);
    private static final UUID OTHER_WORLD = new UUID(20L, 20L);
    private static final UUID PLAYER_A = new UUID(1L, 1L);
    private static final UUID PLAYER_B = new UUID(2L, 2L);
    private static final byte COLOR_A = 16;
    private static final byte COLOR_B = 32;

    @Test
    void managesViewerLifecycleAbsentActivePausedAbsent() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        registerStaticResolver(engine, COLOR_A, new AtomicInteger());

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        assertThat(transport.spawnedFor(PLAYER_A)).hasSize(1);
        assertThat(listener.enters()).hasSize(1);
        assertThat(transport.sentPatchesFor(PLAYER_A)).isNotEmpty();

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, -5.5));
        assertThat(engine.stats("main").pausedViewers()).isEqualTo(1);
        assertThat(engine.stats("main").activeViewers()).isZero();

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 100.0));

        assertThat(transport.destroyedFor(PLAYER_A)).hasSize(1);
        assertThat(listener.leaves()).hasSize(1);
    }

    @Test
    void respawningAndChangingWorldReEntersWithAllTilesDirtyWithoutDestroyingFrames() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        registerStaticResolver(engine, COLOR_A, new AtomicInteger());

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        transport.clearSent();

        engine.onPlayerRespawn(PLAYER_A);

        assertThat(transport.destroyedFor(PLAYER_A)).isEmpty();

        ticker.advance(Duration.ofMillis(100));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        assertThat(transport.spawnedFor(PLAYER_A)).hasSize(2);
        assertThat(transport.sentPatchesFor(PLAYER_A)).hasSize(1);

        transport.clearSent();
        engine.onPlayerWorldChange(PLAYER_A);
        assertThat(transport.destroyedFor(PLAYER_A)).isEmpty();
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", OTHER_WORLD, 0.5, 64.5, 10.5));
        assertThat(engine.stats("main").activeViewers()).isZero();
    }

    @Test
    void leavesNothingBehindWhenAPlayerQuits() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        registerStaticResolver(engine, COLOR_A, new AtomicInteger());

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);
        assertThat(engine.setPlayerSource("main", PLAYER_A, ContentSource.image(Path.of("custom.png"))))
                .isCompleted();
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        engine.onPlayerQuit(PLAYER_A);

        assertThat(engine.isPlayerTracked(PLAYER_A)).isFalse();
        assertThat(engine.stats("main").activeViewers()).isZero();
        assertThat(engine.stats("main").pausedViewers()).isZero();
        assertThat(listener.leaves()).hasSize(1);
        assertThat(transport.destroyedFor(PLAYER_A)).isEmpty();
    }

    @Test
    void sharesOneGroupForViewersWithSameResolvedSourceAndSeparatesPerPlayerSource() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var resolveCount = new AtomicInteger();
        registerStaticResolver(engine, COLOR_A, resolveCount);

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("shared.png")))
                        .build(),
                100);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 1.5, 64.5, 10.5));

        assertThat(resolveCount.get()).isEqualTo(1);
        assertThat(engine.stats("main").contentGroups()).isEqualTo(1);
        assertThat(engine.stats("main").activeViewers()).isEqualTo(2);

        assertThat(engine.setPlayerSource("main", PLAYER_B, ContentSource.image(Path.of("other.png"))))
                .isCompleted();

        assertThat(engine.stats("main").contentGroups()).isEqualTo(2);
        assertThat(resolveCount.get()).isEqualTo(2);
        assertThat(transport.spawnedFor(PLAYER_B)).hasSize(1);
        assertThat(listener.enters()).hasSize(2);
        assertThat(listener.leaves()).isEmpty();

        engine.clearPlayerSource("main", PLAYER_B);

        assertThat(engine.stats("main").activeViewers()).isEqualTo(2);
        assertThat(transport.spawnedFor(PLAYER_B)).hasSize(1);
        assertThat(listener.enters()).hasSize(2);
        assertThat(listener.leaves()).isEmpty();
    }

    @Test
    void deliversDistinctPixelContentToTwoViewersAndRestoresGlobalContentOnClear() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var resolveCount = new AtomicInteger();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                resolveCount.incrementAndGet();
                ImageSource image = (ImageSource) source;
                byte color = image.file().toString().contains("personal") ? COLOR_B : COLOR_A;
                return CompletableFuture.completedFuture(staticProvider(color, new AtomicInteger()));
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("global.png")))
                        .build(),
                100);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 1.5, 64.5, 10.5));

        assertThat(transport.sentPatchesFor(PLAYER_A))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_A));
        assertThat(transport.sentPatchesFor(PLAYER_B))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_A));

        transport.clearSent();
        ticker.advance(Duration.ofMillis(100));
        assertThat(engine.setPlayerSource("main", PLAYER_B, ContentSource.image(Path.of("personal.png"))))
                .isCompleted();

        assertThat(resolveCount.get()).isEqualTo(2);
        assertThat(transport.sentPatchesFor(PLAYER_A)).isEmpty();
        assertThat(transport.sentPatchesFor(PLAYER_B))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_B));
        assertThat(transport.spawnedFor(PLAYER_B)).hasSize(1);
        assertThat(transport.destroyedFor(PLAYER_B)).isEmpty();

        transport.clearSent();
        ticker.advance(Duration.ofMillis(100));
        engine.clearPlayerSource("main", PLAYER_B);

        assertThat(transport.sentPatchesFor(PLAYER_B))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_A));
        assertThat(transport.spawnedFor(PLAYER_B)).hasSize(1);
        assertThat(transport.destroyedFor(PLAYER_B)).isEmpty();
    }

    @Test
    void defersPerPlayerResolutionWhileOfflineAndPreservesOverrideAcrossQuit() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var resolveCount = new AtomicInteger();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                resolveCount.incrementAndGet();
                ImageSource image = (ImageSource) source;
                byte color = image.file().toString().contains("vip") ? COLOR_B : COLOR_A;
                return CompletableFuture.completedFuture(staticProvider(color, new AtomicInteger()));
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("global.png")))
                        .build(),
                100);
        assertThat(resolveCount.get()).isEqualTo(1);

        assertThat(engine.setPlayerSource("main", PLAYER_A, ContentSource.image(Path.of("vip.png"))))
                .isCompleted();
        assertThat(resolveCount.get()).isEqualTo(1);
        assertThat(engine.stats("main").contentGroups()).isEqualTo(1);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        assertThat(resolveCount.get()).isEqualTo(2);
        assertThat(transport.sentPatchesFor(PLAYER_A))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_B));

        engine.onPlayerQuit(PLAYER_A);
        transport.clearSent();
        ticker.advance(Duration.ofMillis(100));

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        assertThat(transport.sentPatchesFor(PLAYER_A))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_B));
    }

    @Test
    void destroysEmptyGroupAfterGraceDelay() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var settings = new EngineSettings(
                20,
                2,
                EngineSettings.DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                EngineSettings.DEFAULT_BANDWIDTH_TOTAL_BYTES,
                EngineSettings.DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                EngineSettings.DEFAULT_MAX_SCREENS,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                EngineSettings.DEFAULT_MAP_ID_START,
                Duration.ofSeconds(5));
        Engine engine = directEngine(settings, transport, ticker, listener);
        registerStaticResolver(engine, COLOR_A, new AtomicInteger());

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerQuit(PLAYER_A);

        ticker.advance(Duration.ofSeconds(4));
        engine.tickOnce();
        assertThat(engine.stats("main").contentGroups()).isEqualTo(1);

        ticker.advance(Duration.ofSeconds(2));
        engine.tickOnce();
        assertThat(engine.stats("main").contentGroups()).isZero();
    }

    @Test
    void refusesGroupCreationWhenCanvasMemoryBudgetWouldBeExceeded() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var settings = new EngineSettings(
                20,
                2,
                EngineSettings.DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                EngineSettings.DEFAULT_BANDWIDTH_TOTAL_BYTES,
                1024L * 1024L,
                EngineSettings.DEFAULT_MAX_SCREENS,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                EngineSettings.DEFAULT_MAP_ID_START,
                EngineSettings.DEFAULT_GROUP_GRACE);
        Engine engine = directEngine(settings, transport, ticker, listener);
        registerStaticResolver(engine, COLOR_A, new AtomicInteger());

        engine.createScreen("owner", ScreenSpec.builder("big", geometry(16, 9)).build(), 100);

        assertThatThrownBy(() -> engine.setGlobalSource("big", ContentSource.image(Path.of("a.png"))))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void stopsClockAndBroadcastThreadsCleanlyWithNoRemainingVisionDisplayThreads() {
        var transport = new FakeTransport();
        var scheduler = new FakeTaskScheduler();
        var listener = new RecordingEngineListener();
        var engine = new Engine(
                EngineSettings.defaults(),
                CoreMapPalette.minecraft1_21(),
                transport,
                scheduler,
                System::nanoTime,
                listener,
                noopLogger());

        var providerClosed = new AtomicInteger();
        engine.start();
        registerStaticResolver(engine, COLOR_B, new AtomicInteger(), providerClosed);
        engine.createScreen(
                "owner",
                ScreenSpec.builder("live", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        engine.stop();

        assertThat(providerClosed.get()).isEqualTo(1);
        List<String> remaining = Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .map(Thread::getName)
                .filter(name -> name.startsWith("VisionDisplay-"))
                .toList();
        assertThat(remaining).isEmpty();
    }

    @Test
    void rejectsEngineSettingsBeyondHardCeilings() {
        assertThatThrownBy(() -> new EngineSettings(
                        21,
                        2,
                        EngineSettings.DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                        EngineSettings.DEFAULT_BANDWIDTH_TOTAL_BYTES,
                        EngineSettings.DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                        EngineSettings.DEFAULT_MAX_SCREENS,
                        EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                        EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                        EngineSettings.DEFAULT_MAP_ID_START,
                        EngineSettings.DEFAULT_GROUP_GRACE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Engine directEngine(
            EngineSettings settings, FakeTransport transport, ManualTicker ticker, RecordingEngineListener listener) {
        return Engine.createWithExecutor(
                settings,
                CoreMapPalette.minecraft1_21(),
                transport,
                new FakeTaskScheduler(),
                ticker,
                listener,
                noopLogger(),
                Runnable::run);
    }

    private static ScreenGeometry geometry(int columns, int rows) {
        return new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, columns, rows);
    }

    private static void registerStaticResolver(Engine engine, byte color, AtomicInteger counter) {
        registerStaticResolver(engine, color, counter, new AtomicInteger());
    }

    private static void registerStaticResolver(
            Engine engine, byte color, AtomicInteger counter, AtomicInteger closedCounter) {
        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                counter.incrementAndGet();
                int cols = context.layout().columns();
                int rows = context.layout().rows();
                var frame = new IndexedFrame(cols, rows, FrameFixtures.solid(cols * rows, color));

                return CompletableFuture.completedFuture(new PushedFrameProvider() {
                    @Override
                    public void start(FrameReceiver receiver) {
                        receiver.submit(frame);
                    }

                    @Override
                    public void close() {
                        closedCounter.incrementAndGet();
                    }
                });
            }
        });
    }

    @Test
    void dropsALateRefreshResultAndAppliesTheLatestRefresh() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var pending = new java.util.ArrayDeque<CompletableFuture<FrameProvider>>();
        var staleClosed = new AtomicInteger();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                var future = new CompletableFuture<FrameProvider>();
                pending.addLast(future);
                return future;
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        CompletableFuture<FrameProvider> initialLoad = pending.removeFirst();
        initialLoad.complete(staticProvider(COLOR_A, new AtomicInteger()));
        transport.clearSent();

        CompletableFuture<Void> firstRefresh = engine.refresh("main");
        CompletableFuture<FrameProvider> firstReload = pending.removeFirst();

        CompletableFuture<Void> secondRefresh = engine.refresh("main");
        CompletableFuture<FrameProvider> secondReload = pending.removeFirst();

        assertThat(firstRefresh).isNotDone();
        assertThat(secondRefresh).isNotDone();

        ticker.advance(Duration.ofMillis(100));
        secondReload.complete(staticProvider(COLOR_B, new AtomicInteger()));

        assertThat(secondRefresh).isCompleted();
        assertThat(transport.sentPatchesFor(PLAYER_A))
                .isNotEmpty()
                .allSatisfy(patch -> assertThat(patch.indices()).containsOnly(COLOR_B));

        transport.clearSent();
        ticker.advance(Duration.ofMillis(100));
        firstReload.complete(staticProvider(COLOR_A, staleClosed));

        assertThat(firstRefresh).isCompleted();
        assertThat(staleClosed.get()).isEqualTo(1);
        assertThat(transport.sentPatchesFor(PLAYER_A)).isEmpty();
    }

    @Test
    void reportsLiveScreenStatsAcrossActivePausedAndThrottledViewers() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var receiverRef = new java.util.concurrent.atomic.AtomicReference<FrameReceiver>();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                return CompletableFuture.completedFuture(new PushedFrameProvider() {
                    @Override
                    public void start(FrameReceiver receiver) {
                        receiverRef.set(receiver);
                        receiver.submit(new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("live.png")))
                        .build(),
                100);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 0.5, 64.5, -5.5));

        FrameReceiver receiver = java.util.Objects.requireNonNull(receiverRef.get(), "receiver");

        for (int i = 0; i < 12; i++) {
            ticker.advance(Duration.ofMillis(100));
            byte color = (i & 1) == 0 ? COLOR_B : COLOR_A;
            receiver.submit(new IndexedFrame(1, 1, FrameFixtures.solid(1, color)));
        }

        ScreenStats activeStats = engine.stats("main");
        assertThat(activeStats.activeViewers()).isEqualTo(1);
        assertThat(activeStats.pausedViewers()).isEqualTo(1);
        assertThat(activeStats.contentGroups()).isEqualTo(1);
        assertThat(activeStats.framesSent()).isGreaterThanOrEqualTo(12L);
        assertThat(activeStats.bytesSent()).isPositive();
        assertThat(activeStats.framesPerSecond()).isPositive();

        transport.markUnwritable(PLAYER_A);
        ticker.advance(Duration.ofMillis(100));
        receiver.submit(new IndexedFrame(1, 1, FrameFixtures.solid(1, (byte) 48)));

        ScreenStats throttledStats = engine.stats("main");
        assertThat(throttledStats.framesDropped()).isPositive();
        assertThat(throttledStats.activeViewers()).isZero();
        assertThat(throttledStats.pausedViewers()).isEqualTo(2);
    }

    @Test
    void globalTemplatedUrlExpandsPerViewerAndSharesIdenticalExpandedGroups() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var resolvedUrls = new java.util.ArrayList<String>();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof UrlSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                UrlSource urlSource = (UrlSource) source;
                assertThat(urlSource.template().hasVariables()).isFalse();
                String raw = urlSource.template().raw();
                resolvedUrls.add(raw);
                byte color = raw.contains("Alice") ? COLOR_A : COLOR_B;
                return CompletableFuture.completedFuture(staticProvider(color, new AtomicInteger()));
            }
        });

        engine.createScreen("owner", ScreenSpec.builder("board", geometry(1, 1)).build(), 100);

        CompletableFuture<Void> setFuture = engine.setGlobalSource(
                "board",
                ContentSource.url(
                        UrlTemplate.parse("https://example.com/{uuid}/{name}.png"), RenderOptions.defaults()));

        assertThat(setFuture).isCompleted();
        assertThat(resolvedUrls).isEmpty();
        assertThat(listener.errors()).isEmpty();

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 1.5, 64.5, 10.5));

        assertThat(resolvedUrls)
                .containsExactlyInAnyOrder(
                        "https://example.com/" + PLAYER_A + "/Alice.png",
                        "https://example.com/" + PLAYER_B + "/Bob.png");
        assertThat(engine.stats("board").contentGroups()).isEqualTo(2);
        assertThat(transport.sentPatchesFor(PLAYER_A).getFirst().indices()[0]).isEqualTo(COLOR_A);
        assertThat(transport.sentPatchesFor(PLAYER_B).getFirst().indices()[0]).isEqualTo(COLOR_B);

        // Two viewers expanding to the same URL share one content group.
        UUID playerC = new UUID(3L, 3L);
        engine.setGlobalSource(
                        "board",
                        ContentSource.url(
                                UrlTemplate.parse("https://example.com/team/{name}.png"), RenderOptions.defaults()))
                .join();
        engine.onPlayerSample(new PlayerSnapshot(playerC, "Alice", WORLD, 2.5, 64.5, 10.5));

        long sharedCount = resolvedUrls.stream()
                .filter(url -> url.equals("https://example.com/team/Alice.png"))
                .count();
        assertThat(sharedCount).isEqualTo(1L);
    }

    @Test
    void perPlayerTemplatedUrlExpandsWithSampledPlayerName() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var resolvedUrls = new java.util.ArrayList<String>();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof UrlSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                UrlSource urlSource = (UrlSource) source;
                assertThat(urlSource.template().hasVariables()).isFalse();
                resolvedUrls.add(urlSource.template().raw());
                return CompletableFuture.completedFuture(staticProvider(COLOR_B, new AtomicInteger()));
            }
        });

        engine.createScreen("owner", ScreenSpec.builder("board", geometry(1, 1)).build(), 100);
        engine.setPlayerSource(
                        "board",
                        PLAYER_A,
                        ContentSource.url(
                                UrlTemplate.parse("https://example.com/u/{uuid}/{name}.png"), RenderOptions.defaults()))
                .join();

        assertThat(resolvedUrls).isEmpty();

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        assertThat(resolvedUrls).containsExactly("https://example.com/u/" + PLAYER_A + "/Alice.png");
        assertThat(transport.sentPatchesFor(PLAYER_A).getFirst().indices()[0]).isEqualTo(COLOR_B);
    }

    @Test
    void setPlaybackStateAndSeekAffectOnlyGlobalSourceNotPerPlayerOverride() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);

        var globalSeeks = new AtomicInteger();
        var overrideSeeks = new AtomicInteger();
        var globalAdvances = new AtomicInteger();
        var overrideAdvances = new AtomicInteger();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                boolean isGlobal = ((ImageSource) source).file().toString().equals("global.gif");
                AtomicInteger seeks = isGlobal ? globalSeeks : overrideSeeks;
                AtomicInteger advances = isGlobal ? globalAdvances : overrideAdvances;
                return CompletableFuture.completedFuture(new PulledFrameProvider() {
                    @Override
                    public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
                        advances.incrementAndGet();
                        return true;
                    }

                    @Override
                    public long nextFrameDelayNanos(long positionNanos) {
                        return Duration.ofMillis(50).toNanos();
                    }

                    @Override
                    public long durationNanos() {
                        return Duration.ofSeconds(10).toNanos();
                    }

                    @Override
                    public void seek(long positionNanos) {
                        seeks.incrementAndGet();
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("vid", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("global.gif")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 1.5, 64.5, 10.5));
        engine.setPlayerSource("vid", PLAYER_B, ContentSource.image(Path.of("override.gif")))
                .join();

        engine.setPlaybackState("vid", PlaybackState.PAUSED);
        engine.seek("vid", Duration.ofSeconds(2).toNanos());

        int globalBefore = globalAdvances.get();
        int overrideBefore = overrideAdvances.get();
        ticker.advance(Duration.ofMillis(100));
        engine.tickOnce();

        assertThat(globalSeeks.get()).isEqualTo(1);
        assertThat(overrideSeeks.get()).isZero();
        assertThat(engine.playbackSnapshot("vid").state()).isEqualTo(PlaybackState.PAUSED);
        assertThat(globalAdvances.get()).isEqualTo(globalBefore);
        assertThat(overrideAdvances.get()).isGreaterThan(overrideBefore);
    }

    @Test
    void attachesTurnSamplerToExistingAndFutureGroupsAndDetachesCleanly() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                return CompletableFuture.completedFuture(new PushedFrameProvider() {
                    @Override
                    public void start(FrameReceiver receiver) {
                        ticker.advance(Duration.ofNanos(100_000L));
                        receiver.submit(new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("a.png")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));

        var sampler = new TurnSampler();
        var otherSampler = new TurnSampler();

        assertThat(engine.attachTurnSampler("MAIN", sampler)).isTrue();
        assertThat(engine.attachTurnSampler("main", otherSampler)).isFalse();
        assertThatThrownBy(() -> engine.attachTurnSampler("missing", sampler))
                .isInstanceOf(IllegalArgumentException.class);

        engine.setPlayerSource("main", PLAYER_A, ContentSource.image(Path.of("b.png")))
                .join();

        int recordedWithSampler = sampler.snapshot().sampleCount();
        assertThat(recordedWithSampler).isPositive();
        assertThat(otherSampler.snapshot().sampleCount()).isZero();

        engine.detachTurnSampler("main", otherSampler);
        engine.refresh("main").join();
        assertThat(sampler.snapshot().sampleCount()).isGreaterThan(recordedWithSampler);

        engine.detachTurnSampler("main", sampler);
        int countAfterDetach = sampler.snapshot().sampleCount();
        engine.refresh("main").join();
        assertThat(sampler.snapshot().sampleCount()).isEqualTo(countAfterDetach);

        assertThat(engine.attachTurnSampler("main", otherSampler)).isTrue();
        assertThat(engine.removeScreen("main")).isTrue();
        engine.detachTurnSampler("main", otherSampler);
    }

    @Test
    void aggregatesUnderrunsAcrossActiveGroupsAndReturnsZeroForUnknownScreen() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Engine engine = directEngine(EngineSettings.defaults(), transport, ticker, listener);
        var underrunCalls = new AtomicInteger();

        engine.resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return source instanceof ImageSource;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                return CompletableFuture.completedFuture(new PulledFrameProvider() {
                    @Override
                    public boolean advance(long positionNanos, byte[] canvasPixels, long[] dirtyTileBits) {
                        underrunCalls.incrementAndGet();
                        return false;
                    }

                    @Override
                    public long nextFrameDelayNanos(long positionNanos) {
                        return Duration.ofMillis(50).toNanos();
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        assertThat(engine.underruns("missing")).isZero();

        engine.createScreen(
                "owner",
                ScreenSpec.builder("main", geometry(1, 1))
                        .initialSource(ContentSource.image(Path.of("global.gif")))
                        .build(),
                100);
        engine.onPlayerSample(new PlayerSnapshot(PLAYER_A, "Alice", WORLD, 0.5, 64.5, 10.5));
        assertThat(engine.underruns("MAIN")).isEqualTo(underrunCalls.get()).isPositive();

        ticker.advance(Duration.ofMillis(100));
        engine.tickOnce();
        int afterSecondTick = underrunCalls.get();
        assertThat(engine.underruns("main")).isEqualTo(afterSecondTick).isGreaterThanOrEqualTo(2);

        engine.onPlayerSample(new PlayerSnapshot(PLAYER_B, "Bob", WORLD, 1.5, 64.5, 10.5));
        engine.setPlayerSource("main", PLAYER_B, ContentSource.image(Path.of("override.gif")))
                .join();

        assertThat(engine.stats("main").contentGroups()).isEqualTo(2);
        assertThat(engine.underruns("main")).isEqualTo(underrunCalls.get()).isGreaterThan(afterSecondTick);

        assertThat(engine.removeScreen("main")).isTrue();
        assertThat(engine.underruns("main")).isZero();
    }

    private static FrameProvider staticProvider(byte color, AtomicInteger closedCounter) {
        var frame = new IndexedFrame(1, 1, FrameFixtures.solid(1, color));
        return new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {
                receiver.submit(frame);
            }

            @Override
            public void close() {
                closedCounter.incrementAndGet();
            }
        };
    }

    private static System.Logger noopLogger() {
        return new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return false;
            }

            @Override
            public void log(
                    Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {}

            @Override
            public void log(
                    Level level,
                    @Nullable ResourceBundle bundle,
                    @Nullable String format,
                    @Nullable Object... params) {}
        };
    }
}
