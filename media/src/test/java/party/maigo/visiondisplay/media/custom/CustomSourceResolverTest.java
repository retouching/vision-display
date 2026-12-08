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

package party.maigo.visiondisplay.media.custom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.FrameSink;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;

final class CustomSourceResolverTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final MapPalette PALETTE = CoreMapPalette.minecraft1_21();

    @Test
    void supportsOnlyCustomSource() {
        var resolver = new CustomSourceResolver(Runnable::run, Runnable::run, new RecordingLogger());

        try {
            assertThat(resolver.supports(ContentSource.custom(sink -> {}))).isTrue();
            assertThat(resolver.supports(ContentSource.image(Path.of("a.png")))).isFalse();
        } finally {
            resolver.stop();
        }
    }

    @Test
    void runsProducerOnIoExecutorAndConvertsBufferedImageOnMediaExecutor() throws Exception {
        ExecutorService ioExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("VisionDisplay-io-", 1).factory());
        ExecutorService mediaExecutor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("VisionDisplay-media-", 1).daemon(true).factory());
        var resolver = new CustomSourceResolver(ioExecutor, mediaExecutor, new RecordingLogger());
        var received = new CopyOnWriteArrayList<IndexedFrame>();
        var frameLatch = new CountDownLatch(1);
        var producerThread = new AtomicReference<Thread>();
        var conversionThread = new AtomicReference<Thread>();

        try {
            SourceContext context = context(1, 1);
            ContentSource source = ContentSource.custom(sink -> {
                producerThread.set(Thread.currentThread());
                assertThat(sink.width()).isEqualTo(Canvas.MAP_SIZE);
                assertThat(sink.height()).isEqualTo(Canvas.MAP_SIZE);

                sink.submit(solidImage(16, 16, Color.WHITE));
            });

            FrameProvider provider = resolver.resolve(source, context).get(2, TimeUnit.SECONDS);
            assertThat(provider).isInstanceOf(PushedFrameProvider.class);

            ((PushedFrameProvider) provider).start(new FrameReceiver() {
                @Override
                public void submit(IndexedFrame frame) {
                    conversionThread.set(Thread.currentThread());
                    received.add(frame);
                    frameLatch.countDown();
                }

                @Override
                public void fail(RuntimeException failure) {}
            });

            assertThat(frameLatch.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(producerThread.get()).isNotNull();
            assertThat(producerThread.get().isVirtual()).isTrue();
            assertThat(producerThread.get().getName()).startsWith("VisionDisplay-io-");
            assertThat(conversionThread.get()).isNotNull();
            assertThat(conversionThread.get().isVirtual()).isFalse();
            assertThat(conversionThread.get().getName()).startsWith("VisionDisplay-media-");
            assertThat(received).hasSize(1);
            assertThat(received.getFirst().columns()).isEqualTo(1);
            assertThat(received.getFirst().rows()).isEqualTo(1);

            byte[] pixels = received.getFirst().pixels();
            assertThat(pixels).hasSize(Canvas.MAP_BYTES);

            for (byte pixel : pixels) {
                int index = Byte.toUnsignedInt(pixel);
                assertThat(PALETTE.isValidIndex(index)).isTrue();
                assertThat(PALETTE.isTransparent(index)).isFalse();
                int argb = PALETTE.argb(index);
                assertThat((argb >>> 16) & 0xFF).isGreaterThanOrEqualTo(200);
                assertThat((argb >>> 8) & 0xFF).isGreaterThanOrEqualTo(200);
                assertThat(argb & 0xFF).isGreaterThanOrEqualTo(200);
            }

            provider.close();
        } finally {
            resolver.stop();
            ioExecutor.shutdownNow();
            mediaExecutor.shutdownNow();
            ioExecutor.awaitTermination(2, TimeUnit.SECONDS);
            mediaExecutor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void coalescesSupersededBufferedImagesWithAtMostOneInFlightMediaTask() throws Exception {
        Deque<Runnable> mediaTasks = new ArrayDeque<>();
        var resolver = new CustomSourceResolver(Runnable::run, mediaTasks::addLast, new RecordingLogger());
        var sinkRef = new AtomicReference<FrameSink>();
        var received = new CopyOnWriteArrayList<IndexedFrame>();

        FrameProvider provider = resolver.resolve(ContentSource.custom(sinkRef::set), context(1, 1))
                .get(2, TimeUnit.SECONDS);
        ((PushedFrameProvider) provider).start(new FrameReceiver() {
            @Override
            public void submit(IndexedFrame frame) {
                received.add(frame);
            }

            @Override
            public void fail(RuntimeException failure) {}
        });

        FrameSink sink = sinkRef.get();
        assertThat(sink).isNotNull();

        sink.submit(solidImage(8, 8, Color.BLACK));
        sink.submit(solidImage(8, 8, Color.RED));
        sink.submit(solidImage(8, 8, Color.WHITE));

        assertThat(received).isEmpty();
        assertThat(mediaTasks).hasSize(1);

        mediaTasks.removeFirst().run();

        assertThat(mediaTasks).isEmpty();
        assertThat(received).hasSize(1);

        int sampleArgb = PALETTE.argb(Byte.toUnsignedInt(received.getFirst().pixels()[0]));
        assertThat((sampleArgb >>> 16) & 0xFF).isGreaterThanOrEqualTo(200);
        assertThat((sampleArgb >>> 8) & 0xFF).isGreaterThanOrEqualTo(200);
        assertThat(sampleArgb & 0xFF).isGreaterThanOrEqualTo(200);

        provider.close();
    }

    @Test
    void copiesAndConvertsValidIndexedFrameToTileOrder() throws Exception {
        var resolver = new CustomSourceResolver(Runnable::run, Runnable::run, new RecordingLogger());
        var received = new CopyOnWriteArrayList<IndexedFrame>();
        byte leftColor = 12;
        byte rightColor = 24;

        SourceContext context = context(2, 1);
        ContentSource source = ContentSource.custom(sink -> {
            assertThat(sink.width()).isEqualTo(2 * Canvas.MAP_SIZE);
            assertThat(sink.height()).isEqualTo(Canvas.MAP_SIZE);

            byte[] screenRows = new byte[sink.width() * sink.height()];
            for (int y = 0; y < sink.height(); y++) {
                int rowOffset = y * sink.width();
                Arrays.fill(screenRows, rowOffset, rowOffset + Canvas.MAP_SIZE, leftColor);
                Arrays.fill(screenRows, rowOffset + Canvas.MAP_SIZE, rowOffset + sink.width(), rightColor);
            }

            sink.submitIndexed(screenRows);
            Arrays.fill(screenRows, (byte) 4);
        });

        FrameProvider provider = resolver.resolve(source, context).get(2, TimeUnit.SECONDS);
        ((PushedFrameProvider) provider).start(new FrameReceiver() {
            @Override
            public void submit(IndexedFrame frame) {
                received.add(frame);
            }

            @Override
            public void fail(RuntimeException failure) {}
        });

        assertThat(received).hasSize(1);
        byte[] tileOrder = received.getFirst().pixels();
        assertThat(Arrays.copyOfRange(tileOrder, 0, Canvas.MAP_BYTES)).containsOnly(leftColor);
        assertThat(Arrays.copyOfRange(tileOrder, Canvas.MAP_BYTES, 2 * Canvas.MAP_BYTES))
                .containsOnly(rightColor);

        provider.close();
    }

    @Test
    void rejectsIndexedFrameWithWrongLengthOrOutOfRangePaletteIndex() throws Exception {
        var resolver = new CustomSourceResolver(Runnable::run, Runnable::run, new RecordingLogger());
        var sinkRef = new AtomicReference<FrameSink>();

        FrameProvider provider = resolver.resolve(ContentSource.custom(sinkRef::set), context(1, 1))
                .get(2, TimeUnit.SECONDS);
        ((PushedFrameProvider) provider).start(new FrameReceiver() {
            @Override
            public void submit(IndexedFrame frame) {}

            @Override
            public void fail(RuntimeException failure) {}
        });

        FrameSink sink = sinkRef.get();
        assertThat(sink).isNotNull();

        assertThatThrownBy(() -> sink.submitIndexed(new byte[10]))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("length");

        byte[] invalidPalette = new byte[Canvas.MAP_BYTES];
        invalidPalette[42] = (byte) PALETTE.size();
        assertThatThrownBy(() -> sink.submitIndexed(invalidPalette))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("palette");

        provider.close();
    }

    @Test
    void ignoresSubmissionsAfterClose() throws Exception {
        var resolver = new CustomSourceResolver(Runnable::run, Runnable::run, new RecordingLogger());
        var sinkRef = new AtomicReference<FrameSink>();
        var received = new CopyOnWriteArrayList<IndexedFrame>();

        FrameProvider provider = resolver.resolve(ContentSource.custom(sinkRef::set), context(1, 1))
                .get(2, TimeUnit.SECONDS);
        ((PushedFrameProvider) provider).start(new FrameReceiver() {
            @Override
            public void submit(IndexedFrame frame) {
                received.add(frame);
            }

            @Override
            public void fail(RuntimeException failure) {}
        });

        provider.close();
        FrameSink sink = sinkRef.get();
        assertThat(sink).isNotNull();

        sink.submitIndexed(new byte[Canvas.MAP_BYTES]);
        sink.submit(solidImage(8, 8, Color.WHITE));

        assertThat(received).isEmpty();
    }

    @Test
    void reportsProducerExceptionThroughReceiverAndLogsWarning() throws Exception {
        var logger = new RecordingLogger();
        var resolver = new CustomSourceResolver(Runnable::run, Runnable::run, logger);
        var reported = new AtomicReference<RuntimeException>();

        FrameProvider provider = resolver.resolve(
                        ContentSource.custom(sink -> {
                            throw new IllegalStateException("producer crashed");
                        }),
                        context(1, 1))
                .get(2, TimeUnit.SECONDS);
        ((PushedFrameProvider) provider).start(new FrameReceiver() {
            @Override
            public void submit(IndexedFrame frame) {}

            @Override
            public void fail(RuntimeException failure) {
                reported.set(failure);
            }
        });

        assertThat(reported.get())
                .isInstanceOf(SourceLoadException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(logger.warningCount()).isEqualTo(1);
    }

    @Test
    void interruptsBlockedProducerOnClose() throws Exception {
        ExecutorService ioExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("VisionDisplay-io-", 1).factory());
        var resolver = new CustomSourceResolver(ioExecutor, Runnable::run, new RecordingLogger());
        var started = new CountDownLatch(1);
        var interrupted = new AtomicBoolean();
        var exited = new CountDownLatch(1);
        var failed = new AtomicBoolean();

        try {
            FrameProvider provider = resolver.resolve(
                            ContentSource.custom(sink -> {
                                started.countDown();
                                try {
                                    new CountDownLatch(1).await();
                                } catch (InterruptedException ignored) {
                                    interrupted.set(true);
                                    Thread.currentThread().interrupt();
                                } finally {
                                    exited.countDown();
                                }
                            }),
                            context(1, 1))
                    .get(2, TimeUnit.SECONDS);

            ((PushedFrameProvider) provider).start(new FrameReceiver() {
                @Override
                public void submit(IndexedFrame frame) {}

                @Override
                public void fail(RuntimeException failure) {
                    failed.set(true);
                }
            });

            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();

            provider.close();

            assertThat(exited.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(interrupted.get()).isTrue();
            assertThat(failed.get()).isFalse();
        } finally {
            resolver.stop();
            ioExecutor.shutdownNow();
            ioExecutor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void stopCancelsActiveProducersAndRejectsSubsequentResolutions() throws Exception {
        ExecutorService ioExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("VisionDisplay-io-", 1).factory());
        var resolver = new CustomSourceResolver(ioExecutor, Runnable::run, new RecordingLogger());
        var started = new CountDownLatch(1);
        var interrupted = new AtomicBoolean();
        var exited = new CountDownLatch(1);

        try {
            FrameProvider provider = resolver.resolve(
                            ContentSource.custom(sink -> {
                                started.countDown();
                                try {
                                    new CountDownLatch(1).await();
                                } catch (InterruptedException ignored) {
                                    interrupted.set(true);
                                    Thread.currentThread().interrupt();
                                } finally {
                                    exited.countDown();
                                }
                            }),
                            context(1, 1))
                    .get(2, TimeUnit.SECONDS);

            ((PushedFrameProvider) provider).start(new FrameReceiver() {
                @Override
                public void submit(IndexedFrame frame) {}

                @Override
                public void fail(RuntimeException failure) {}
            });

            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();

            resolver.stop();

            assertThat(exited.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(interrupted.get()).isTrue();

            assertThatThrownBy(() -> resolver.resolve(ContentSource.custom(sink -> {}), context(1, 1))
                            .get(2, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(SourceLoadException.class);
        } finally {
            ioExecutor.shutdownNow();
            ioExecutor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    private static BufferedImage solidImage(int width, int height, Color color) {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();

        return image;
    }

    private static SourceContext context(int columns, int rows) {
        var geometry = new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, columns, rows);
        ScreenLayout layout = ScreenLayout.create(geometry, 100, 1_000);

        return new SourceContext(layout, PALETTE);
    }

    private static final class RecordingLogger implements System.Logger {
        private final List<Level> levels = new CopyOnWriteArrayList<>();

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
            levels.add(level);
        }

        @Override
        public void log(
                Level level, @Nullable ResourceBundle bundle, @Nullable String format, @Nullable Object... params) {
            levels.add(level);
        }

        private long warningCount() {
            return levels.stream().filter(level -> level == Level.WARNING).count();
        }
    }
}
