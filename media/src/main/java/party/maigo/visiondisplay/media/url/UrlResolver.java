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

package party.maigo.visiondisplay.media.url;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.UrlSource;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.media.file.ImageConverter;

/**
 * Resolves {@link UrlSource} entries off the server and broadcast threads with SSRF filtering, conditional caching,
 * SHA-256 deduplication, in-flight coalescing and viewer-gated periodic refresh (P4, P7, P8, P9, P11, S1–S6, S11, S16).
 *
 * <p>Reuses the shared virtual-thread I/O executor and bounded media CPU pool supplied by the plugin composition root.
 * Thread-safe.
 */
public final class UrlResolver implements SourceResolver {
    private static final String TIMER_THREAD_NAME = "VisionDisplay-url-timer";

    record RefreshOutcome(IndexedFrame frame, boolean changed) {}

    private final Supplier<UrlSettings> settingsSupplier;
    private final UrlFetcher fetcher;
    private final ImageConverter converter;
    private final UrlCache cache;
    private final Executor ioExecutor;
    private final Executor mediaExecutor;
    private final BiFunction<Runnable, Duration, Cancellable> refreshScheduler;
    private final @Nullable ScheduledThreadPoolExecutor managedTimer;
    private final Ticker ticker;
    private final System.Logger logger;
    private final Map<UrlCache.Key, CompletableFuture<RefreshOutcome>> inFlight = new ConcurrentHashMap<>();

    /**
     * Creates a production {@code UrlResolver} sharing the plugin I/O and media executors.
     *
     * @param settingsSupplier supplier of active validated URL settings
     * @param converter shared image converter (decoder semaphore + Oklab palette cache)
     * @param maxCacheBytes maximum byte budget of the URL frame cache
     * @param ioExecutor shared virtual-thread I/O executor
     * @param mediaExecutor shared bounded media CPU executor
     * @param ticker monotonic time source
     * @param logger injected logger
     */
    public UrlResolver(
            Supplier<UrlSettings> settingsSupplier,
            ImageConverter converter,
            long maxCacheBytes,
            Executor ioExecutor,
            Executor mediaExecutor,
            Ticker ticker,
            System.Logger logger) {
        this.settingsSupplier = Objects.requireNonNull(settingsSupplier, "settingsSupplier");
        this.fetcher = new UrlFetcher(settingsSupplier, ioExecutor, ticker, logger);
        this.converter = Objects.requireNonNull(converter, "converter");
        this.cache = new UrlCache(maxCacheBytes);
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.managedTimer = createTimer(logger);
        this.refreshScheduler = (task, delay) -> scheduleOnTimer(managedTimer, ioExecutor, task, delay);
    }

    UrlResolver(
            Supplier<UrlSettings> settingsSupplier,
            UrlFetcher fetcher,
            ImageConverter converter,
            UrlCache cache,
            Executor ioExecutor,
            Executor mediaExecutor,
            BiFunction<Runnable, Duration, Cancellable> refreshScheduler,
            Ticker ticker,
            System.Logger logger) {
        this.settingsSupplier = Objects.requireNonNull(settingsSupplier, "settingsSupplier");
        this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
        this.converter = Objects.requireNonNull(converter, "converter");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
        this.refreshScheduler = Objects.requireNonNull(refreshScheduler, "refreshScheduler");
        this.managedTimer = null;
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public boolean supports(ContentSource source) {
        Objects.requireNonNull(source, "source");

        return source instanceof UrlSource;
    }

    @Override
    public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");

        if (!(source instanceof UrlSource urlSource)) {
            throw new IllegalArgumentException(
                    "UrlResolver does not support " + source.getClass().getSimpleName());
        }

        UrlTemplate template = urlSource.template();
        if (template.hasVariables()) {
            return CompletableFuture.failedFuture(
                    new SourceRefusedException("url refused: template variables must be expanded per player"));
        }

        URI uri = parseUri(template.raw());
        int columns = context.layout().columns();
        int rows = context.layout().rows();
        MapPalette palette = context.palette();
        var key = new UrlCache.Key(template.raw(), urlSource.options(), columns, rows, palette.hash());

        return refreshAsync(key, uri, palette)
                .thenApply(
                        outcome -> new UrlFrameProvider(this, key, uri, palette, urlSource.refresh(), outcome.frame()));
    }

    /**
     * Stops the HTTP client and periodic refresh timer using {@code shutdownNow()} and a bounded wait of
     * {@link Engine#SHUTDOWN_WAIT} (P8).
     */
    public void stop() {
        stop(ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos());
    }

