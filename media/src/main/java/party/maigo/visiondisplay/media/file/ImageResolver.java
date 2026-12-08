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

package party.maigo.visiondisplay.media.file;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.ImageSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.media.MediaSettings;
import party.maigo.visiondisplay.media.decode.ImageDecoder;
import party.maigo.visiondisplay.media.gif.DecodedGif;
import party.maigo.visiondisplay.media.gif.GifDecoder;
import party.maigo.visiondisplay.media.gif.GifFrameProvider;

/**
 * Resolves local {@link ImageSource} files off the server and broadcast threads, deduplicating in-flight loads and
 * sharing decoded frames through a byte-bounded LRU cache (P1, P4, P7, P8, P9, P18).
 *
 * <p>File I/O runs on named virtual threads ({@code VisionDisplay-io-<n>}) and CPU decoding/scaling/quantisation runs
 * on a bounded platform pool ({@code VisionDisplay-media-<n>}, daemon, priority {@code NORM_PRIORITY - 1}, queue
 * capacity {@link #MEDIA_QUEUE}). Thread-safe.
 */
public final class ImageResolver implements SourceResolver {
    /** Bounded queue capacity of the media CPU thread pool (P4, P18). */
    public static final int MEDIA_QUEUE = 32;

    /** Maximum wall-clock timeout for loading and converting a local still image (P8). */
    public static final Duration LOAD_TIMEOUT = Duration.ofSeconds(10);

    private static final String IO_THREAD_PREFIX = "VisionDisplay-io-";
    private static final String MEDIA_THREAD_PREFIX = "VisionDisplay-media-";

    private final MediaSettings settings;
    private final Ticker ticker;
    private final System.Logger logger;
    private final BoundedFileReader fileReader;
    private final ImageConverter converter;
    private final GifDecoder gifDecoder;
    private final FrameCache cache;
    private final Map<FrameCache.Key, CompletableFuture<DecodedAsset>> inFlight = new ConcurrentHashMap<>();
    private final Executor ioExecutor;
    private final Executor mediaExecutor;
    private final @Nullable ExecutorService managedIoExecutor;
    private final @Nullable ExecutorService managedMediaExecutor;

    /**
     * Creates a production {@code ImageResolver} managing its own virtual-thread I/O executor and bounded media pool.
     *
     * @param settings validated media settings
     * @param ticker monotonic time source used for shutdown deadlines
     * @param logger injected logger
     */
    public ImageResolver(MediaSettings settings, Ticker ticker, System.Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.fileReader = new BoundedFileReader();
        Semaphore decodePermits = decodeSemaphore(settings);
        MemoryBudget budget = new MemoryBudget(settings.maxCacheBytes());
        this.converter = new ImageConverter(new ImageDecoder(settings.maxImagePixels(), decodePermits));
        this.gifDecoder = createGifDecoder(settings, decodePermits, budget, this.converter);
        this.cache = new FrameCache(settings.maxCacheBytes(), budget);
        this.managedIoExecutor = createIoExecutor();
        this.managedMediaExecutor = createMediaPool(settings.mediaThreads(), logger);
        this.ioExecutor = this.managedIoExecutor;
        this.mediaExecutor = this.managedMediaExecutor;
    }

    /**
     * Creates a production {@code ImageResolver} reusing an external virtual-thread I/O executor while managing the
     * single bounded media CPU pool (P7, P8, P18).
     *
     * @param settings validated media settings
     * @param ioExecutor shared virtual-thread I/O executor owned by the caller
     * @param ticker monotonic time source used for shutdown deadlines
     * @param logger injected logger
     */
    public ImageResolver(MediaSettings settings, Executor ioExecutor, Ticker ticker, System.Logger logger) {
        this(settings, ioExecutor, new MemoryBudget(settings.maxCacheBytes()), ticker, logger);
    }

    /**
     * Creates a production {@code ImageResolver} reusing an external virtual-thread I/O executor and unified S17
     * {@link MemoryBudget} while managing the single bounded media CPU pool (P7, P8, P18, S17).
     *
     * @param settings validated media settings
     * @param ioExecutor shared virtual-thread I/O executor owned by the caller
     * @param memoryBudget unified S17 memory budget shared across canvases, caches and animations
     * @param ticker monotonic time source used for shutdown deadlines
     * @param logger injected logger
     */
    public ImageResolver(
            MediaSettings settings,
            Executor ioExecutor,
            MemoryBudget memoryBudget,
            Ticker ticker,
            System.Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.fileReader = new BoundedFileReader();
        Semaphore decodePermits = decodeSemaphore(settings);
        Objects.requireNonNull(memoryBudget, "memoryBudget");
        this.converter = new ImageConverter(new ImageDecoder(settings.maxImagePixels(), decodePermits));
        this.gifDecoder = createGifDecoder(settings, decodePermits, memoryBudget, this.converter);
        this.cache = new FrameCache(settings.maxCacheBytes(), memoryBudget);
        this.managedIoExecutor = null;
        this.managedMediaExecutor = createMediaPool(settings.mediaThreads(), logger);
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = this.managedMediaExecutor;
    }

