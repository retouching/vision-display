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

package party.maigo.visiondisplay.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.engine.RecordingEngineListener;
import party.maigo.visiondisplay.core.group.TurnSampler;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.plugin.command.ProfileReport;

final class ScreenProfilerTest {
    @Test
    void computesThroughputTurnLatencyCpuAndHeapOverWindow() throws Exception {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");

            var statsRef = new AtomicReference<>(ScreenStats.builder()
                    .activeViewers(2)
                    .pausedViewers(1)
                    .contentGroups(1)
                    .framesSent(100L)
                    .framesDropped(3L)
                    .bytesSent(50_000L)
                    .framesPerSecond(15.0)
                    .build());
            var cpuRef = new AtomicReference<>(
                    new ScreenProfiler.CpuSnapshot(true, 1_000_000_000L, 200_000_000L, 100_000_000L, 500_000_000L));
            var underrunsRef = new AtomicLong(2L);
            var heapRef = new AtomicLong(128L * 1024L * 1024L);
            var samplerRef = new AtomicReference<@Nullable TurnSampler>();
            List<Runnable> scheduled = new ArrayList<>();

            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    ignored -> statsRef.get(),
                    ignored -> underrunsRef.get(),
                    () -> {
                        var sampler = new TurnSampler();
                        samplerRef.set(sampler);
                        return sampler;
                    },
                    cpuRef::get,
                    heapRef::get);

            CompletableFuture<ProfileReport> future = profiler.profile("hall", Duration.ofSeconds(10));
            assertThat(future).isNotDone();
            assertThat(scheduled).hasSize(1);

            TurnSampler sampler = Objects.requireNonNull(samplerRef.get(), "sampler");
            for (int i = 1; i <= 100; i++) {
                sampler.record(i * 10_000L);
            }

            ticker.advance(Duration.ofSeconds(10));
            statsRef.set(ScreenStats.builder()
                    .activeViewers(2)
                    .pausedViewers(1)
                    .contentGroups(1)
                    .framesSent(300L)
                    .framesDropped(5L)
                    .bytesSent(250_000L)
                    .framesPerSecond(20.0)
                    .build());
            underrunsRef.set(7L);
            cpuRef.set(
                    new ScreenProfiler.CpuSnapshot(true, 2_500_000_000L, 700_000_000L, 350_000_000L, 1_500_000_000L));
            heapRef.set(160L * 1024L * 1024L);

            scheduled.get(0).run();

