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

package party.maigo.visiondisplay.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.engine.RecordingEngineListener;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.transport.FakeTransport;
import party.maigo.visiondisplay.media.decode.ImageDecoder;
import party.maigo.visiondisplay.media.file.ImageConverter;
import party.maigo.visiondisplay.media.file.ImageResolver;
import party.maigo.visiondisplay.media.gif.DecodedGif;
import party.maigo.visiondisplay.media.gif.GifDecoder;
import party.maigo.visiondisplay.media.url.UrlResolver;
import party.maigo.visiondisplay.media.url.UrlSettings;

final class UnifiedMemoryBudgetTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final System.Logger NOOP_LOGGER = new System.Logger() {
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
    };

    @Test
    void canvasesImagesGifsAndUrlsShareOneUnifiedMemoryBudget(@TempDir Path tempDir) throws Exception {
        long totalLimit = 1024L * 1024L;
        EngineSettings engineSettings = new EngineSettings(
                EngineSettings.DEFAULT_MAX_FPS,
                EngineSettings.DEFAULT_BROADCAST_THREADS,
                EngineSettings.DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                EngineSettings.DEFAULT_BANDWIDTH_TOTAL_BYTES,
                totalLimit,
                EngineSettings.DEFAULT_MAX_SCREENS,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                EngineSettings.DEFAULT_MAP_ID_START,
                EngineSettings.DEFAULT_GROUP_GRACE);
        var engine = new Engine(
                engineSettings,
                PALETTE,
                new FakeTransport(),
                new FakeTaskScheduler(),
                System::nanoTime,
                new RecordingEngineListener(),
                NOOP_LOGGER);
        MemoryBudget sharedBudget = engine.memoryBudget();

        MediaSettings mediaSettings = MediaSettings.defaults();
        UrlSettings loopbackUrlSettings = loopbackUrlSettings();
        var imageResolver =
                new ImageResolver(mediaSettings, Runnable::run, sharedBudget, System::nanoTime, NOOP_LOGGER);
        var urlResolver = new UrlResolver(
                () -> loopbackUrlSettings,
                imageResolver.converter(),
                mediaSettings.maxCacheBytes(),
                sharedBudget,
                Runnable::run,
                Runnable::run,
                System::nanoTime,
                NOOP_LOGGER);
        engine.resolvers().register(imageResolver);
        engine.resolvers().register(urlResolver);

        Path pngFile = tempDir.resolve("sample.png");
        byte[] greenPng = pngBytes(16, 16, 0xFF00FF00);
        ImageIO.write(solidImage(16, 16, 0xFFFF0000), "png", pngFile.toFile());

        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/banner.png", exchange -> {
            exchange.sendResponseHeaders(200, greenPng.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(greenPng);
            }
        });
        server.start();

        try {
            var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.SOUTH, 4, 4);
            var context = new SourceContext(ScreenLayout.create(geometry, 100, 1000), PALETTE);
            FrameProvider imageProvider =
                    imageResolver.resolve(ContentSource.image(pngFile), context).get(5, TimeUnit.SECONDS);
            imageProvider.close();

            long sixteenMaps = Canvas.MAP_BYTES * 16L;
            long afterImage = sharedBudget.usedBytes();
            assertThat(afterImage).isEqualTo(sixteenMaps);

            engine.createScreen("owner", ScreenSpec.builder("s1", geometry).build(), 100);
            engine.setGlobalSource("s1", ContentSource.image(pngFile)).get(5, TimeUnit.SECONDS);

            long afterCanvas = sharedBudget.usedBytes();
            assertThat(afterCanvas).isEqualTo(sixteenMaps * 2L);

            var urlGeometry = new ScreenGeometry(UUID.randomUUID(), 5, 64, 0, ScreenFacing.SOUTH, 2, 2);
            var urlContext = new SourceContext(ScreenLayout.create(urlGeometry, 150, 1500), PALETTE);
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/banner.png";
            FrameProvider urlProvider = urlResolver
                    .resolve(ContentSource.url(UrlTemplate.parse(url), RenderOptions.defaults()), urlContext)
                    .get(5, TimeUnit.SECONDS);
            urlProvider.close();

            long fourMaps = Canvas.MAP_BYTES * 4L;
            long afterUrl = sharedBudget.usedBytes();
            assertThat(afterUrl).isEqualTo(afterCanvas + fourMaps);

            byte[] gifBytes = writeTwoFrameGif(16, 16);
            var gifDecoder = new GifDecoder(
                    mediaSettings.maxImagePixels(),
                    mediaSettings.maxGifFrames(),
                    mediaSettings.maxAnimationMemoryBytes(),
                    sharedBudget,
                    null,
                    imageResolver.converter()::paletteTable);
            DecodedGif decodedGif = gifDecoder.decode(gifBytes, RenderOptions.defaults(), 2, 2, PALETTE);

            long afterGif = sharedBudget.usedBytes();
            assertThat(afterGif).isGreaterThan(afterUrl);
            assertThat(afterGif).isEqualTo(afterUrl + decodedGif.storedBytes());

            var bigGeometry = new ScreenGeometry(UUID.randomUUID(), 10, 64, 0, ScreenFacing.SOUTH, 8, 4);
            engine.createScreen("owner", ScreenSpec.builder("s2", bigGeometry).build(), 200);
            assertThatThrownBy(() -> engine.setGlobalSource("s2", ContentSource.image(pngFile)))
                    .isInstanceOf(SourceRefusedException.class)
                    .hasMessageContaining("total memory budget exceeded");

            decodedGif.release();
            assertThat(sharedBudget.usedBytes()).isEqualTo(afterUrl);

            engine.stop();
            imageResolver.stop();
            urlResolver.stop();
            assertThat(sharedBudget.usedBytes()).isZero();
        } finally {
            server.stop(0);
            engine.stop();
            imageResolver.stop();
            urlResolver.stop();
        }
    }

    @Test
    void urlResolverCacheEvictsAndReleasesAgainstSharedMemoryBudget() throws Exception {
        long limit = Canvas.MAP_BYTES * 2L;
        var sharedBudget = new MemoryBudget(limit);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] pngA = pngBytes(16, 16, 0xFF00FF00);
        byte[] pngB = pngBytes(16, 16, 0xFF0000FF);
        server.createContext("/a.png", exchange -> {
            exchange.sendResponseHeaders(200, pngA.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(pngA);
            }
        });
        server.createContext("/b.png", exchange -> {
            exchange.sendResponseHeaders(200, pngB.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(pngB);
            }
        });
        server.start();

        UrlSettings loopbackUrlSettings = loopbackUrlSettings();
        var converter = new ImageConverter(new ImageDecoder(MediaSettings.DEFAULT_MAX_IMAGE_PIXELS));
        var urlResolver = new UrlResolver(
                () -> loopbackUrlSettings,
                converter,
                MediaSettings.DEFAULT_MAX_CACHE_BYTES,
                sharedBudget,
                Runnable::run,
                Runnable::run,
                System::nanoTime,
                NOOP_LOGGER);

        try {
            var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.SOUTH, 1, 1);
            var context = new SourceContext(ScreenLayout.create(geometry, 100, 1000), PALETTE);
            int port = server.getAddress().getPort();

            FrameProvider providerA = urlResolver
                    .resolve(
                            ContentSource.url(
                                    UrlTemplate.parse("http://127.0.0.1:" + port + "/a.png"), RenderOptions.defaults()),
                            context)
                    .get(5, TimeUnit.SECONDS);
            providerA.close();
            assertThat(sharedBudget.usedBytes()).isEqualTo(Canvas.MAP_BYTES);

            assertThat(sharedBudget.tryAcquire(Canvas.MAP_BYTES)).isTrue();
            assertThat(sharedBudget.usedBytes()).isEqualTo(limit);

            FrameProvider providerB = urlResolver
                    .resolve(
                            ContentSource.url(
                                    UrlTemplate.parse("http://127.0.0.1:" + port + "/b.png"), RenderOptions.defaults()),
                            context)
                    .get(5, TimeUnit.SECONDS);
            providerB.close();
            assertThat(sharedBudget.usedBytes()).isEqualTo(limit);

            urlResolver.stop();
            assertThat(sharedBudget.usedBytes()).isEqualTo(Canvas.MAP_BYTES);

            sharedBudget.release(Canvas.MAP_BYTES);
            assertThat(sharedBudget.usedBytes()).isZero();
        } finally {
            urlResolver.stop();
            server.stop(0);
        }
    }

    private static UrlSettings loopbackUrlSettings() {
        return new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                UrlSettings.DEFAULT_CONNECT_TIMEOUT,
                UrlSettings.DEFAULT_TIMEOUT,
                UrlSettings.DEFAULT_MAX_REDIRECTS,
                UrlSettings.DEFAULT_MAX_CONCURRENT,
                UrlSettings.DEFAULT_MAX_CONCURRENT_PER_HOST,
                UrlSettings.DEFAULT_MIN_REFRESH,
                Set.of(),
                Set.of("127.0.0.1"));
    }

    private static BufferedImage solidImage(int width, int height, int argb) {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb);
            }
        }

        return image;
    }

    private static byte[] pngBytes(int width, int height, int argb) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(solidImage(width, height, argb), "png", out);

        return out.toByteArray();
    }

    private static byte[] writeTwoFrameGif(int width, int height) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            var writer = ImageIO.getImageWritersByFormatName("gif").next();
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);

            for (int color : List.of(0xFFFF0000, 0xFF0000FF)) {
                writer.writeToSequence(new javax.imageio.IIOImage(solidImage(width, height, color), null, null), null);
            }

            writer.endWriteSequence();
            writer.dispose();
        }

        return out.toByteArray();
    }
}
