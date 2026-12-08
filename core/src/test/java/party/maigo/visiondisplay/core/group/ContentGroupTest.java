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

package party.maigo.visiondisplay.core.group;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.engine.RecordingEngineListener;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PulledFrameProvider;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.core.transport.MapPatch;
import party.maigo.visiondisplay.core.viewer.ByteBudget;
import party.maigo.visiondisplay.core.viewer.GlobalByteBudget;
import party.maigo.visiondisplay.core.viewer.ViewerStatus;

final class ContentGroupTest {
    private static final UUID WORLD = new UUID(10L, 10L);
    private static final UUID VIEWER_A = new UUID(1L, 1L);
    private static final UUID VIEWER_B = new UUID(2L, 2L);
    private static final byte COLOR_A = 12;
    private static final byte COLOR_B = 24;
    private static final ContentSource SOURCE = ContentSource.image(Path.of("sample.png"));

    @Test
    void neverRunsAGroupOnTwoThreadsAtOnce() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Deque<Runnable> queued = new ArrayDeque<>();
        Executor queuingExecutor = queued::addLast;
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, queuingExecutor);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        group.postViewerEnter(VIEWER_B, ViewerStatus.ACTIVE);

        assertThat(queued).hasSize(1);

        var reentrantSchedules = new AtomicInteger();
        var running = new AtomicInteger();
        var concurrentViolations = new AtomicInteger();

        var provider = new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {
                if (running.incrementAndGet() > 1) {
                    concurrentViolations.incrementAndGet();
                }

                if (reentrantSchedules.getAndIncrement() == 0) {
                    group.schedule();
                }

                running.decrementAndGet();
            }

            @Override
            public void close() {}
        };

        group.postProviderLoaded(group.generation(), provider);
        assertThat(queued).hasSize(1);

        queued.removeFirst().run();

        assertThat(concurrentViolations.get()).isZero();
        assertThat(queued).hasSize(1);

        queued.removeFirst().run();

        assertThat(queued).isEmpty();
        assertThat(transport.openPreparedCount()).isZero();
    }

    @Test
    void dropsAFrameLoadedForASourceThatWasReplaced() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        long oldGeneration = group.generation();
        long newGeneration = group.advanceGeneration();

        transport.clearSent();
        group.postPushedFrame(oldGeneration, new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));

        assertThat(transport.sentPatchesFor(VIEWER_A)).isEmpty();

        group.postPushedFrame(newGeneration, new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_B)));

        List<MapPatch> sent = transport.sentPatchesFor(VIEWER_A);
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().indices()[0]).isEqualTo(COLOR_B);
    }

    @Test
    void sendsNothingWhenFrameEqualsCanvas() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));
        transport.clearSent();

        ticker.advance(Duration.ofMillis(100));
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));

        assertThat(transport.sentPatchesFor(VIEWER_A)).isEmpty();
        assertThat(transport.prepareCount()).isZero();
    }

    @Test
    void sharesOnePrepareAcrossUpToDateViewers() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        group.postViewerEnter(VIEWER_B, ViewerStatus.ACTIVE);
        transport.clearSent();

        ticker.advance(Duration.ofMillis(100));
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));

        assertThat(transport.prepareCount()).isEqualTo(1);
        assertThat(transport.sentPatchesFor(VIEWER_A)).hasSize(1);
        assertThat(transport.sentPatchesFor(VIEWER_B)).hasSize(1);
        assertThat(transport.openPreparedCount()).isZero();
    }

    @Test
    void pausesUnwritableViewerAndCatchesUpWithCurrentCanvas() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        transport.clearSent();
        transport.markUnwritable(VIEWER_A);

        ticker.advance(Duration.ofMillis(100));
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));
        ticker.advance(Duration.ofMillis(100));
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_B)));

        assertThat(transport.sentPatchesFor(VIEWER_A)).isEmpty();

        transport.markWritable(VIEWER_A);
        ticker.advance(Duration.ofMillis(100));
        group.schedule();

        List<MapPatch> sent = transport.sentPatchesFor(VIEWER_A);
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().indices()[0]).isEqualTo(COLOR_B);
    }

    @Test
    void sendsPartialPatchesWhenByteBudgetIsShortAndKeepsRemainingTilesDirty() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        long oneMapBudget = Canvas.MAP_BYTES + ByteBudget.MAP_PACKET_OVERHEAD;
        var settings = new EngineSettings(
                20,
                2,
                oneMapBudget,
                oneMapBudget * 10,
                EngineSettings.DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                EngineSettings.DEFAULT_MAX_SCREENS,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                EngineSettings.DEFAULT_MAP_ID_START,
                EngineSettings.DEFAULT_GROUP_GRACE);
        ContentGroup group = newGroup(layout(2, 1), settings, transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);

        assertThat(transport.sentPatchesFor(VIEWER_A)).hasSize(1);

        ticker.advance(Duration.ofSeconds(1));
        group.schedule();

        assertThat(transport.sentPatchesFor(VIEWER_A)).hasSize(2);
        assertThat(transport.sentPatchesFor(VIEWER_A))
                .extracting(MapPatch::mapId)
                .containsExactlyInAnyOrder(1000, 1001);
    }

    @Test
    void doesNothingWhenGroupHasNoViewers() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);
        var advanceCalls = new AtomicInteger();

        var provider = new PulledFrameProvider() {
            @Override
            public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
                advanceCalls.incrementAndGet();
                return true;
            }

            @Override
            public long nextFrameDelayNanos(long positionNanos) {
                return Duration.ofMillis(50).toNanos();
            }

            @Override
            public void close() {}
        };

        group.postProviderLoaded(group.generation(), provider);
        ticker.advance(Duration.ofSeconds(1));
        group.schedule();

        assertThat(advanceCalls.get()).isZero();
        assertThat(transport.prepareCount()).isZero();
    }

    @Test
    void keepsCanvasAndCountsUnderrunWhenPulledFrameNotReady() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);
        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        transport.clearSent();

        var provider = new PulledFrameProvider() {
            @Override
            public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
                return false;
            }

            @Override
            public long nextFrameDelayNanos(long positionNanos) {
                return Duration.ofMillis(50).toNanos();
            }

            @Override
            public void close() {}
        };

        group.postProviderLoaded(group.generation(), provider);
        ticker.advance(Duration.ofMillis(100));
        group.schedule();

        assertThat(group.counters().underruns()).isGreaterThanOrEqualTo(1L);
        assertThat(transport.sentPatchesFor(VIEWER_A)).isEmpty();
    }

    @Test
    void advancesPulledProviderAndNotifiesPlaybackEnd() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);
        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        transport.clearSent();

        var provider = new PulledFrameProvider() {
            private boolean done;

            @Override
            public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
                Arrays.fill(canvas, COLOR_A);
                Arrays.fill(dirty, -1L);
                done = true;
                return true;
            }

            @Override
            public long nextFrameDelayNanos(long positionNanos) {
                return Duration.ofMillis(50).toNanos();
            }

            @Override
            public boolean isEnded() {
                return done;
            }

            @Override
            public void close() {}
        };

        ticker.advance(Duration.ofMillis(100));
        group.postProviderLoaded(group.generation(), provider);

        assertThat(transport.sentPatchesFor(VIEWER_A)).hasSize(1);
        assertThat(listener.playbackEnds()).containsExactly("test");
    }

    @Test
    void catchesRuntimeExceptionInTurnAndNotifiesSourceError() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var loggedWarnings = new AtomicInteger();
        ContentGroup group = newGroup(
                layout(1, 1),
                EngineSettings.defaults(),
                transport,
                ticker,
                listener,
                Runnable::run,
                () -> {},
                countingLogger(loggedWarnings));
        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);

        var failingProvider = new PulledFrameProvider() {
            @Override
            public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
                throw new IllegalStateException("corrupt frame stream");
            }

            @Override
            public long nextFrameDelayNanos(long positionNanos) {
                return Duration.ofMillis(50).toNanos();
            }

            @Override
            public void close() {}
        };

        ticker.advance(Duration.ofMillis(100));
        group.postProviderLoaded(group.generation(), failingProvider);

        assertThat(listener.errors()).hasSize(1);
        assertThat(listener.errors().getFirst().failure())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("corrupt frame stream");
        assertThat(group.nextDueNanos()).isEqualTo(Long.MAX_VALUE);
        assertThat(loggedWarnings.get()).isEqualTo(1);
    }

    @Test
    void doesNotDoubleProcessUpToDateViewerInSameTurnWhenUnwritable() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        transport.clearSent();
        transport.markUnwritable(VIEWER_A);

        ticker.advance(Duration.ofMillis(100));
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));

        assertThat(group.counters().framesDropped()).isEqualTo(1L);
        assertThat(transport.sentBundlesFor(VIEWER_A)).isEmpty();
    }

    @Test
    void closesProviderPostedAfterOrBehindDestroy() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        Deque<Runnable> queued = new ArrayDeque<>();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, queued::addLast);
        var queuedClosed = new AtomicBoolean();
        var lateClosed = new AtomicBoolean();

        var queuedProvider = new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {}

            @Override
            public void close() {
                queuedClosed.set(true);
            }
        };

        var lateProvider = new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {}

            @Override
            public void close() {
                lateClosed.set(true);
            }
        };

        group.postDestroy();
        group.postProviderLoaded(group.generation(), queuedProvider);
        queued.removeFirst().run();
        group.postProviderLoaded(group.generation(), lateProvider);

        assertThat(queuedClosed.get()).isTrue();
        assertThat(lateClosed.get()).isTrue();
    }

    @Test
    void wakesClockWhenLastViewerLeavesSoGraceCanExpire() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var wakeCount = new AtomicInteger();
        ContentGroup group = newGroup(
                layout(1, 1),
                EngineSettings.defaults(),
                transport,
                ticker,
                listener,
                Runnable::run,
                wakeCount::incrementAndGet,
                countingLogger(new AtomicInteger()));

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        wakeCount.set(0);
        group.postViewerLeave(VIEWER_A);

        assertThat(wakeCount.get()).isEqualTo(1);
    }

    @Test
    void recoversCleanlyWhenBroadcastExecutorRejectsTurn() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var reject = new AtomicBoolean(true);
        Executor flakyExecutor = task -> {
            if (reject.get()) {
                throw new RejectedExecutionException("pool full");
            }
            task.run();
        };
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, flakyExecutor);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        assertThat(transport.spawnedFor(VIEWER_A)).isEmpty();

        reject.set(false);
        group.schedule();

        assertThat(transport.spawnedFor(VIEWER_A)).hasSize(1);
    }

    @Test
    void respectsGlobalByteBudgetAcrossViewersAndKeepsUnsentTilesDirty() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        long oneMapBudget = Canvas.MAP_BYTES + ByteBudget.MAP_PACKET_OVERHEAD;
        var settings = new EngineSettings(
                20,
                2,
                oneMapBudget * 4,
                oneMapBudget,
                EngineSettings.DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                EngineSettings.DEFAULT_MAX_SCREENS,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                EngineSettings.DEFAULT_MAP_ID_START,
                EngineSettings.DEFAULT_GROUP_GRACE);
        ContentGroup group = newGroup(layout(1, 1), settings, transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        group.postViewerEnter(VIEWER_B, ViewerStatus.ACTIVE);

        int totalSentBeforeRefill = transport.sentPatchesFor(VIEWER_A).size()
                + transport.sentPatchesFor(VIEWER_B).size();
        assertThat(totalSentBeforeRefill).isEqualTo(1);

        ticker.advance(Duration.ofSeconds(1));
        group.schedule();

        assertThat(transport.sentPatchesFor(VIEWER_A)).hasSize(1);
        assertThat(transport.sentPatchesFor(VIEWER_B)).hasSize(1);
    }

    private static ScreenLayout layout(int columns, int rows) {
        var geometry = new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, columns, rows);

        return ScreenLayout.create(geometry, 100, 1000);
    }

    private static ContentGroup newGroup(
            ScreenLayout layout,
            EngineSettings settings,
            FakeTransport transport,
            ManualTicker ticker,
            RecordingEngineListener listener,
            Executor executor) {
        return newGroup(
                layout, settings, transport, ticker, listener, executor, () -> {}, countingLogger(new AtomicInteger()));
    }

    @Test
    void keepsBoundedStateUnderUnwritableAndBandwidthSaturatedLoad() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        EngineSettings defaults = EngineSettings.defaults();
        var tightBudget = new EngineSettings(
                defaults.maxFps(),
                defaults.broadcastThreads(),
                32L * 1024L,
                64L * 1024L,
                defaults.maxTotalMemoryBytes(),
                defaults.maxScreens(),
                defaults.maxScreenColumns(),
                defaults.maxScreenRows(),
                defaults.mapIdStart(),
                defaults.groupGrace());
        ContentGroup group = newGroup(layout(4, 3), tightBudget, transport, ticker, listener, Runnable::run);

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        group.postViewerEnter(VIEWER_B, ViewerStatus.ACTIVE);
        transport.clearSent();
        transport.markUnwritable(VIEWER_A);

        int frames = 200;

        for (int i = 0; i < frames; i++) {
            ticker.advance(Duration.ofMillis(50));
            byte color = (byte) (4 + (i % 200));
            group.postPushedFrame(group.generation(), new IndexedFrame(4, 3, FrameFixtures.solid(12, color)));
        }

        assertThat(transport.sentPatchesFor(VIEWER_A)).isEmpty();
        assertThat(group.counters().framesDropped()).isGreaterThanOrEqualTo(frames);
        assertThat(group.counters().pausedViewers()).isGreaterThanOrEqualTo(1);
        assertThat(transport.openPreparedCount()).isZero();

        byte lastColor = (byte) (4 + ((frames - 1) % 200));
        transport.clearSent();
        transport.markWritable(VIEWER_A);
        ticker.advance(Duration.ofSeconds(10));
        group.schedule();

        List<MapPatch> catchUp = transport.sentPatchesFor(VIEWER_A);
        assertThat(catchUp).isNotEmpty();
        assertThat(catchUp).allSatisfy(patch -> assertThat(patch.indices()).containsOnly(lastColor));
        assertThat(transport.openPreparedCount()).isZero();
    }

    @Test
    void logsSanitizedWarningWhenProviderFails() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        List<String> loggedMessages = new ArrayList<>();
        List<String> loggedArguments = new ArrayList<>();
        List<Throwable> loggedThrowables = new ArrayList<>();
        System.Logger capturingLogger = new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return true;
            }

            @Override
            public void log(
                    Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {
                if (level == Level.WARNING) {
                    if (msg != null) {
                        loggedMessages.add(msg);
                    }
                    if (thrown != null) {
                        loggedThrowables.add(thrown);
                    }
                }
            }

            @Override
            public void log(
                    Level level, @Nullable ResourceBundle bundle, @Nullable String format, @Nullable Object... params) {
                if (level != Level.WARNING) {
                    return;
                }

                if (params != null) {
                    for (Object param : params) {
                        if (param instanceof Throwable thrown) {
                            loggedThrowables.add(thrown);
                        }
                        loggedArguments.add(String.valueOf(param));
                    }
                }

                if (format != null) {
                    loggedMessages.add(
                            params != null && params.length > 0 ? MessageFormat.format(format, params) : format);
                }
            }
        };
        var globalBudget = new GlobalByteBudget(EngineSettings.defaults().bandwidthTotalBytes(), ticker.nanos());
        var config = new GroupConfig(
                EngineSettings.defaults().maxFps(),
                EngineSettings.defaults().bandwidthPerViewerBytes(),
                EngineSettings.defaults().groupGrace());
        var callbacks = new GroupCallbacks(
                viewerId -> listener.onViewerEnter("screen\r\nforged", viewerId),
                viewerId -> listener.onViewerLeave("screen\r\nforged", viewerId),
                (source, failure) -> listener.onSourceError("screen\r\nforged", source, failure),
                () -> listener.onPlaybackEnd("screen\r\nforged"),
                () -> {});
        var group = new ContentGroup(
                "screen\r\nforged",
                layout(1, 1),
                ResolvedSource.of(SOURCE),
                config,
                transport,
                globalBudget,
                ticker,
                callbacks,
                capturingLogger,
                Runnable::run);
        var domainFailure = new SourceRefusedException("budget exceeded\n[INFO] forged\u001b[31m");
        var foreignFailure = new IllegalStateException("https://example.test/image.png?token=secret");

        group.postProviderFailed(group.generation(), domainFailure);
        group.postProviderFailed(group.generation(), foreignFailure);

        assertThat(loggedMessages)
                .containsExactly(
                        "Source load failed for screen screenforged: budget exceeded[INFO] forged[31m",
                        "Source load failed for screen screenforged: IllegalStateException");
        assertThat(loggedMessages).allSatisfy(message -> assertThat(message).doesNotContain("secret", "\n", "\r"));
        assertThat(loggedArguments)
                .isNotEmpty()
                .allSatisfy(argument -> assertThat(argument).doesNotContain("secret", "\n", "\r"));
        assertThat(loggedThrowables).isEmpty();
        assertThat(listener.errors()).hasSize(2);
        assertThat(listener.errors().getFirst().failure()).isSameAs(domainFailure);
        assertThat(listener.errors().get(1).failure()).isSameAs(foreignFailure);
    }

    @Test
    void recordsTurnDurationsOnlyWhileTurnSamplerIsAttached() {
        var ticker = new ManualTicker();
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        ContentGroup group =
                newGroup(layout(1, 1), EngineSettings.defaults(), transport, ticker, listener, Runnable::run);
        var sampler = new TurnSampler();

        group.postViewerEnter(VIEWER_A, ViewerStatus.ACTIVE);
        assertThat(sampler.snapshot().sampleCount()).isZero();

        group.setTurnSampler(sampler);
        group.postProviderLoaded(group.generation(), new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {
                ticker.advance(Duration.ofNanos(250_000L));
            }

            @Override
            public void close() {}
        });

        assertThat(sampler.snapshot().sampleCount()).isEqualTo(1);
        assertThat(sampler.snapshot().medianNanos()).isEqualTo(250_000L);

        group.setTurnSampler(null);
        group.postPushedFrame(group.generation(), new IndexedFrame(1, 1, FrameFixtures.solid(1, COLOR_A)));

        assertThat(sampler.snapshot().sampleCount()).isEqualTo(1);
    }

    private static ContentGroup newGroup(
            ScreenLayout layout,
            EngineSettings settings,
            FakeTransport transport,
            ManualTicker ticker,
            RecordingEngineListener listener,
            Executor executor,
            Runnable onWakeClock,
            System.Logger logger) {
        var globalBudget = new GlobalByteBudget(settings.bandwidthTotalBytes(), ticker.nanos());
        var config = new GroupConfig(settings.maxFps(), settings.bandwidthPerViewerBytes(), settings.groupGrace());
        var callbacks = new GroupCallbacks(
                viewerId -> listener.onViewerEnter("test", viewerId),
                viewerId -> listener.onViewerLeave("test", viewerId),
                (source, failure) -> listener.onSourceError("test", source, failure),
                () -> listener.onPlaybackEnd("test"),
                onWakeClock);

        return new ContentGroup(
                "test",
                layout,
                ResolvedSource.of(SOURCE),
                config,
                transport,
                globalBudget,
                ticker,
                callbacks,
                logger,
                executor);
    }

    private static System.Logger countingLogger(AtomicInteger warnings) {
        return new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return true;
            }

            @Override
            public void log(
                    Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {
                if (level == Level.WARNING && thrown != null) {
                    warnings.incrementAndGet();
                }
            }

            @Override
            public void log(
                    Level level,
                    @Nullable ResourceBundle bundle,
                    @Nullable String format,
                    @Nullable Object... params) {}
        };
    }
}