    ImageResolver(
            MediaSettings settings, Ticker ticker, System.Logger logger, Executor ioExecutor, Executor mediaExecutor) {
        this(settings, new MemoryBudget(settings.maxCacheBytes()), ticker, logger, ioExecutor, mediaExecutor);
    }

    ImageResolver(
            MediaSettings settings,
            MemoryBudget memoryBudget,
            Ticker ticker,
            System.Logger logger,
            Executor ioExecutor,
            Executor mediaExecutor) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.fileReader = new BoundedFileReader();
        Semaphore decodePermits = decodeSemaphore(settings);
        Objects.requireNonNull(memoryBudget, "memoryBudget");
        this.converter = new ImageConverter(new ImageDecoder(settings.maxImagePixels(), decodePermits));
        this.gifDecoder = createGifDecoder(settings, decodePermits, memoryBudget, this.converter);
        this.cache = new FrameCache(settings.maxCacheBytes(), memoryBudget);
        this.managedIoExecutor = null;
        this.managedMediaExecutor = null;
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
    }

    /**
     * Returns the bounded media CPU executor owned by this resolver so other resolvers can share it without creating a
     * second pool (P7, P8, P18).
     *
     * @return the bounded media executor
     */
    public Executor mediaExecutor() {
        return mediaExecutor;
    }

    /**
     * Returns the shared {@link ImageConverter} so other resolvers reuse the same decoder semaphore and Oklab palette
     * table cache (P9, S6).
     *
     * @return the shared image converter
     */
    public ImageConverter converter() {
        return converter;
    }

    @Override
    public boolean supports(ContentSource source) {
        Objects.requireNonNull(source, "source");

        return source instanceof ImageSource;
    }

    @Override
    public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");

        if (!(source instanceof ImageSource imageSource)) {
            throw new IllegalArgumentException(
                    "ImageResolver does not support " + source.getClass().getSimpleName());
        }

        int columns = context.layout().columns();
        int rows = context.layout().rows();
        MapPalette palette = context.palette();
        var key = new FrameCache.Key(imageSource.file(), imageSource.options(), columns, rows, palette.hash());

        IndexedFrame cached = cache.lookup(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(new StaticImageProvider(cached));
        }

        return resolveAsset(key, palette).thenApply(ImageResolver::toProvider);
    }

    private CompletableFuture<DecodedAsset> resolveAsset(FrameCache.Key key, MapPalette palette) {
        var created = new CompletableFuture<DecodedAsset>();
        CompletableFuture<DecodedAsset> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) {
            return existing;
        }

        startLoad(key, palette, created);

        return created;
    }

    private void startLoad(FrameCache.Key key, MapPalette palette, CompletableFuture<DecodedAsset> target) {
        Path file = key.file();
        RenderOptions options = key.options();
        int columns = key.columns();
        int rows = key.rows();

        try {
            CompletableFuture<DecodedAsset> ignored = CompletableFuture.supplyAsync(
                            () -> fileReader.readBounded(file, settings.maxLocalFileBytes()), ioExecutor)
                    .thenApplyAsync(bytes -> decodeAsset(bytes, options, columns, rows, palette), mediaExecutor)
                    .orTimeout(LOAD_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                    .whenComplete((asset, failure) -> dispatchFinishLoad(key, target, asset, failure));
        } catch (RejectedExecutionException rejected) {
            finishLoad(key, target, null, new SourceLoadException("media pool busy: load queue full", rejected));
        }
    }

    private void dispatchFinishLoad(
            FrameCache.Key key,
            CompletableFuture<DecodedAsset> target,
            @Nullable DecodedAsset asset,
            @Nullable Throwable failure) {
        if (failure instanceof TimeoutException) {
            try {
                ioExecutor.execute(() -> finishLoad(key, target, asset, failure));
                return;
            } catch (RejectedExecutionException rejected) {
                finishLoad(key, target, asset, failure);
                return;
            }
        }

        finishLoad(key, target, asset, failure);
    }

    private DecodedAsset decodeAsset(byte[] bytes, RenderOptions options, int columns, int rows, MapPalette palette) {
        if (GifDecoder.isGif(bytes)) {
            DecodedGif decoded = gifDecoder.decode(bytes, options, columns, rows, palette);
            if (decoded.frameCount() > 1) {
                return new AnimatedAsset(decoded);
            }

            IndexedFrame single = decoded.firstFrameAsIndexed();
            decoded.release();
            return new StaticAsset(single);
        }

        return new StaticAsset(converter.convert(bytes, options, columns, rows, palette));
    }

    private void finishLoad(
            FrameCache.Key key,
            CompletableFuture<DecodedAsset> target,
            @Nullable DecodedAsset asset,
            @Nullable Throwable failure) {
        inFlight.remove(key, target);

        if (failure != null) {
            target.completeExceptionally(translateFailure(failure));
            return;
        }

        DecodedAsset resolved = Objects.requireNonNull(asset, "asset must be present when failure is null");
        if (resolved instanceof StaticAsset staticAsset) {
            cache.put(key, staticAsset.frame());
        }
        target.complete(resolved);
    }

    private static FrameProvider toProvider(DecodedAsset asset) {
        return switch (asset) {
            case StaticAsset staticAsset -> new StaticImageProvider(staticAsset.frame());
            case AnimatedAsset animated -> {
                DecodedGif gif = animated.gif();
                // Retain for additional concurrent waiters; the first provider takes the initial reference.
                if (animated.claimInitialRef()) {
                    yield new GifFrameProvider(gif);
                }
                if (gif.retain()) {
                    yield new GifFrameProvider(gif);
                }
                throw new SourceLoadException("animated GIF was already released");
            }
        };
    }

    private static GifDecoder createGifDecoder(
            MediaSettings settings, Semaphore decodePermits, MemoryBudget budget, ImageConverter converter) {
        return new GifDecoder(
                settings.maxImagePixels(),
                settings.maxGifFrames(),
                settings.maxAnimationMemoryBytes(),
                budget,
                decodePermits,
                converter::paletteTable);
    }

    /**
     * Stops managed I/O and media executors with {@code shutdownNow()} and a shared bounded wait of
     * {@link Engine#SHUTDOWN_WAIT} (P8).
     */
    public void stop() {
        stop(ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos());
    }

    /**
     * Stops managed I/O and media executors with {@code shutdownNow()}, waiting at most until {@code deadlineNanos}.
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    public void stop(long deadlineNanos) {
        if (managedMediaExecutor != null) {
            stopExecutor(managedMediaExecutor, "VisionDisplay media pool", deadlineNanos);
        }
        if (managedIoExecutor != null) {
            stopExecutor(managedIoExecutor, "VisionDisplay io executor", deadlineNanos);
        }

        for (Map.Entry<FrameCache.Key, CompletableFuture<DecodedAsset>> entry : List.copyOf(inFlight.entrySet())) {
            if (inFlight.remove(entry.getKey(), entry.getValue())) {
                entry.getValue()
                        .completeExceptionally(new SourceLoadException("image load cancelled: resolver stopped"));
            }
        }

        cache.clear();
    }

    // P18 requires media pool threads to run one priority step below normal so decoding yields to server ticks.
    @SuppressWarnings("ThreadPriorityCheck")
    static ExecutorService createMediaPool(int threads, System.Logger logger) {
        ThreadFactory factory = Thread.ofPlatform()
                .name(MEDIA_THREAD_PREFIX, 1)
                .daemon(true)
                .priority(Thread.NORM_PRIORITY - 1)
                .uncaughtExceptionHandler((thread, error) ->
                        logger.log(System.Logger.Level.ERROR, "Uncaught error on " + thread.getName(), error))
                .factory();

        return new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(MEDIA_QUEUE),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    private static Throwable translateFailure(Throwable failure) {
        Throwable unwrapped =
                failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;

        if (unwrapped instanceof VisionDisplayException) {
            return unwrapped;
        }
        if (unwrapped instanceof RejectedExecutionException rejected) {
            return new SourceLoadException("media pool busy: load queue full", rejected);
        }
        if (unwrapped instanceof TimeoutException timeout) {
            return new SourceLoadException("image load timed out after " + LOAD_TIMEOUT, timeout);
        }

        return new SourceLoadException("image load failed", unwrapped);
    }

    private void stopExecutor(ExecutorService executor, String name, long deadlineNanos) {
        executor.shutdownNow();

        try {
            long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());
            if (!executor.awaitTermination(waitNanos, TimeUnit.NANOSECONDS)) {
                logger.log(System.Logger.Level.WARNING, "{0} was still running when the plugin stopped", name);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static ExecutorService createIoExecutor() {
        ThreadFactory factory = Thread.ofVirtual().name(IO_THREAD_PREFIX, 1).factory();

        return Executors.newThreadPerTaskExecutor(factory);
    }

    private static Semaphore decodeSemaphore(MediaSettings settings) {
        long totalPermits = (long) settings.maxImagePixels() * ImageDecoder.DECODE_PERMIT_FACTOR;
        int cappedPermits = (int) Math.min(Integer.MAX_VALUE, totalPermits);

        return new Semaphore(cappedPermits);
    }

    private sealed interface DecodedAsset permits StaticAsset, AnimatedAsset {}

    private record StaticAsset(IndexedFrame frame) implements DecodedAsset {}

    private static final class AnimatedAsset implements DecodedAsset {
        private final DecodedGif gif;
        private final AtomicBoolean claimed = new AtomicBoolean();

        private AnimatedAsset(DecodedGif gif) {
            this.gif = gif;
        }

        private DecodedGif gif() {
            return gif;
        }

        private boolean claimInitialRef() {
            return claimed.compareAndSet(false, true);
        }
    }
}
