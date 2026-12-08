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

package party.maigo.visiondisplay.plugin.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;

final class ScreenStorageTest {
    @Test
    void savesAndReloadsScreensAndPreservesInvalidEntries(@TempDir Path tempDir) throws IOException {
        Path screensFile = tempDir.resolve("screens.yml");
        Files.writeString(screensFile, """
                screens:
                  broken:
                    world: world
                    origin: [1, 2]
                    facing: north
                    size: 999x999
                """);
        var logger = noopLogger();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        storage.load();

        storage.recordCreated(new PersistedScreen(
                "hall",
                "world",
                10,
                70,
                -5,
                ScreenFacing.NORTH,
                4,
                3,
                new PersistedImageSource("banner.png", FitMode.FILL, DitherMode.BAYER, 128)));

        String written = Files.readString(screensFile);
        assertThat(written).contains("hall:").contains("broken:");

        var reloaded = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        reloaded.load();

        assertThat(reloaded.screens()).hasSize(1);
        PersistedScreen hall = reloaded.screens().getFirst();
        assertThat(hall.id()).isEqualTo("hall");
        assertThat(hall.columns()).isEqualTo(4);
        assertThat(hall.rows()).isEqualTo(3);
        assertThat(hall.source())
                .isEqualTo(new PersistedImageSource("banner.png", FitMode.FILL, DitherMode.BAYER, 128));
    }

    @Test
    void savesAndReloadsUrlSourceAndRedactsQueryInToString(@TempDir Path tempDir) throws IOException {
        String rawUrl = "https://cdn.example.com/map.png?token=secret-token-99";
        var logger = noopLogger();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        var urlSource =
                new PersistedUrlSource(rawUrl, java.time.Duration.ofSeconds(30), FitMode.FILL, DitherMode.BAYER, 128);

        assertThat(urlSource.toString()).doesNotContain("secret-token-99");
        assertThat(urlSource.toString()).contains("https://cdn.example.com/map.png");

        storage.recordCreated(new PersistedScreen("board", "world", 1, 64, 2, ScreenFacing.SOUTH, 2, 2, urlSource));

        var reloaded = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        reloaded.load();

        assertThat(reloaded.screens()).hasSize(1);
        assertThat(reloaded.screens().getFirst().source()).isEqualTo(urlSource);
    }

    @Test
    void keepsThePreviousFileWhenTheWriteFails(@TempDir Path tempDir) throws IOException {
        Path screensFile = tempDir.resolve("screens.yml");
        String original = """
                screens:
                  lobby:
                    world: world
                    origin: [0, 64, 0]
                    facing: south
                    size: 2x2
                    glowing: true
                """;
        Files.writeString(screensFile, original);
        var logger = noopLogger();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger, (path, content) -> {
            throw new UncheckedIOException(new IOException("disk full"));
        });
        storage.load();

        storage.recordCreated(new PersistedScreen("hall", "world", 10, 70, 0, ScreenFacing.NORTH, 4, 3, null));