            ProfileReport report = future.get(1, TimeUnit.SECONDS);
            assertThat(report.screenId()).isEqualTo("hall");
            assertThat(report.duration()).isEqualTo(Duration.ofSeconds(10));
            assertThat(report.activeViewers()).isEqualTo(2);
            assertThat(report.pausedViewers()).isEqualTo(1);
            assertThat(report.contentGroups()).isEqualTo(1);
            assertThat(report.framesSent()).isEqualTo(200L);
            assertThat(report.framesDropped()).isEqualTo(2L);
            assertThat(report.underruns()).isEqualTo(5L);
            assertThat(report.bytesSent()).isEqualTo(200_000L);
            assertThat(report.framesPerSecond()).isCloseTo(20.0, within(0.01));
            assertThat(report.bytesPerSecond()).isCloseTo(20_000.0, within(0.01));
            assertThat(report.bytesPerViewerPerSecond()).isCloseTo(10_000.0, within(0.01));
            assertThat(report.turnSampleCount()).isEqualTo(100);
            assertThat(report.turnMedianNanos()).isEqualTo(500_000L);
            assertThat(report.turnP99Nanos()).isEqualTo(990_000L);
            assertThat(report.broadcastCpuPercent()).isCloseTo(15.0, within(0.01));
            assertThat(report.videoCpuPercent()).isCloseTo(5.0, within(0.01));
            assertThat(report.mediaCpuPercent()).isCloseTo(2.5, within(0.01));
            assertThat(report.nettyCpuPercent()).isCloseTo(10.0, within(0.01));
            assertThat(report.heapStartBytes()).isEqualTo(128L * 1024L * 1024L);
            assertThat(report.heapEndBytes()).isEqualTo(160L * 1024L * 1024L);
            assertThat(report.compactSummary())
                    .contains("screen=hall")
                    .contains("fps=20.0")
                    .contains("underruns=5")
                    .contains("p50=0.50ms")
                    .contains("p99=0.99ms");
        } finally {
            engine.stop();
        }
    }

    @Test
    void reportsNegativeOneCpuWhenThreadCpuTimeIsUnsupported() throws Exception {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "lobby");
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 64L * 1024L * 1024L);

            CompletableFuture<ProfileReport> future = profiler.profile("lobby", Duration.ofSeconds(5));
            ticker.advance(Duration.ofSeconds(5));
            scheduled.get(0).run();

            ProfileReport report = future.get(1, TimeUnit.SECONDS);
            assertThat(report.broadcastCpuPercent()).isEqualTo(-1.0);
            assertThat(report.videoCpuPercent()).isEqualTo(-1.0);
            assertThat(report.mediaCpuPercent()).isEqualTo(-1.0);
            assertThat(report.nettyCpuPercent()).isEqualTo(-1.0);
            assertThat(report.compactSummary()).contains("bcast=n/a");
        } finally {
            engine.stop();
        }
    }

    @Test
    void refusesConcurrentProfileOnSameScreenAndAllowsNextAfterCompletion() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "stage");
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 32L * 1024L * 1024L);

            CompletableFuture<ProfileReport> first = profiler.profile("stage", Duration.ofSeconds(5));
            CompletableFuture<ProfileReport> second = profiler.profile("stage", Duration.ofSeconds(5));

            assertThat(second).isCompletedExceptionally();
            assertThat(unwrapFailure(second))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already running");

            ticker.advance(Duration.ofSeconds(5));
            scheduled.get(0).run();
            assertThat(first).isCompleted();

            CompletableFuture<ProfileReport> third = profiler.profile("stage", Duration.ofSeconds(5));
            assertThat(third).isNotDone();
        } finally {
            engine.stop();
        }
    }

    @Test
    void refusesDurationOutsideBounds() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> {},
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 0L);

            CompletableFuture<ProfileReport> tooShort = profiler.profile("hall", Duration.ofMillis(999));
            CompletableFuture<ProfileReport> tooLong = profiler.profile("hall", Duration.ofSeconds(61));

            assertThat(tooShort).isCompletedExceptionally();
            assertThat(unwrapFailure(tooShort)).isInstanceOf(IllegalArgumentException.class);
            assertThat(tooLong).isCompletedExceptionally();
            assertThat(unwrapFailure(tooLong)).isInstanceOf(IllegalArgumentException.class);
        } finally {
            engine.stop();
        }
    }

    @Test
    void cancelsActiveProfilesAndDetachesSamplersOnStop() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 0L);

            CompletableFuture<ProfileReport> pending = profiler.profile("hall", Duration.ofSeconds(15));
            assertThat(pending).isNotDone();

            profiler.stop();

            assertThat(pending).isCompletedExceptionally();
            assertThat(unwrapFailure(pending))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("stopped");

            var probe = new TurnSampler();
            assertThat(engine.attachTurnSampler("hall", probe)).isTrue();
            engine.detachTurnSampler("hall", probe);

            scheduled.get(0).run();
            assertThat(pending).isCompletedExceptionally();

            CompletableFuture<ProfileReport> afterStop = profiler.profile("hall", Duration.ofSeconds(5));
            assertThat(afterStop).isCompletedExceptionally();
            assertThat(unwrapFailure(afterStop)).isInstanceOf(IllegalStateException.class);
        } finally {
            engine.stop();
        }
    }

    @Test
    void doesNotOrphanPendingFutureWhenScreenIsRemovedRecreatedAndReprofiledMidWindow() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 0L);

            CompletableFuture<ProfileReport> first = profiler.profile("hall", Duration.ofSeconds(5));
            engine.removeScreen("hall");
            createScreen(engine, "hall");
            CompletableFuture<ProfileReport> second = profiler.profile("hall", Duration.ofSeconds(5));

            assertThat(second).isCompletedExceptionally();
            assertThat(unwrapFailure(second))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already running");
            assertThat(first).isNotDone();

            ticker.advance(Duration.ofSeconds(5));
            scheduled.get(0).run();
            assertThat(first).isDone();

            CompletableFuture<ProfileReport> third = profiler.profile("hall", Duration.ofSeconds(5));
            assertThat(third).isNotDone();
        } finally {
            engine.stop();
        }
    }

    @Test
    void failsPendingProfileAndCleansUpWhenScreenIsRemovedMidWindow() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    engine::stats,
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 0L);

            CompletableFuture<ProfileReport> pending = profiler.profile("hall", Duration.ofSeconds(5));
            engine.removeScreen("hall");
            ticker.advance(Duration.ofSeconds(5));
            scheduled.get(0).run();

            assertThat(pending).isCompletedExceptionally();
            assertThat(unwrapFailure(pending))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("screen removed during profile");

            createScreen(engine, "hall");
            CompletableFuture<ProfileReport> next = profiler.profile("hall", Duration.ofSeconds(5));
            assertThat(next).isNotDone();
        } finally {
            engine.stop();
        }
    }

    @Test
    void failsImmediatelyWhenProfilingMissingScreen() {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            var profiler = new ScreenProfiler(engine, ticker, Runnable::run);

            CompletableFuture<ProfileReport> missing = profiler.profile("ghost", Duration.ofSeconds(5));

            assertThat(missing).isCompletedExceptionally();
            assertThat(unwrapFailure(missing)).isInstanceOf(IllegalArgumentException.class);
        } finally {
            engine.stop();
        }
    }

    @Test
    void reportsZeroBytesPerViewerWhenActiveViewersIsZeroAtWindowEnd() throws Exception {
        var ticker = new ManualTicker();
        Engine engine = newEngine(ticker);

        try {
            createScreen(engine, "hall");
            var statsRef = new AtomicReference<>(
                    ScreenStats.builder().activeViewers(1).bytesSent(10_000L).build());
            List<Runnable> scheduled = new ArrayList<>();
            var profiler = new ScreenProfiler(
                    engine,
                    ticker,
                    (delay, task) -> scheduled.add(task),
                    ignored -> statsRef.get(),
                    engine::underruns,
                    TurnSampler::new,
                    () -> ScreenProfiler.CpuSnapshot.UNSUPPORTED,
                    () -> 0L);

            CompletableFuture<ProfileReport> future = profiler.profile("hall", Duration.ofSeconds(5));
            ticker.advance(Duration.ofSeconds(5));
            statsRef.set(
                    ScreenStats.builder().activeViewers(0).bytesSent(60_000L).build());
            scheduled.get(0).run();

            ProfileReport report = future.get(1, TimeUnit.SECONDS);
            assertThat(report.activeViewers()).isZero();
            assertThat(report.bytesPerSecond()).isCloseTo(10_000.0, within(0.01));
            assertThat(report.bytesPerViewerPerSecond()).isZero();
        } finally {
            engine.stop();
        }
    }

    @Test
    void samplesThreadCpuSnapshotWithoutNegativeCounters() {
        ScreenProfiler.CpuSnapshot snapshot = ScreenProfiler.sampleThreadCpu();

        assertThat(snapshot.broadcastNanos()).isNotNegative();
        assertThat(snapshot.videoNanos()).isNotNegative();
        assertThat(snapshot.mediaNanos()).isNotNegative();
        assertThat(snapshot.nettyNanos()).isNotNegative();
    }

    private static Engine newEngine(ManualTicker ticker) {
        return new Engine(
                EngineSettings.defaults(),
                CoreMapPalette.minecraft1_21(),
                new FakeTransport(),
                new FakeTaskScheduler(),
                ticker,
                new RecordingEngineListener(),
                noopLogger());
    }

    private static void createScreen(Engine engine, String id) {
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 2, 2);
        engine.createScreen("test-owner", ScreenSpec.builder(id, geometry).build(), 100);
    }

    private static Throwable unwrapFailure(CompletableFuture<?> future) {
        try {
            future.get(1, TimeUnit.SECONDS);
            throw new AssertionError("expected future to fail");
        } catch (CompletionException | ExecutionException wrapped) {
            return wrapped.getCause() != null ? wrapped.getCause() : wrapped;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while awaiting failure", interrupted);
        } catch (TimeoutException timeout) {
            throw new AssertionError("timed out while awaiting failure", timeout);
        }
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
                    @Nullable Object @Nullable ... params) {}
        };
    }
}
