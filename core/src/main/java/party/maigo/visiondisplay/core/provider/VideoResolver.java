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

package party.maigo.visiondisplay.core.provider;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.VideoSource;
import party.maigo.visiondisplay.core.format.VfHeader;
import party.maigo.visiondisplay.core.format.VfReader;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Resolves {@link VideoSource} instances off the server and broadcast threads, owning the bounded
 * {@code VisionDisplay-video-<n>} platform thread pool (P4, P8, P15, P19).
 */
public final class VideoResolver implements SourceResolver {
    /** Default number of platform threads in the video decompression pool (P15). */
    public static final int VIDEO_THREADS = 1;

    private static final Duration DEFAULT_SHUTDOWN_WAIT = Duration.ofSeconds(2);
    private static final String VIDEO_THREAD_PREFIX = "VisionDisplay-video-";
    private static final int VIDEO_QUEUE_CAPACITY = 256;

    private final Ticker ticker;
    private final System.Logger logger;
    private final Executor videoExecutor;
    private final @Nullable ExecutorService managedVideoPool;

    /**
     * Creates a production {@code VideoResolver} managing its bounded {@code VisionDisplay-video-<n>} pool.
     *
     * @param ticker monotonic time source used for shutdown deadlines
     * @param logger injected logger
     */
    public VideoResolver(Ticker ticker, System.Logger logger) {
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.managedVideoPool = createVideoPool(VIDEO_THREADS, logger);
        this.videoExecutor = this.managedVideoPool;
    }

    /**
     * Creates a {@code VideoResolver} backed by a caller-supplied executor (for deterministic unit tests).
     *
     * @param ticker monotonic time source
     * @param logger injected logger
     * @param videoExecutor executor used for opening and read-ahead decoding
     */
    public VideoResolver(Ticker ticker, System.Logger logger, Executor videoExecutor) {
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.managedVideoPool = null;
        this.videoExecutor = Objects.requireNonNull(videoExecutor, "videoExecutor");
    }

    @Override
    public boolean supports(ContentSource source) {
        Objects.requireNonNull(source, "source");

        return source instanceof VideoSource;
    }

    @Override
    public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");

        if (!(source instanceof VideoSource videoSource)) {
            throw new IllegalArgumentException(
                    "VideoResolver does not support " + source.getClass().getSimpleName());
        }

        var future = new CompletableFuture<FrameProvider>();

        try {
            videoExecutor.execute(() -> openVideo(videoSource, context, future));
        } catch (RejectedExecutionException rejected) {
            future.completeExceptionally(new SourceLoadException("video pool busy: queue full", rejected));
        }

        return future;
    }

    /**
     * Stops the managed video pool with {@code shutdownNow()} within the default shutdown wait (P8).
     */
    public void stop() {
        stop(ticker.nanos() + DEFAULT_SHUTDOWN_WAIT.toNanos());
    }

    /**
     * Stops the managed video pool with {@code shutdownNow()}, waiting at most until {@code deadlineNanos} (P8).
     *
     * @param deadlineNanos shared monotonic shutdown deadline from {@link Ticker}
     */
    public void stop(long deadlineNanos) {
        if (managedVideoPool == null) {
            return;
        }

        managedVideoPool.shutdownNow();

        try {
            long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());
            if (!managedVideoPool.awaitTermination(waitNanos, TimeUnit.NANOSECONDS)) {
                logger.log(System.Logger.Level.WARNING, "VisionDisplay video pool was still running when stopped");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void openVideo(VideoSource source, SourceContext context, CompletableFuture<FrameProvider> target) {
        VfReader reader = null;
        try {
            reader = VfReader.open(source.file(), context.palette());
            VfHeader header = reader.header();

            if (header.columns() != context.layout().columns()
                    || header.rows() != context.layout().rows()) {
                reader.close();
                target.completeExceptionally(new InvalidVfException("vf dimensions "
                        + header.columns()
                        + "x"
                        + header.rows()
                        + " do not match screen "
                        + context.layout().columns()
                        + "x"
                        + context.layout().rows()));
                return;
            }

            target.complete(VideoFrameProvider.of(reader, videoExecutor, logger));
        } catch (InvalidVfException invalid) {
            if (reader != null) {
                reader.close();
            }
            target.completeExceptionally(invalid);
        } catch (RuntimeException failure) {
            if (reader != null) {
                reader.close();
            }
            target.completeExceptionally(new SourceLoadException("video load failed", failure));
        }
    }

    private static ExecutorService createVideoPool(int threads, System.Logger logger) {
        ThreadFactory factory = Thread.ofPlatform()
                .name(VIDEO_THREAD_PREFIX, 1)
                .daemon(true)
                .uncaughtExceptionHandler((thread, error) ->
                        logger.log(System.Logger.Level.ERROR, "Uncaught error on " + thread.getName(), error))
                .factory();

        return new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(VIDEO_QUEUE_CAPACITY),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }
}