        assertThat(Files.readString(screensFile)).isEqualTo(original);
        assertThat(storage.screens()).extracting(PersistedScreen::id).containsExactly("lobby", "hall");
    }

    @Test
    void neverOverwritesAFileItCouldNotRead(@TempDir Path tempDir) throws IOException {
        Path screensFile = tempDir.resolve("screens.yml");
        String corrupted = "screens:\n  hall: [unclosed\n";
        Files.writeString(screensFile, corrupted);
        var logger = noopLogger();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);

        storage.load();
        storage.recordCreated(new PersistedScreen("newScreen", "world", 1, 2, 3, ScreenFacing.EAST, 1, 1, null));

        assertThat(storage.isReadFailed()).isTrue();
        assertThat(Files.readString(screensFile)).isEqualTo(corrupted);
    }

    @Test
    void keepsAScreenWhoseWorldIsNotLoaded(@TempDir Path tempDir) throws IOException {
        Path screensFile = tempDir.resolve("screens.yml");
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        var logger = noopLogger();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        storage.recordCreated(
                new PersistedScreen("nether_wall", "world_nether", 5, 64, 5, ScreenFacing.WEST, 3, 2, null));
        storage.recordCreated(new PersistedScreen("overworld_wall", "world", 0, 64, 0, ScreenFacing.NORTH, 2, 2, null));

        UUID overworldId = UUID.randomUUID();
        UUID netherId = UUID.randomUUID();
        var service = new FakeScreenService();

        storage.restore(service::createWithoutOwner, name -> "world".equals(name) ? overworldId : null, mediaRoot);

        assertThat(service.screen("overworld_wall")).isPresent();
        assertThat(service.screen("nether_wall")).isEmpty();
        assertThat(Files.readString(screensFile)).contains("nether_wall:");

        storage.onWorldLoad("world_nether", netherId, service::createWithoutOwner, service, mediaRoot);

        assertThat(service.screen("nether_wall")).isPresent();
        assertThat(service.screen("nether_wall").orElseThrow().geometry().world())
                .isEqualTo(netherId);

        storage.onWorldUnload("world_nether", service);

        assertThat(service.screen("nether_wall")).isEmpty();
        assertThat(service.screen("overworld_wall")).isPresent();
        assertThat(storage.pendingScreensForWorld("world_nether"))
                .extracting(PersistedScreen::id)
                .containsExactly("nether_wall");
        assertThat(Files.readString(screensFile)).contains("nether_wall:");
    }

    @Test
    void persistsAndRestoresVideoSourceWithLoopFlag(@TempDir Path tempDir) throws IOException {
        Path mediaRoot = tempDir.resolve("media");
        Files.createDirectories(mediaRoot);
        Files.write(mediaRoot.resolve("demo.vf"), new byte[] {'V', 'D', 'F', 0});

        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, noopLogger());
        storage.recordCreated(new PersistedScreen(
                "cinema", "world", 10, 64, 20, ScreenFacing.NORTH, 2, 1, PersistedSource.video("demo.vf", true)));

        var reloaded = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, noopLogger());
        reloaded.load();

        assertThat(reloaded.screens()).hasSize(1);
        PersistedScreen entry = reloaded.screens().getFirst();
        assertThat(entry.source()).isEqualTo(new PersistedVideoSource("demo.vf", true));
    }

    @Test
    void drainWritesWaitsForInFlightAsyncWriteToFinish(@TempDir Path tempDir) throws Exception {
        var writeStarted = new java.util.concurrent.CountDownLatch(1);
        var allowFinish = new java.util.concurrent.CountDownLatch(1);
        var writeFinished = new java.util.concurrent.atomic.AtomicBoolean();
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();

        try {
            var storage = new ScreenStorage(tempDir, PluginSettings::defaults, executor, noopLogger(), (path, yaml) -> {
                writeStarted.countDown();
                try {
                    allowFinish.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                writeFinished.set(true);
            });

            storage.recordCreated(new PersistedScreen("s1", "world", 0, 64, 0, ScreenFacing.NORTH, 1, 1, null));
            assertThat(writeStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    .isTrue();

            var drainer = Thread.ofVirtual().start(allowFinish::countDown);

            storage.drainWrites(
                    System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos(), System::nanoTime);
            drainer.join(2_000L);

            assertThat(writeFinished.get()).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }

    private static final class FakeScreenService implements ScreenService {
        private final Map<String, FakeScreen> screens = new LinkedHashMap<>();

        Screen createWithoutOwner(ScreenSpec spec) {
            String key = spec.id().toLowerCase(Locale.ROOT);
            var screen = new FakeScreen(spec.id(), spec.geometry(), () -> screens.remove(key));
            screens.put(key, screen);
            return screen;
        }

        @Override
        public Screen create(Plugin owner, ScreenSpec spec) {
            return createWithoutOwner(spec);
        }

        @Override
        public Optional<Screen> screen(String id) {
            return Optional.ofNullable(screens.get(id.toLowerCase(Locale.ROOT)));
        }

        @Override
        public Collection<Screen> screens() {
            return List.copyOf(screens.values());
        }

        @Override
        public MapPalette palette() {
            throw new UnsupportedOperationException("not used in storage tests");
        }
    }

    private static final class FakeScreen implements Screen {
        private final String id;
        private final ScreenGeometry geometry;
        private final Runnable onRemove;
        private @Nullable ContentSource source;

        private FakeScreen(String id, ScreenGeometry geometry, Runnable onRemove) {
            this.id = id;
            this.geometry = geometry;
            this.onRemove = onRemove;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Plugin owner() {
            throw new UnsupportedOperationException("not used in storage tests");
        }

        @Override
        public ScreenGeometry geometry() {
            return geometry;
        }

        @Override
        public void setSource(ContentSource source) {
            this.source = source;
        }

        @Override
        public void setSource(UUID player, ContentSource source) {}

        @Override
        public void clearSource(UUID player) {}

        @Override
        public Optional<ContentSource> source() {
            return Optional.ofNullable(source);
        }

        @Override
        public Optional<ContentSource> source(UUID player) {
            return source();
        }

        @Override
        public Playback playback() {
            throw new UnsupportedOperationException("not used in storage tests");
        }

        @Override
        public CompletableFuture<Void> refresh() {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public ScreenStats stats() {
            return ScreenStats.builder().build();
        }

        @Override
        public void remove() {
            onRemove.run();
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
