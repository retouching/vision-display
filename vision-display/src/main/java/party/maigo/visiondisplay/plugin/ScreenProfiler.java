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

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.group.TurnSampler;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.plugin.command.ProfileReport;

/**
 * Coordinates bounded, non-blocking per-screen performance profiling sessions (P1, P4, P8).
 *
 * <p>Thread-safe: active profiling sessions and shutdown state are guarded by {@link #lock}. Completion callbacks run
 * on the shared I/O executor via {@link CompletableFuture#delayedExecutor} without creating any additional thread pool.
 */
final class ScreenProfiler {
    static final Duration MIN_DURATION = Duration.ofSeconds(1);
    static final Duration MAX_DURATION = Duration.ofSeconds(60);

    private static final String BROADCAST_PREFIX = "VisionDisplay-broadcast-";
    private static final String VIDEO_PREFIX = "VisionDisplay-video-";
    private static final String MEDIA_PREFIX = "VisionDisplay-media-";
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private final Engine engine;
    private final Ticker ticker;
    private final BiConsumer<Duration, Runnable> delayScheduler;
    private final Function<String, ScreenStats> statsReader;
    private final ToLongFunction<String> underrunsReader;
    private final Supplier<TurnSampler> samplerFactory;
    private final Supplier<CpuSnapshot> cpuSampler;
    private final LongSupplier heapUsedSupplier;

    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final Map<String, ActiveProfile> activeProfiles = new HashMap<>();

    @GuardedBy("lock") private boolean stopped;

