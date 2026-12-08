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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.ImageSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.media.MediaSettings;

final class ImageResolverTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();

    @Test
    void resolvesLocalPngIntoTileOrderedIndexedFrame(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("sample.png");
        Files.write(file, pngBytes(32, 32, 0xFFFF0000));
        var ticker = new ManualTicker();
        var resolver = new ImageResolver(MediaSettings.defaults(), ticker, new SilentLogger());

        try {
            ImageSource source = ContentSource.image(file, RenderOptions.defaults());
            SourceContext context = sourceContext(1, 1);

            assertThat(resolver.supports(source)).isTrue();
            FrameProvider provider = resolver.resolve(source, context).get(5, TimeUnit.SECONDS);
            assertThat(provider).isInstanceOf(PushedFrameProvider.class);

            var captured = new AtomicReference<@Nullable IndexedFrame>();
            ((PushedFrameProvider) provider).start(new CapturingReceiver(captured));
            provider.close();

            IndexedFrame frame = Objects.requireNonNull(captured.get(), "frame");
            assertThat(frame.columns()).isEqualTo(1);
            assertThat(frame.rows()).isEqualTo(1);
            assertThat(frame.pixels()).hasSize(Canvas.MAP_BYTES);
            for (byte index : frame.pixels()) {
                assertThat(Byte.toUnsignedInt(index)).isGreaterThanOrEqualTo(4);
            }
        } finally {
            resolver.stop();
        }
    }

    @Test
    void refusesLocalFileOverMaxLocalFileBytesBeforeReading(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("oversized.png");
        byte[] bytes = pngBytes(64, 64, 0xFF00FF00);
        Files.write(file, bytes);
        var settings = new MediaSettings(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                Math.max(1L, bytes.length - 1L),
                MediaSettings.DEFAULT_MEDIA_THREADS,
                MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        var resolver = new ImageResolver(settings, new ManualTicker(), new SilentLogger());

        try {
            CompletableFuture<FrameProvider> future =
                    resolver.resolve(ContentSource.image(file, RenderOptions.defaults()), sourceContext(1, 1));

            assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(SourceRefusedException.class);
        } finally {
            resolver.stop();
        }
    }

    @Test
    void deduplicatesConcurrentInFlightLoadsForSameKey(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("concurrent.png");
        Files.write(file, pngBytes(16, 16, 0xFF00AAFF));
        List<Runnable> queuedIo = new ArrayList<>();
        var mediaExecutions = new AtomicInteger();
        Executor countingMedia = task -> {
            mediaExecutions.incrementAndGet();
            task.run();
        };
        var resolver = new ImageResolver(
                MediaSettings.defaults(), new ManualTicker(), new SilentLogger(), queuedIo::add, countingMedia);

        ImageSource source = ContentSource.image(
                file,
                RenderOptions.builder()
                        .fitMode(FitMode.STRETCH)
                        .ditherMode(DitherMode.NONE)
                        .build());
        SourceContext context = sourceContext(1, 1);

        CompletableFuture<FrameProvider> first = resolver.resolve(source, context);
        CompletableFuture<FrameProvider> second = resolver.resolve(source, context);

        assertThat(queuedIo).hasSize(1);
        assertThat(first).isNotDone();
        assertThat(second).isNotDone();

        queuedIo.getFirst().run();

        FrameProvider p1 = first.get(5, TimeUnit.SECONDS);
        FrameProvider p2 = second.get(5, TimeUnit.SECONDS);
        var f1 = new AtomicReference<@Nullable IndexedFrame>();
        var f2 = new AtomicReference<@Nullable IndexedFrame>();
        ((PushedFrameProvider) p1).start(new CapturingReceiver(f1));
        ((PushedFrameProvider) p2).start(new CapturingReceiver(f2));

        assertThat(mediaExecutions.get()).isEqualTo(1);
        assertThat(f1.get()).isSameAs(f2.get());
    }

    @Test
    void failsInFlightFutureWhenResolverStops(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("pending.png");
        Files.write(file, pngBytes(8, 8, 0xFF112233));
        List<Runnable> queuedIo = new ArrayList<>();
        var resolver = new ImageResolver(
                MediaSettings.defaults(), new ManualTicker(), new SilentLogger(), queuedIo::add, Runnable::run);

        CompletableFuture<FrameProvider> pending =
                resolver.resolve(ContentSource.image(file, RenderOptions.defaults()), sourceContext(1, 1));
        assertThat(queuedIo).hasSize(1);

        resolver.stop();

        assertThatThrownBy(() -> pending.get(1, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(SourceLoadException.class);
    }

    @Test
    void sharesDecodedFrameAcrossConcurrentAndRepeatedResolves(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("shared.png");
        Files.write(file, pngBytes(16, 16, 0xFF0000FF));
        var mediaExecutions = new AtomicInteger();
        Executor countingMedia = task -> {
            mediaExecutions.incrementAndGet();
            task.run();
        };
        var resolver = new ImageResolver(
                MediaSettings.defaults(), new ManualTicker(), new SilentLogger(), Runnable::run, countingMedia);

        ImageSource source = ContentSource.image(
                file,
                RenderOptions.builder()
                        .fitMode(FitMode.STRETCH)
                        .ditherMode(DitherMode.NONE)
                        .build());
        SourceContext context = sourceContext(1, 1);

        FrameProvider p1 = resolver.resolve(source, context).get(5, TimeUnit.SECONDS);
        Files.delete(file);
        FrameProvider p2 = resolver.resolve(source, context).get(5, TimeUnit.SECONDS);

        var f1 = new AtomicReference<@Nullable IndexedFrame>();
        var f2 = new AtomicReference<@Nullable IndexedFrame>();
        ((PushedFrameProvider) p1).start(new CapturingReceiver(f1));
        ((PushedFrameProvider) p2).start(new CapturingReceiver(f2));

        assertThat(mediaExecutions.get()).isEqualTo(1);
        assertThat(f1.get()).isSameAs(f2.get());
    }

    @Test
    void evictsLeastRecentlyUsedEntriesWhenCacheExceedsByteBound() {
        var cache = new FrameCache(Canvas.MAP_BYTES * 2L);
        var options = RenderOptions.defaults();
        var k1 = new FrameCache.Key(Path.of("a.png"), options, 1, 1, PALETTE.hash());
        var k2 = new FrameCache.Key(Path.of("b.png"), options, 1, 1, PALETTE.hash());
        var k3 = new FrameCache.Key(Path.of("c.png"), options, 1, 1, PALETTE.hash());
        var f1 = new IndexedFrame(1, 1, new byte[Canvas.MAP_BYTES]);
        var f2 = new IndexedFrame(1, 1, new byte[Canvas.MAP_BYTES]);
        var f3 = new IndexedFrame(1, 1, new byte[Canvas.MAP_BYTES]);

        cache.put(k1, f1);
        cache.put(k2, f2);
        assertThat(cache.lookup(k1)).isSameAs(f1);

        cache.put(k3, f3);

        assertThat(cache.usedBytes()).isEqualTo(Canvas.MAP_BYTES * 2L);
        assertThat(cache.lookup(k1)).isSameAs(f1);
        assertThat(cache.lookup(k2)).isNull();
        assertThat(cache.lookup(k3)).isSameAs(f3);
    }

    @Test
    void failsWithSourceLoadExceptionWhenMediaPoolQueueIsFull(@TempDir Path tempDir) throws Exception {
        ExecutorService mediaPool = ImageResolver.createMediaPool(1, new SilentLogger());
        var resolver = new ImageResolver(
                MediaSettings.defaults(), new ManualTicker(), new SilentLogger(), Runnable::run, mediaPool);
        var workerStarted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var threadInfo = new AtomicReference<@Nullable Thread>();

        try {
            mediaPool.execute(() -> {
                threadInfo.set(Thread.currentThread());
                workerStarted.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThat(workerStarted.await(5, TimeUnit.SECONDS)).isTrue();

            Thread worker = Objects.requireNonNull(threadInfo.get(), "worker");
            assertThat(worker.isDaemon()).isTrue();
            assertThat(worker.getName()).startsWith("VisionDisplay-media-");
            assertThat(worker.getPriority()).isEqualTo(Thread.NORM_PRIORITY - 1);

            List<CompletableFuture<FrameProvider>> futures = new ArrayList<>();
            int total = ImageResolver.MEDIA_QUEUE + 4;
            for (int i = 0; i < total; i++) {
                Path file = tempDir.resolve("img-" + i + ".png");
                Files.write(file, pngBytes(4, 4, 0xFF102030 + i));
                futures.add(resolver.resolve(ContentSource.image(file, RenderOptions.defaults()), sourceContext(1, 1)));
            }

            long rejectedCount = futures.stream()
                    .filter(CompletableFuture::isCompletedExceptionally)
                    .count();
            assertThat(rejectedCount).isGreaterThan(0);

            for (CompletableFuture<FrameProvider> future : futures) {
                if (future.isCompletedExceptionally()) {
                    assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(SourceLoadException.class);
                }
            }
        } finally {
            release.countDown();
            mediaPool.shutdownNow();
            mediaPool.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void stopsAllManagedMediaThreadsOnShutdown(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("shutdown.png");
        Files.write(file, pngBytes(8, 8, 0xFFABCDEF));
        var resolver = new ImageResolver(MediaSettings.defaults(), new ManualTicker(), new SilentLogger());

        resolver.resolve(ContentSource.image(file, RenderOptions.defaults()), sourceContext(1, 1))
                .get(5, TimeUnit.SECONDS);
        resolver.stop();

        List<String> lingering = Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .map(Thread::getName)
                .filter(name -> name.startsWith("VisionDisplay-media-"))
                .toList();

        assertThat(lingering).isEmpty();
    }

    private static SourceContext sourceContext(int columns, int rows) {
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, columns, rows);
        return new SourceContext(ScreenLayout.create(geometry, 1000, 2000), PALETTE);
    }

    private static byte[] pngBytes(int width, int height, int argb) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb);
            }
        }

        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static final class CapturingReceiver implements FrameReceiver {
        private final AtomicReference<@Nullable IndexedFrame> target;

        private CapturingReceiver(AtomicReference<@Nullable IndexedFrame> target) {
            this.target = target;
        }

        @Override
        public void submit(IndexedFrame frame) {
            target.set(frame);
        }

        @Override
        public void fail(RuntimeException failure) {
            throw failure;
        }
    }

    private static final class SilentLogger implements System.Logger {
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
                Level level, @Nullable ResourceBundle bundle, @Nullable String format, @Nullable Object... params) {}
    }
}
