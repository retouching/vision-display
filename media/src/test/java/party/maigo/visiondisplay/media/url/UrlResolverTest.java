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

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlSource;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.canvas.Canvas;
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
import party.maigo.visiondisplay.core.schedule.Cancellable;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.core.viewer.PlayerSnapshot;
import party.maigo.visiondisplay.media.MediaSettings;
import party.maigo.visiondisplay.media.decode.ImageDecoder;
import party.maigo.visiondisplay.media.file.ImageConverter;

final class UrlResolverTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final System.Logger NOOP_LOGGER = new NoopLogger();

    private HttpServer server;
    private ExecutorService ioExecutor;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        port = server.getAddress().getPort();
        ioExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("test-url-io-", 1).factory());
        server.setExecutor(ioExecutor);
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        ioExecutor.shutdownNow();
    }

    @Test
    void clampsRefreshIntervalToMinRefreshAndEmitsNoNewFrameOn304() throws Exception {
        byte[] redPng = pngBytes(16, 16, 0xFFFF0000);
        var requests = new AtomicInteger();

        server.createContext("/banner.png", exchange -> {
            int count = requests.incrementAndGet();
            if (count > 1 && "\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.getResponseHeaders().add("ETag", "\"v1\"");
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }

            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            exchange.sendResponseHeaders(200, redPng.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(redPng);
            }
        });

        var scheduler = new ManualRefreshScheduler();
        UrlSettings settings = new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                3,
                8,
                2,
                Duration.ofSeconds(5),
                Set.of(),
                Set.of());
        UrlResolver resolver = createResolver(settings, scheduler);

        try {
            UrlSource source = ContentSource.url(
                    UrlTemplate.parse("http://127.0.0.1:" + port + "/banner.png?token=secret-query-99"),
                    Duration.ofSeconds(1),
                    RenderOptions.defaults());

            FrameProvider provider = resolver.resolve(source, sourceContext()).get(5, TimeUnit.SECONDS);
            assertThat(provider).isInstanceOf(PushedFrameProvider.class);
            assertThat(provider.toString()).doesNotContain("secret-query-99");
            assertThat(provider.toString()).contains("http://127.0.0.1:" + port + "/banner.png");

            var frames = new CopyOnWriteArrayList<IndexedFrame>();
            var failures = new CopyOnWriteArrayList<RuntimeException>();
            var pushed = (PushedFrameProvider) provider;

            pushed.start(new RecordingReceiver(frames, failures));

            assertThat(frames).hasSize(1);
            assertThat(frames.getFirst().pixels()).hasSize(Canvas.MAP_BYTES);
            assertThat(scheduler.scheduledDelays()).containsExactly(Duration.ofSeconds(5));

            var done = new CountDownLatch(1);
            scheduler.setOnSchedule(done::countDown);
            scheduler.runNext();
            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(requests.get()).isEqualTo(2);
            assertThat(frames).hasSize(1);
            assertThat(failures).isEmpty();
            assertThat(scheduler.scheduledDelays()).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(5));

            pushed.onNoViewers();
            assertThat(scheduler.lastCancelled()).isTrue();

            pushed.onActiveViewers();
            assertThat(scheduler.scheduledDelays()).hasSize(3);

            pushed.close();
        } finally {
            resolver.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void backsOffExponentiallyOnRefreshFailureAndResetsOnRecovery() throws Exception {
        byte[] redPng = pngBytes(16, 16, 0xFFFF0000);
        byte[] bluePng = pngBytes(16, 16, 0xFF0000FF);
        var mode = new AtomicReference<>("red");

        server.createContext("/live.png", exchange -> {
            String current = mode.get();
            if ("fail".equals(current)) {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
                return;
            }

            byte[] payload = "red".equals(current) ? redPng : bluePng;
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });

        var scheduler = new ManualRefreshScheduler();
        UrlResolver resolver = createResolver(UrlSettings.defaults(), scheduler);

        try {
            UrlSource source = ContentSource.url(
                    UrlTemplate.parse("http://127.0.0.1:" + port + "/live.png"),
                    Duration.ofSeconds(5),
                    RenderOptions.defaults());
            var pushed = (PushedFrameProvider)
                    resolver.resolve(source, sourceContext()).get(5, TimeUnit.SECONDS);

            var frames = new CopyOnWriteArrayList<IndexedFrame>();
            var failures = new CopyOnWriteArrayList<RuntimeException>();
            pushed.start(new RecordingReceiver(frames, failures));

            assertThat(scheduler.scheduledDelays()).containsExactly(Duration.ofSeconds(5));

            mode.set("fail");
            triggerAndWaitForReschedule(scheduler);
            assertThat(failures).hasSize(1);
            assertThat(scheduler.scheduledDelays().getLast()).isEqualTo(Duration.ofSeconds(10));

            triggerAndWaitForReschedule(scheduler);
            assertThat(failures).hasSize(2);
            assertThat(scheduler.scheduledDelays().getLast()).isEqualTo(Duration.ofSeconds(20));

            mode.set("blue");
            triggerAndWaitForReschedule(scheduler);
            assertThat(frames).hasSize(2);
            assertThat(scheduler.scheduledDelays().getLast()).isEqualTo(Duration.ofSeconds(5));

            pushed.close();
        } finally {
            resolver.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void emitsNoNewFrameWhen200ReturnsIdenticalBytes() throws Exception {
        byte[] redPng = pngBytes(16, 16, 0xFFFF0000);
        server.createContext("/same.png", exchange -> {
            exchange.sendResponseHeaders(200, redPng.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(redPng);
            }
        });

        var scheduler = new ManualRefreshScheduler();
        UrlResolver resolver = createResolver(UrlSettings.defaults(), scheduler);

        try {
            UrlSource source = ContentSource.url(
                    UrlTemplate.parse("http://127.0.0.1:" + port + "/same.png"),
                    Duration.ofSeconds(5),
                    RenderOptions.defaults());
            var pushed = (PushedFrameProvider)
                    resolver.resolve(source, sourceContext()).get(5, TimeUnit.SECONDS);

            var frames = new CopyOnWriteArrayList<IndexedFrame>();
            var failures = new CopyOnWriteArrayList<RuntimeException>();
            pushed.start(new RecordingReceiver(frames, failures));

            triggerAndWaitForReschedule(scheduler);

            assertThat(frames).hasSize(1);
            assertThat(failures).isEmpty();

            pushed.close();
        } finally {
            resolver.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void engineAndUrlResolverExpandGlobalTemplatePerViewerAndDeliverDistinctImages() throws Exception {
        byte[] redPng = pngBytes(16, 16, 0xFFFF0000);
        byte[] bluePng = pngBytes(16, 16, 0xFF0000FF);
        UUID world = UUID.randomUUID();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        server.createContext("/player/" + alice + "/Alice.png", exchange -> {
            exchange.sendResponseHeaders(200, redPng.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(redPng);
            }
        });
        server.createContext("/player/" + bob + "/Bob.png", exchange -> {
            exchange.sendResponseHeaders(200, bluePng.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bluePng);
            }
        });

        var scheduler = new ManualRefreshScheduler();
        UrlResolver resolver = createResolver(UrlSettings.defaults(), scheduler);
        var transport = new FakeTransport();
        var listener = new RecordingEngineListener();
        var engine = new Engine(
                EngineSettings.defaults(),
                PALETTE,
                transport,
                new FakeTaskScheduler(),
                System::nanoTime,
                listener,
                NOOP_LOGGER);
        engine.resolvers().register(resolver);
        engine.start();

        try {
            var geometry = new ScreenGeometry(world, 0, 64, 0, ScreenFacing.SOUTH, 1, 1);
            engine.createScreen("owner", ScreenSpec.builder("avatars", geometry).build(), 100);
            engine.setGlobalSource(
                            "avatars",
                            ContentSource.url(
                                    UrlTemplate.parse("http://127.0.0.1:" + port + "/player/{uuid}/{name}.png"),
                                    RenderOptions.defaults()))
                    .join();

            engine.onPlayerSample(new PlayerSnapshot(alice, "Alice", world, 0.5, 64.5, 5.5));
            engine.onPlayerSample(new PlayerSnapshot(bob, "Bob", world, 1.5, 64.5, 5.5));

            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while ((transport.sentPatchesFor(alice).isEmpty()
                            || transport.sentPatchesFor(bob).isEmpty()
                            || transport.sentPatchesFor(alice).getLast().indices()[0] == 0
                            || transport.sentPatchesFor(bob).getLast().indices()[0] == 0)
                    && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }

            assertThat(listener.errors()).isEmpty();
            assertThat(transport.sentPatchesFor(alice)).isNotEmpty();
            assertThat(transport.sentPatchesFor(bob)).isNotEmpty();
            byte alicePixel = transport.sentPatchesFor(alice).getLast().indices()[0];
            byte bobPixel = transport.sentPatchesFor(bob).getLast().indices()[0];
            assertThat(alicePixel).isNotZero();
            assertThat(bobPixel).isNotZero();
            assertThat(alicePixel).isNotEqualTo(bobPixel);
        } finally {
            engine.stop();
            resolver.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    private UrlResolver createResolver(UrlSettings settings, ManualRefreshScheduler scheduler) {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        var filter = new AddressFilter(host -> List.of(loopback), address -> true);
        var fetcher = new UrlFetcher(() -> settings, filter, ioExecutor, System::nanoTime, NOOP_LOGGER);
        var converter = new ImageConverter(new ImageDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS, new Semaphore(MediaSettings.DEFAULT_MAX_IMAGE_PIXELS * 4)));
        var cache = new UrlCache(MediaSettings.DEFAULT_MAX_CACHE_BYTES);

        return new UrlResolver(
                () -> settings,
                fetcher,
                converter,
                cache,
                ioExecutor,
                Runnable::run,
                scheduler::schedule,
                System::nanoTime,
                NOOP_LOGGER);
    }

    private static void triggerAndWaitForReschedule(ManualRefreshScheduler scheduler) throws InterruptedException {
        var nextScheduled = new CountDownLatch(1);
        scheduler.setOnSchedule(nextScheduled::countDown);
        scheduler.runNext();
        assertThat(nextScheduled.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private static SourceContext sourceContext() {
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 1, 1);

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

    private static final class RecordingReceiver implements FrameReceiver {
        private final List<IndexedFrame> frames;
        private final List<RuntimeException> failures;

        private RecordingReceiver(List<IndexedFrame> frames, List<RuntimeException> failures) {
            this.frames = frames;
            this.failures = failures;
        }

        @Override
        public void submit(IndexedFrame frame) {
            frames.add(frame);
        }

        @Override
        public void fail(RuntimeException failure) {
            failures.add(failure);
        }
    }

    private static final class ManualRefreshScheduler {
        private final List<Duration> delays = new CopyOnWriteArrayList<>();
        private final AtomicReference<@Nullable Runnable> nextTask = new AtomicReference<>();
        private final AtomicBoolean lastCancelled = new AtomicBoolean();
        private final AtomicReference<@Nullable Runnable> onSchedule = new AtomicReference<>();

        Cancellable schedule(Runnable task, Duration delay) {
            delays.add(delay);
            nextTask.set(task);
            var cancelled = new AtomicBoolean();
            lastCancelled.set(false);
            Runnable callback = onSchedule.getAndSet(null);
            if (callback != null) {
                callback.run();
            }

            return () -> {
                cancelled.set(true);
                lastCancelled.set(true);
                nextTask.compareAndSet(task, null);
            };
        }

        void setOnSchedule(Runnable callback) {
            onSchedule.set(callback);
        }

        void runNext() {
            Runnable task = nextTask.getAndSet(null);
            assertThat(task).as("scheduled refresh task").isNotNull();
            java.util.Objects.requireNonNull(task, "scheduled refresh task").run();
        }

        List<Duration> scheduledDelays() {
            return new ArrayList<>(delays);
        }

        boolean lastCancelled() {
            return lastCancelled.get();
        }
    }

    private static final class NoopLogger implements System.Logger {
        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String msg, Throwable thrown) {}

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String format, Object... params) {}
    }
}