    ScreenProfiler(Engine engine, Ticker ticker, Executor ioExecutor) {
        this(
                engine,
                ticker,
                (delay, task) -> CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS, ioExecutor)
                        .execute(task),
                engine::stats,
                engine::underruns,
                TurnSampler::new,
                ScreenProfiler::sampleThreadCpu,
                ScreenProfiler::currentHeapUsedBytes);
    }

    ScreenProfiler(
            Engine engine,
            Ticker ticker,
            BiConsumer<Duration, Runnable> delayScheduler,
            Function<String, ScreenStats> statsReader,
            ToLongFunction<String> underrunsReader,
            Supplier<TurnSampler> samplerFactory,
            Supplier<CpuSnapshot> cpuSampler,
            LongSupplier heapUsedSupplier) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.delayScheduler = Objects.requireNonNull(delayScheduler, "delayScheduler");
        this.statsReader = Objects.requireNonNull(statsReader, "statsReader");
        this.underrunsReader = Objects.requireNonNull(underrunsReader, "underrunsReader");
        this.samplerFactory = Objects.requireNonNull(samplerFactory, "samplerFactory");
        this.cpuSampler = Objects.requireNonNull(cpuSampler, "cpuSampler");
        this.heapUsedSupplier = Objects.requireNonNull(heapUsedSupplier, "heapUsedSupplier");
    }

    CompletableFuture<ProfileReport> profile(String screenId, Duration duration) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(duration, "duration");
        if (duration.compareTo(MIN_DURATION) < 0 || duration.compareTo(MAX_DURATION) > 0) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("profile duration must be between 1s and 60s"));
        }
        if (isStopped()) {
            return CompletableFuture.failedFuture(new IllegalStateException("plugin stopped"));
        }

        TurnSampler sampler = samplerFactory.get();
        CompletableFuture<ProfileReport> attachFailure = attachSampler(screenId, sampler);
        if (attachFailure != null) {
            return attachFailure;
        }

        ActiveProfile session;
        try {
            session = captureStart(screenId, duration, sampler);
        } catch (RuntimeException failure) {
            engine.detachTurnSampler(screenId, sampler);
            return CompletableFuture.failedFuture(failure);
        }

        return registerAndSchedule(normalizeId(screenId), session);
    }

    private @Nullable CompletableFuture<ProfileReport> attachSampler(String screenId, TurnSampler sampler) {
        boolean attached;
        try {
            attached = engine.attachTurnSampler(screenId, sampler);
        } catch (IllegalArgumentException missing) {
            return CompletableFuture.failedFuture(missing);
        }

        if (!attached) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("a profile is already running for screen " + screenId));
        }

        return null;
    }

    private ActiveProfile captureStart(String screenId, Duration duration, TurnSampler sampler) {
        long startNanos = ticker.nanos();
        ScreenStats startStats = statsReader.apply(screenId);
        long startUnderruns = underrunsReader.applyAsLong(screenId);
        CpuSnapshot startCpu = cpuSampler.get();
        long startHeapBytes = heapUsedSupplier.getAsLong();

        return new ActiveProfile(
                screenId,
                duration,
                sampler,
                startNanos,
                startStats,
                startUnderruns,
                startCpu,
                startHeapBytes,
                new CompletableFuture<>());
    }

    private CompletableFuture<ProfileReport> registerAndSchedule(String key, ActiveProfile session) {
        String failureReason = registerSession(key, session);
        if (failureReason != null) {
            engine.detachTurnSampler(session.screenId, session.sampler);
            return CompletableFuture.failedFuture(new IllegalStateException(failureReason));
        }

        try {
            delayScheduler.accept(session.requestedDuration, () -> finish(key, session));
        } catch (RuntimeException rejected) {
            if (removeIfMatching(key, session)) {
                engine.detachTurnSampler(session.screenId, session.sampler);
                session.future.completeExceptionally(rejected);
            }
        }

        return session.future;
    }

    private @Nullable String registerSession(String key, ActiveProfile session) {
        lock.lock();
        try {
            if (stopped) {
                return "plugin stopped";
            }
            if (activeProfiles.putIfAbsent(key, session) != null) {
                return "a profile is already running for screen " + session.screenId;
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    void stop() {
        List<ActiveProfile> cancelled;

        lock.lock();
        try {
            stopped = true;
            cancelled = new ArrayList<>(activeProfiles.values());
            activeProfiles.clear();
        } finally {
            lock.unlock();
        }

        for (ActiveProfile session : cancelled) {
            engine.detachTurnSampler(session.screenId, session.sampler);
            session.future.completeExceptionally(new IllegalStateException("plugin stopped"));
        }
    }

    private void finish(String key, ActiveProfile session) {
        if (!removeIfMatching(key, session)) {
            return;
        }

        engine.detachTurnSampler(session.screenId, session.sampler);

        try {
            long endNanos = ticker.nanos();
            TurnSampler.TurnSummary turns = session.sampler.snapshot();
            ScreenStats endStats;
            try {
                endStats = statsReader.apply(session.screenId);
            } catch (IllegalArgumentException removed) {
                session.future.completeExceptionally(
                        new IllegalStateException("screen removed during profile: " + session.screenId));
                return;
            }

            long endUnderruns = underrunsReader.applyAsLong(session.screenId);
            CpuSnapshot endCpu = cpuSampler.get();
            long endHeapBytes = heapUsedSupplier.getAsLong();
            ProfileReport report = buildReport(session, endNanos, turns, endStats, endUnderruns, endCpu, endHeapBytes);
            session.future.complete(report);
        } catch (RuntimeException failure) {
            session.future.completeExceptionally(failure);
        }
    }

    private ProfileReport buildReport(
            ActiveProfile session,
            long endNanos,
            TurnSampler.TurnSummary turns,
            ScreenStats endStats,
            long endUnderruns,
            CpuSnapshot endCpu,
            long endHeapBytes) {
        long elapsedNanos =
                endNanos > session.startNanos ? endNanos - session.startNanos : session.requestedDuration.toNanos();
        double elapsedSeconds = elapsedNanos / NANOS_PER_SECOND;

        long framesSent = Math.max(0L, endStats.framesSent() - session.startStats.framesSent());
        long framesDropped = Math.max(0L, endStats.framesDropped() - session.startStats.framesDropped());
        long underruns = Math.max(0L, endUnderruns - session.startUnderruns);
        long bytesSent = Math.max(0L, endStats.bytesSent() - session.startStats.bytesSent());

        double fps = framesSent / elapsedSeconds;
        double bytesPerSecond = bytesSent / elapsedSeconds;
        double bytesPerViewerPerSecond = endStats.activeViewers() > 0 ? bytesPerSecond / endStats.activeViewers() : 0.0;

        boolean cpuSupported = session.startCpu.supported() && endCpu.supported();
        double broadcastCpu =
                cpuPercent(cpuSupported, session.startCpu.broadcastNanos(), endCpu.broadcastNanos(), elapsedNanos);
        double videoCpu = cpuPercent(cpuSupported, session.startCpu.videoNanos(), endCpu.videoNanos(), elapsedNanos);
        double mediaCpu = cpuPercent(cpuSupported, session.startCpu.mediaNanos(), endCpu.mediaNanos(), elapsedNanos);
        double nettyCpu = cpuPercent(cpuSupported, session.startCpu.nettyNanos(), endCpu.nettyNanos(), elapsedNanos);

        return new ProfileReport(
                session.screenId,
                Duration.ofNanos(elapsedNanos),
                endStats.activeViewers(),
                endStats.pausedViewers(),
                endStats.contentGroups(),
                framesSent,
                framesDropped,
                underruns,
                bytesSent,
                fps,
                bytesPerSecond,
                bytesPerViewerPerSecond,
                turns.sampleCount(),
                turns.medianNanos(),
                turns.p99Nanos(),
                broadcastCpu,
                videoCpu,
                mediaCpu,
                nettyCpu,
                Math.max(0L, session.startHeapBytes),
                Math.max(0L, endHeapBytes));
    }

    private boolean isStopped() {
        lock.lock();
        try {
            return stopped;
        } finally {
            lock.unlock();
        }
    }

    private boolean removeIfMatching(String key, ActiveProfile session) {
        lock.lock();
        try {
            return activeProfiles.remove(key, session);
        } finally {
            lock.unlock();
        }
    }

    private static double cpuPercent(boolean supported, long startCpuNanos, long endCpuNanos, long elapsedNanos) {
        if (!supported || elapsedNanos <= 0L) {
            return -1.0;
        }

        long deltaNanos = Math.max(0L, endCpuNanos - startCpuNanos);

        return (deltaNanos * 100.0) / elapsedNanos;
    }

    private static String normalizeId(String screenId) {
        return screenId.toLowerCase(Locale.ROOT);
    }

    static CpuSnapshot sampleThreadCpu() {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isThreadCpuTimeSupported() || !bean.isThreadCpuTimeEnabled()) {
            return CpuSnapshot.UNSUPPORTED;
        }

        long broadcastNanos = 0L;
        long videoNanos = 0L;
        long mediaNanos = 0L;
        long nettyNanos = 0L;

        ThreadInfo[] infos = bean.getThreadInfo(bean.getAllThreadIds(), 0);

        for (ThreadInfo info : infos) {
            if (info == null) {
                continue;
            }

            String name = info.getThreadName();
            if (name == null) {
                continue;
            }

            long cpuNanos = bean.getThreadCpuTime(info.getThreadId());
            if (cpuNanos < 0L) {
                continue;
            }

            if (name.startsWith(BROADCAST_PREFIX)) {
                broadcastNanos += cpuNanos;
            } else if (name.startsWith(VIDEO_PREFIX)) {
                videoNanos += cpuNanos;
            } else if (name.startsWith(MEDIA_PREFIX)) {
                mediaNanos += cpuNanos;
            } else if (name.toLowerCase(Locale.ROOT).contains("netty")) {
                nettyNanos += cpuNanos;
            }
        }

        return new CpuSnapshot(true, broadcastNanos, videoNanos, mediaNanos, nettyNanos);
    }

    private static long currentHeapUsedBytes() {
        Runtime runtime = Runtime.getRuntime();

        return Math.max(0L, runtime.totalMemory() - runtime.freeMemory());
    }

    record CpuSnapshot(boolean supported, long broadcastNanos, long videoNanos, long mediaNanos, long nettyNanos) {
        static final CpuSnapshot UNSUPPORTED = new CpuSnapshot(false, 0L, 0L, 0L, 0L);
    }

    private record ActiveProfile(
            String screenId,
            Duration requestedDuration,
            TurnSampler sampler,
            long startNanos,
            ScreenStats startStats,
            long startUnderruns,
            CpuSnapshot startCpu,
            long startHeapBytes,
            CompletableFuture<ProfileReport> future) {}
}