    /**
     * Stops the HTTP client and periodic refresh timer using {@code shutdownNow()}, waiting at most until
     * {@code deadlineNanos} (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    public void stop(long deadlineNanos) {
        if (managedTimer != null) {
            managedTimer.shutdownNow();
            try {
                long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());
                if (!managedTimer.awaitTermination(waitNanos, TimeUnit.NANOSECONDS)) {
                    logger.log(System.Logger.Level.WARNING, "VisionDisplay URL timer was still running when stopped");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        fetcher.stop(deadlineNanos);

        for (Map.Entry<UrlCache.Key, CompletableFuture<RefreshOutcome>> entry : List.copyOf(inFlight.entrySet())) {
            if (inFlight.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().completeExceptionally(new SourceLoadException("url load cancelled: resolver stopped"));
            }
        }

        cache.clear();
    }

    UrlSettings settings() {
        return settingsSupplier.get();
    }

    Cancellable scheduleRefresh(Runnable task, Duration delay) {
        return refreshScheduler.apply(task, delay);
    }

    CompletableFuture<RefreshOutcome> refreshAsync(UrlCache.Key key, URI uri, MapPalette palette) {
        var created = new CompletableFuture<RefreshOutcome>();
        CompletableFuture<RefreshOutcome> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) {
            return existing;
        }

        startFetch(key, uri, palette, created);

        return created;
    }

    static RuntimeException translateFailure(Throwable failure) {
        Throwable unwrapped =
                failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;

        if (unwrapped instanceof VisionDisplayException vdException) {
            return vdException;
        }
        if (unwrapped instanceof RejectedExecutionException rejected) {
            return new SourceLoadException("media pool busy: load queue full", rejected);
        }

        return new SourceLoadException("url load failed", unwrapped);
    }

    private void startFetch(UrlCache.Key key, URI uri, MapPalette palette, CompletableFuture<RefreshOutcome> target) {
        UrlCache.Entry cached = cache.lookup(key);
        String etag = cached != null ? cached.etag() : null;
        String lastModified = cached != null ? cached.lastModified() : null;

        try {
            CompletableFuture<RefreshOutcome> ignored = CompletableFuture.supplyAsync(
                            () -> fetchBlocking(uri, etag, lastModified), ioExecutor)
                    .thenCompose(result -> handleFetchResult(key, palette, cached, result))
                    .whenComplete((outcome, failure) -> finishFetch(key, target, outcome, failure));
        } catch (RejectedExecutionException rejected) {
            finishFetch(key, target, null, new SourceLoadException("media pool busy: load queue full", rejected));
        }
    }

    private FetchResult fetchBlocking(URI uri, @Nullable String etag, @Nullable String lastModified) {
        try {
            return fetcher.fetch(uri, etag, lastModified);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("url load interrupted");
        }
    }

    private CompletableFuture<RefreshOutcome> handleFetchResult(
            UrlCache.Key key, MapPalette palette, UrlCache.@Nullable Entry cached, FetchResult result) {
        return switch (result) {
            case FetchResult.NotModified notModified -> {
                if (cached == null) {
                    throw new SourceLoadException("url unreachable: unexpected 304 without cached frame");
                }

                cache.put(key, cached.withValidators(notModified.etag(), notModified.lastModified()));
                yield CompletableFuture.completedFuture(new RefreshOutcome(cached.frame(), false));
            }
            case FetchResult.Modified modified -> {
                byte[] digest = sha256(modified.body());
                if (cached != null && cached.matchesHash(digest)) {
                    cache.put(key, cached.withValidators(modified.etag(), modified.lastModified()));
                    yield CompletableFuture.completedFuture(new RefreshOutcome(cached.frame(), false));
                }

                yield CompletableFuture.supplyAsync(
                        () -> {
                            IndexedFrame frame = converter.convert(
                                    modified.body(), key.options(), key.columns(), key.rows(), palette);
                            cache.put(key, new UrlCache.Entry(frame, modified.etag(), modified.lastModified(), digest));
                            return new RefreshOutcome(frame, true);
                        },
                        mediaExecutor);
            }
        };
    }

    private void finishFetch(
            UrlCache.Key key,
            CompletableFuture<RefreshOutcome> target,
            @Nullable RefreshOutcome outcome,
            @Nullable Throwable failure) {
        inFlight.remove(key, target);

        if (failure != null) {
            target.completeExceptionally(translateFailure(failure));
            return;
        }

        target.complete(Objects.requireNonNull(outcome, "outcome must be present when failure is null"));
    }

    private static URI parseUri(String rawUrl) {
        try {
            return new URI(rawUrl);
        } catch (URISyntaxException ignored) {
            // S11: URISyntaxException.getMessage() quotes its input and may expose a query-string token.
            throw new SourceRefusedException("url refused: not a valid URL");
        }
    }

    private static byte[] sha256(byte[] body) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(body);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static ScheduledThreadPoolExecutor createTimer(System.Logger logger) {
        ThreadFactory factory = Thread.ofPlatform()
                .name(TIMER_THREAD_NAME)
                .daemon(true)
                .uncaughtExceptionHandler((thread, error) ->
                        logger.log(System.Logger.Level.ERROR, "Uncaught error on " + thread.getName(), error))
                .factory();
        var timer = new ScheduledThreadPoolExecutor(1, factory);
        timer.setRemoveOnCancelPolicy(true);

        return timer;
    }

    private static Cancellable scheduleOnTimer(
            ScheduledThreadPoolExecutor timer, Executor ioExecutor, Runnable task, Duration delay) {
        try {
            ScheduledFuture<?> future = timer.schedule(
                    () -> {
                        try {
                            ioExecutor.execute(task);
                        } catch (RejectedExecutionException ignored) {
                            // Plugin shutting down; drop refresh.
                        }
                    },
                    Math.max(1L, delay.toNanos()),
                    TimeUnit.NANOSECONDS);

            return () -> future.cancel(false);
        } catch (RejectedExecutionException ignored) {
            return () -> {};
        }
    }
}
